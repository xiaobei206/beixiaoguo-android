@file:OptIn(androidx.media3.common.util.UnstableApi::class)

package com.beixiaoguo.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RamByteCacheTest {
    @Test
    fun byteRangesAreStoredAndReadBackFromRam() {
        val data = "bounded ram cache range test".toByteArray()
        val cache = RamByteCache(chunkBytes = 8)
        cache.configure(64)
        cache.setActiveEpisode("series", 0, 2)
        cache.put("resource-key", "series#0", 0L, data, 0, data.size)

        val firstRead = ByteArray(data.size)
        assertEquals(data.size, cache.read("resource-key", "series#0", 0L, firstRead, 0, firstRead.size))
        assertArrayEquals(data, firstRead)
        val secondRead = ByteArray(data.size)
        assertEquals(data.size, cache.read("resource-key", "series#0", 0L, secondRead, 0, secondRead.size))
        assertArrayEquals(data, secondRead)
        assertEquals(data.size.toLong(), cache.snapshot().cachedBytes)
        assertTrue(cache.snapshot().hitBytes >= data.size * 2L)
    }

    @Test
    fun lruEvictionNeverExceedsConfiguredBudget() {
        val cache = RamByteCache(chunkBytes = 4)
        cache.configure(10L)
        cache.put("r", "series#0", 0L, byteArrayOf(1, 2, 3, 4), 0, 4)
        cache.put("r", "series#0", 4L, byteArrayOf(5, 6, 7, 8), 0, 4)
        val byte = ByteArray(1)
        assertEquals(1, cache.read("r", "series#0", 0L, byte, 0, 1))
        cache.put("r", "series#0", 8L, byteArrayOf(9, 10, 11, 12), 0, 4)

        assertEquals(10L, cache.snapshot().allocatedBytes)
        assertEquals(1, cache.read("r", "series#0", 0L, byte, 0, 1))
        assertEquals(0, cache.read("r", "series#0", 4L, byte, 0, 1))
        assertEquals(1, cache.read("r", "series#0", 8L, byte, 0, 1))
    }

    @Test
    fun zeroPreviousRetentionKeepsHistoryUntilLruAndSwitchingWorkClearsIt() {
        val cache = RamByteCache(chunkBytes = 8)
        cache.configure(128)
        val data = byteArrayOf(1, 2, 3, 4)
        cache.put("r", "series#0", 0L, data, 0, data.size)
        cache.setActiveEpisode("series", 1, 0)
        assertEquals(1, cache.snapshot().cachedEpisodes)
        cache.put("r", "series#1", 0L, data, 0, data.size)
        assertEquals(2, cache.snapshot().cachedEpisodes)
        cache.setActiveEpisode("another-series", 0, 0)
        assertEquals(0L, cache.snapshot().cachedBytes)
        assertEquals(0, cache.snapshot().cachedEpisodes)
    }

    @Test
    fun episodeRetentionDropsOldScopesAndSwitchingWorkClearsOtherWork() {
        val cache = RamByteCache(chunkBytes = 8)
        cache.configure(128)
        val data = byteArrayOf(1, 2, 3, 4)
        cache.setActiveEpisode("series", 0, 2)
        cache.put("r", "series#0", 0L, data, 0, data.size)
        cache.setActiveEpisode("series", 3, 1)
        assertEquals(0L, cache.snapshot().cachedBytes)

        cache.put("r", "series#2", 0L, data, 0, data.size)
        cache.put("r", "series#3", 0L, data, 0, data.size)
        assertEquals(2, cache.snapshot().cachedEpisodes)
        cache.setActiveEpisode("another-series", 0, 1)
        assertEquals(0L, cache.snapshot().cachedBytes)
        assertEquals(0, cache.snapshot().cachedEpisodes)
    }

    @Test
    fun memoryPressureTrimsLruAndVariantSuffixDoesNotBreakEpisodeRetention() {
        val cache = RamByteCache(chunkBytes = 4)
        cache.configure(64)
        val bytes = byteArrayOf(1, 2, 3, 4)
        cache.setActiveEpisode("series", 0, 2)
        cache.put("r", "series#0|720p", 0L, bytes, 0, bytes.size)
        cache.setActiveEpisode("series", 1, 1)
        assertEquals(1, cache.snapshot().cachedEpisodes)
        cache.put("r", "series#1|720p", 0L, bytes, 0, bytes.size)
        assertEquals(2, cache.snapshot().cachedEpisodes)

        cache.trimToBudget(5L)
        assertTrue(cache.snapshot().allocatedBytes <= 5L)
        cache.trimToBudget(0L)
        assertEquals(0L, cache.snapshot().allocatedBytes)
        assertEquals(0L, cache.snapshot().cachedBytes)
    }

    private fun readAll(source: DataSource, spec: DataSpec): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(32)
        try {
            source.open(spec)
            while (true) {
                val count = source.read(buffer, 0, buffer.size)
                if (count == C.RESULT_END_OF_INPUT) break
                if (count > 0) output.write(buffer, 0, count)
            }
        } finally {
            source.close()
        }
        return output.toByteArray()
    }

    private class ByteArrayDataSource(
        private val bytes: ByteArray,
        private val openCount: AtomicInteger,
    ) : DataSource {
        private var spec: DataSpec? = null
        private var position = 0L
        private var end = 0L

        @Throws(IOException::class)
        override fun open(dataSpec: DataSpec): Long {
            openCount.incrementAndGet()
            spec = dataSpec
            position = dataSpec.position
            end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) bytes.size.toLong()
            else minOf(bytes.size.toLong(), dataSpec.position + dataSpec.length)
            return (end - position).coerceAtLeast(0L)
        }

        @Throws(IOException::class)
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (spec == null) throw IllegalStateException("not opened")
            if (position >= end) return C.RESULT_END_OF_INPUT
            val count = minOf(length.toLong(), end - position).toInt()
            System.arraycopy(bytes, position.toInt(), buffer, offset, count)
            position += count
            return count
        }

        override fun getUri(): Uri? = spec?.uri
        override fun getResponseHeaders(): Map<String, List<String>> = emptyMap()
        override fun addTransferListener(transferListener: TransferListener) = Unit
        override fun close() { spec = null }
    }
}
