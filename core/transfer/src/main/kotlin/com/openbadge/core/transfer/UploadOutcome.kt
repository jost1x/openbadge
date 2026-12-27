package com.openbadge.core.transfer

import com.openbadge.core.protocol.DialStatus

/**
 * Outcome of a dial upload attempt. Cancellation is represented by coroutine
 * cancellation (the suspend API propagates [kotlinx.coroutines.CancellationException]);
 * callers map it to a `Cancelled` UI state.
 */
sealed interface UploadOutcome {
    /** Device acknowledged start, every chunk, and verified the blob. */
    data object Completed : UploadOutcome

    /** Transfer aborted with a specific [UploadFailure]. */
    data class Failed(val reason: UploadFailure) : UploadOutcome
}

/** Why an upload failed. Explicit states instead of opaque exceptions. */
sealed interface UploadFailure {
    /** No (matching) acknowledgement within the protocol timeout. */
    data object Timeout : UploadFailure

    /** The BLE link dropped mid-transfer. */
    data object ConnectionLost : UploadFailure

    /** Device answered a chunk with an unexpected sequence number. */
    data class AckMismatch(val expected: Int, val received: Int) : UploadFailure

    /** Free space queried before the upload cannot hold the blob. */
    data class InsufficientSpace(val freeBytes: Long) : UploadFailure

    /** Device refused or aborted with a terminal status code. */
    data class DeviceRejected(val status: DialStatus) : UploadFailure

    /** Nothing was sent (empty payload / impossible chunking). */
    data object InvalidPayload : UploadFailure
}
