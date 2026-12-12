package com.beixiaoguo.mobile

import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.Executors

class DiagnosticsExportThreadingTest {
    @Test
    fun capturesPlayerSnapshotOnUiDispatcherBeforeBackgroundExport() = runBlocking {
        val uiDispatcher = Executors.newSingleThreadExecutor { task ->
            Thread(task, "diagnostics-ui-test")
        }.asCoroutineDispatcher()
        val ioDispatcher = Executors.newSingleThreadExecutor { task ->
            Thread(task, "diagnostics-io-test")
        }.asCoroutineDispatcher()

        try {
            var snapshotThread = ""
            var exportThread = ""

            val result = capturePlaybackSnapshotThenExport(
                snapshotDispatcher = uiDispatcher,
                captureSnapshot = {
                    snapshotThread = Thread.currentThread().name
                    "captured-player-state"
                }
            ) { snapshot ->
                withContext(ioDispatcher) {
                    exportThread = Thread.currentThread().name
                    snapshot
                }
            }

            assertTrue("Snapshot should run on the designated UI dispatcher, actual thread=$snapshotThread", snapshotThread.startsWith("diagnostics-ui-test"))
            assertTrue("Export should run on the designated IO dispatcher, actual thread=$exportThread", exportThread.startsWith("diagnostics-io-test"))
            assertEquals("captured-player-state", result)
        } finally {
            uiDispatcher.close()
            ioDispatcher.close()
        }
    }
}
