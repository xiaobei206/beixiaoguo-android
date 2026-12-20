@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.beixiaoguo.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.IOException
import java.util.BitSet
import java.util.LinkedHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.min

/** Bounded RAM byte cache. Only covered bytes may be served; cache misses fall through to upstream. */
internal class RamByteCache(private val chunkBytes: Int = DEFAULT_CHUNK_BYTES) {
    companion object { const val DEFAULT_CHUNK_BYTES = 256 * 1024 }

    internal data class Snapshot(
        val effectiveBudgetBytes: Long,
        val allocatedBytes: Long,
        val cachedBytes: Long,
        val cachedEpisodes: Int,
        val hitBytes: Long,
    )

    private data class ChunkKey(val scopeKey: String, val resourceKey: String, val chunkIndex: Long)
    private data class ResourceKey(val scopeKey: String, val resourceKey: String)
    private class Chunk(val bytes: ByteArray, val coverage: BitSet, val allocationBytes: Long) {
        var coveredBytes = 0
    }

    private val chunks = LinkedHashMap<ChunkKey, Chunk>(16, 0.75f, true)
    private val resourceLengths = HashMap<ResourceKey, Long>()
    private var budgetBytes = 0L
    private var allocatedBytes = 0L
    private var cachedBytes = 0L
    private var hitBytes = 0L

    @Synchronized fun configure(maxBytes: Long) {
        budgetBytes = maxBytes.coerceAtLeast(0L)
        if (budgetBytes == 0L) clearLocked(resetCounters = true) else evictToBudget(0L)
    }

    @Synchronized fun setResourceLength(resourceKey: String, scopeKey: String, totalLength: Long) {
        if (resourceKey.isNotBlank() && scopeKey.isNotBlank() && totalLength >= 0L) {
            resourceLengths[ResourceKey(scopeKey, resourceKey)] = totalLength
        }
    }

    @Synchronized fun resourceLength(resourceKey: String, scopeKey: String): Long? =
        resourceLengths[ResourceKey(scopeKey, resourceKey)]

    /** Keep current plus configured earlier episodes; zero delegates history retention to RAM LRU. */
    @Synchronized fun setActiveEpisode(workId: String, episodeIndex: Int, backCacheEpisodes: Int) {
        if (workId.isBlank() || episodeIndex < 0) {
            clearLocked(resetCounters = false)
            return
        }
        val prefix = "$workId#"
        val keep = backCacheEpisodes.coerceIn(0, 50)
        val minEpisode = (episodeIndex - keep).coerceAtLeast(0)
        val retain: (String) -> Boolean = { scope ->
            val index = scope.takeIf { it.startsWith(prefix) }?.substringAfterLast('#')?.substringBefore('|')?.toIntOrNull()
            index != null && index <= episodeIndex && (keep == 0 || index >= minEpisode)
        }
        val chunkIterator = chunks.entries.iterator()
        while (chunkIterator.hasNext()) {
            val entry = chunkIterator.next()
            if (!retain(entry.key.scopeKey)) removeChunk(chunkIterator, entry.value)
        }
        val lengthIterator = resourceLengths.keys.iterator()
        while (lengthIterator.hasNext()) if (!retain(lengthIterator.next().scopeKey)) lengthIterator.remove()
    }

    @Synchronized fun read(
        resourceKey: String, scopeKey: String, position: Long,
        target: ByteArray, targetOffset: Int, length: Int,
    ): Int {
        if (budgetBytes <= 0L || length <= 0 || position < 0L) return 0
        var copied = 0
        var cursor = position
        while (copied < length) {
            val chunkOffset = (cursor % chunkBytes).toInt()
            val key = ChunkKey(scopeKey, resourceKey, cursor / chunkBytes)
            val chunk = chunks[key] ?: break
            if (!chunk.coverage.get(chunkOffset)) break
            val end = min(chunkBytes, chunk.coverage.nextClearBit(chunkOffset))
            val count = min(length - copied, end - chunkOffset)
            if (count <= 0) break
            System.arraycopy(chunk.bytes, chunkOffset, target, targetOffset + copied, count)
            copied += count
            cursor += count
            if (chunkOffset + count < chunkBytes) break
        }
        if (copied > 0) hitBytes += copied
        return copied
    }

