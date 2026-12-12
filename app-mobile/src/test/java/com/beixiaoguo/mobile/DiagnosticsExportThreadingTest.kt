package com.beixiaoguo.mobile

import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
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

            assertEquals("diagnostics-ui-test", snapshotThread)
            assertEquals("diagnostics-io-test", exportThread)
            assertEquals("captured-player-state", result)
        } finally {
            uiDispatcher.close()
            ioDispatcher.close()
        }
    }
}
