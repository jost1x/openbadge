package com.openbadge.transfer

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

/** UI-facing state of the transfer feature. */
sealed interface TransferState {
    data object Idle : TransferState

    /** Connection/profile/setup phases before the first byte of the image. */
    data class Running(val label: SetupPhase) : TransferState

    /** Frames are on the wire. */
    data class Sending(val bytesSent: Int, val totalBytes: Int) : TransferState

    /** Waiting for the device's terminal verification status. */
    data object Verifying : TransferState

    /** Device acknowledged the upload with status 2. */
    data object Success : TransferState

    /** Terminal failure with a user-readable reason. */
    data class Error(val message: String) : TransferState
}

enum class SetupPhase { Connecting, ReadingProfile }

/**
 * Shared hand-off between the UI, the foreground [TransferService], and any
 * screen: publishes transfer state and holds the one prepared payload the
 * service consumes. Kept process-wide on purpose so navigating away from the
 * screen does not interrupt an in-flight transfer.
 */
@Singleton
class TransferController @Inject constructor() {

    private val _state = MutableStateFlow<TransferState>(TransferState.Idle)
    val state: StateFlow<TransferState> = _state.asStateFlow()

    @Volatile
    private var pending: PendingTransfer? = null

    /** Last progress reported; used to throttle notification updates. */
    @Volatile
    var lastProgress: Pair<Int, Int>? = null
        private set

    /** Queue payload and start the foreground service. */
    fun start(
        context: Context,
        deviceAddress: String,
        deviceName: String?,
        payload: ByteArray,
        isAnimation: Boolean = false,
        mediaAssetId: String,
        mediaTitle: String,
    ) {
        pending = PendingTransfer(deviceAddress, deviceName, payload, isAnimation, mediaAssetId, mediaTitle)
        lastProgress = null
        _state.value = TransferState.Running(SetupPhase.Connecting)
        val intent = Intent(context, TransferService::class.java).apply {
            action = TransferService.ACTION_START
        }
        ContextCompat.startForegroundService(context, intent)
    }

    fun cancel(context: Context) {
        context.startService(
            Intent(context, TransferService::class.java).apply {
                action = TransferService.ACTION_CANCEL
            },
        )
    }

    /** Reset an idle/finished/error state back to idle from the UI. */
    fun dismiss() {
        _state.value = TransferState.Idle
    }

    // ----- service-side API -----

    internal fun consume(): PendingTransfer? = pending.also { pending = null }

    internal fun publishSuccess() {
        _state.value = TransferState.Success
    }

    internal fun publishVerifying() {
        _state.value = TransferState.Verifying
    }

    internal fun publishRunning(phase: SetupPhase) {
        _state.value = TransferState.Running(phase)
    }

    /** @return true when the update should trigger a notification refresh. */
    internal fun publishProgress(sent: Int, total: Int): Boolean {
        _state.value = TransferState.Sending(sent, total)
        val previous = lastProgress
        // Throttle: notify on ~2% steps or when finished.
        val emit = previous == null ||
            sent >= total ||
            (sent - previous.first).toFloat() / max(total, 1) >= 0.02f
        if (emit) lastProgress = sent to total
        return emit
    }

    internal fun publishError(message: String) {
        _state.value = TransferState.Error(message)
        lastProgress = null
    }

    internal fun clearProgress() {
        lastProgress = null
    }

    internal data class PendingTransfer(
        val address: String,
        val name: String?,
        val payload: ByteArray,
        val isAnimation: Boolean,
        val mediaAssetId: String,
        val mediaTitle: String,
    ) {
        override fun equals(other: Any?) = this === other
        override fun hashCode() = System.identityHashCode(this)
    }
}