    @Synchronized fun put(
        resourceKey: String, scopeKey: String, position: Long,
        source: ByteArray, sourceOffset: Int, length: Int,
    ) {
        if (budgetBytes <= 0L || resourceKey.isBlank() || scopeKey.isBlank() || position < 0L || length <= 0) return
        var copied = 0
        var cursor = position
        while (copied < length) {
            val chunkOffset = (cursor % chunkBytes).toInt()
            val count = min(length - copied, chunkBytes - chunkOffset)
            val key = ChunkKey(scopeKey, resourceKey, cursor / chunkBytes)
            var chunk = chunks[key]
            if (chunk == null) {
                // Account for both the byte array and the coverage bitmap, not just media bytes.
                val allocation = chunkBytes.toLong() + ((chunkBytes + 7) / 8).toLong()
                if (allocation > budgetBytes) return
                evictToBudget(allocation)
                if (allocatedBytes + allocation > budgetBytes) return
                chunk = Chunk(ByteArray(chunkBytes), BitSet(chunkBytes), allocation)
                chunks[key] = chunk
                allocatedBytes += allocation
            }
            val newlyCovered = count - chunk.coverage.get(chunkOffset, chunkOffset + count).cardinality()
            System.arraycopy(source, sourceOffset + copied, chunk.bytes, chunkOffset, count)
            chunk.coverage.set(chunkOffset, chunkOffset + count)
            if (newlyCovered > 0) {
                chunk.coveredBytes += newlyCovered
                cachedBytes += newlyCovered
            }
            cursor += count
            copied += count
        }
    }

    @Synchronized fun clear() = clearLocked(resetCounters = true)

    /** Evict least-recently-used chunks under OS memory pressure without changing the target budget. */
    @Synchronized fun trimToBudget(maxBytes: Long) {
        val target = maxBytes.coerceAtLeast(0L)
        if (target == 0L) {
            clearLocked(resetCounters = false)
            return
        }
        val iterator = chunks.entries.iterator()
        while (allocatedBytes > target && iterator.hasNext()) {
            removeChunk(iterator, iterator.next().value)
        }
    }

    @Synchronized fun snapshot(): Snapshot = Snapshot(
        effectiveBudgetBytes = budgetBytes,
        allocatedBytes = allocatedBytes,
        cachedBytes = cachedBytes,
        cachedEpisodes = chunks.keys.asSequence().map { it.scopeKey }.distinct().count(),
        hitBytes = hitBytes,
    )

    private fun evictToBudget(requestedBytes: Long) {
        val iterator = chunks.entries.iterator()
        while (allocatedBytes + requestedBytes > budgetBytes && iterator.hasNext()) {
            val entry = iterator.next()
            removeChunk(iterator, entry.value)
        }
    }

    private fun removeChunk(iterator: MutableIterator<MutableMap.MutableEntry<ChunkKey, Chunk>>, chunk: Chunk) {
        iterator.remove()
        allocatedBytes = (allocatedBytes - chunk.allocationBytes).coerceAtLeast(0L)
        cachedBytes = (cachedBytes - chunk.coveredBytes).coerceAtLeast(0L)
    }

    private fun clearLocked(resetCounters: Boolean) {
        chunks.clear()
        resourceLengths.clear()
        allocatedBytes = 0L
        cachedBytes = 0L
        if (resetCounters) hitBytes = 0L
    }
}

/**
 * Media3 adapter that tees network reads into RAM and serves covered ranges from memory.
 * If the full-resource length is unknown, first open asks upstream for it and preserves that
 * length for MP4 extractors; subsequent opens can use the saved length without a network open.
 */
