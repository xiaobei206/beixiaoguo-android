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
    fun byteRangesAreReusedWithoutOpeningNetworkAgain() {
        val data = "bounded ram cache range test".toByteArray()
        val opens = AtomicInteger()
        val cache = RamByteCache(chunkBytes = 8)
        cache.configure(64)
        cache.setActiveEpisode("series", 0, 2)
        fun source() = RamCachingDataSource(
            DataSource.Factory { ByteArrayDataSource(data, opens) },
            cache,
            "resource-key",
            "series#0",
        )
        val spec = DataSpec.Builder().setUri(Uri.parse("https://example.invalid/video.mp4"))
            .setPosition(0L).setLength(data.size.toLong()).build()

        assertArrayEquals(data, readAll(source(), spec))
        assertEquals(1, opens.get())
        assertArrayEquals(data, readAll(source(), spec))
        assertEquals("second read should be served entirely from RAM", 1, opens.get())
        assertEquals(data.size.toLong(), cache.snapshot().cachedBytes)
        assertTrue(cache.snapshot().hitBytes >= data.size.toLong())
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
