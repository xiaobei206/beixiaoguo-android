package com.beixiaoguo.mobile

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/**
 * Captures Player-owned state on the caller-selected UI dispatcher before
 * handing an immutable String snapshot to background export work.
 */
internal suspend fun <T> capturePlaybackSnapshotThenExport(
    snapshotDispatcher: CoroutineDispatcher,
    captureSnapshot: () -> String,
    export: suspend (String) -> T
): T {
    val snapshot = withContext(snapshotDispatcher) { captureSnapshot() }
    return export(snapshot)
}