internal class RamCachingDataSource(
    private val upstreamFactory: DataSource.Factory,
    private val cache: RamByteCache,
    private val resourceKey: String,
    private val scopeKey: String,
) : DataSource {
    private val listeners = CopyOnWriteArrayList<TransferListener>()
    private var originalSpec: DataSpec? = null
    private var currentPosition = 0L
    private var bytesRemaining = C.LENGTH_UNSET.toLong()
    private var upstream: DataSource? = null
    private var opened = false

    override fun addTransferListener(transferListener: TransferListener) {
        listeners.addIfAbsent(transferListener)
        upstream?.addTransferListener(transferListener)
    }

    @Throws(IOException::class)
    override fun open(dataSpec: DataSpec): Long {
        closeUpstream()
        originalSpec = dataSpec
        currentPosition = dataSpec.position
        opened = true
        if (dataSpec.length != C.LENGTH_UNSET.toLong()) {
            bytesRemaining = dataSpec.length
            return bytesRemaining
        }
        val knownLength = cache.resourceLength(resourceKey, scopeKey)
        if (knownLength != null) {
            bytesRemaining = (knownLength - dataSpec.position).coerceAtLeast(0L)
            return bytesRemaining
        }
        val source = upstreamFactory.createDataSource()
        listeners.forEach(source::addTransferListener)
        return try {
            val length = source.open(dataSpec)
            upstream = source
            bytesRemaining = length
            if (length != C.LENGTH_UNSET.toLong()) cache.setResourceLength(resourceKey, scopeKey, dataSpec.position + length)
            length
        } catch (error: IOException) {
            runCatching { source.close() }
            opened = false
            originalSpec = null
            throw error
        }
    }

    @Throws(IOException::class)
    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (!opened) throw IllegalStateException("DataSource is not open")
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val allowed = if (bytesRemaining == C.LENGTH_UNSET.toLong()) length else min(length.toLong(), bytesRemaining).toInt()
        if (allowed <= 0) return C.RESULT_END_OF_INPUT

        val cached = cache.read(resourceKey, scopeKey, currentPosition, buffer, offset, allowed)
        if (cached > 0) {
            closeUpstream()
            advance(cached)
            return cached
        }

        val source = ensureUpstream()
        val start = currentPosition
        val read = source.read(buffer, offset, allowed)
        if (read > 0) {
            cache.put(resourceKey, scopeKey, start, buffer, offset, read)
            advance(read)
        } else if (read == C.RESULT_END_OF_INPUT) {
            bytesRemaining = 0L
        }
        return read
    }

    override fun getUri(): Uri? = upstream?.uri ?: originalSpec?.uri
    override fun getResponseHeaders(): Map<String, List<String>> = upstream?.responseHeaders ?: emptyMap()

    @Throws(IOException::class)
    override fun close() {
        opened = false
        originalSpec = null
        bytesRemaining = C.LENGTH_UNSET.toLong()
        closeUpstream()
    }

    @Throws(IOException::class)
    private fun ensureUpstream(): DataSource {
        upstream?.let { return it }
        val spec = originalSpec ?: throw IllegalStateException("DataSource is not open")
        val offset = (currentPosition - spec.position).coerceAtLeast(0L)
        val adjusted = if (offset > 0L) spec.subrange(offset) else spec
        val source = upstreamFactory.createDataSource()
        listeners.forEach(source::addTransferListener)
        val length = source.open(adjusted)
        upstream = source
        if (bytesRemaining == C.LENGTH_UNSET.toLong() && length != C.LENGTH_UNSET.toLong()) {
            bytesRemaining = length
            cache.setResourceLength(resourceKey, scopeKey, currentPosition + length)
        }
        return source
    }

    @Throws(IOException::class)
    private fun closeUpstream() {
        val source = upstream
        upstream = null
        source?.close()
    }

    private fun advance(count: Int) {
        currentPosition += count
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) bytesRemaining = (bytesRemaining - count).coerceAtLeast(0L)
    }
}
