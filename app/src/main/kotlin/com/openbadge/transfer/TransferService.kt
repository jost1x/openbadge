package com.openbadge.transfer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import com.openbadge.MainActivity
import com.openbadge.R
import com.openbadge.data.MediaLibraryRepository
import com.openbadge.data.TransferRecord
import com.openbadge.core.protocol.DialStatus
import com.openbadge.core.protocol.transport.BadgeConnection
import com.openbadge.core.protocol.transport.BadgeTransport
import com.openbadge.core.protocol.transport.DiscoveredDevice
import com.openbadge.core.protocol.transport.FitProLink
import com.openbadge.core.transfer.DialUploader
import com.openbadge.core.transfer.UploadFailure
import com.openbadge.core.transfer.UploadOutcome
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Foreground service (type `connectedDevice`) that owns one active transfer:
 * connect → query fresh profile/space → upload with strict acknowledgements.
 * The profile is re-queried on its own connection so the transfer always uses
 * current device state, never a stale UI snapshot. Stops itself when the
 * transfer ends (success, failure, or cancellation).
 */
@AndroidEntryPoint
class TransferService : Service() {

    @Inject lateinit var transport: BadgeTransport
    @Inject lateinit var controller: TransferController
    @Inject lateinit var mediaLibrary: MediaLibraryRepository

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var uploadJob: Job? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                startForegroundCompat(buildOngoing(getString(R.string.transfer_phase_connecting)))
                val pending = controller.consume()
                if (pending == null) {
                    stopSelfSafely()
                    return START_NOT_STICKY
                }
                uploadJob?.cancel()
                uploadJob = scope.launch { runTransfer(pending) }
            }

            ACTION_CANCEL -> uploadJob?.cancel()
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        uploadJob?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): android.os.IBinder? = null

    private suspend fun runTransfer(pending: TransferController.PendingTransfer) {
        var connection: BadgeConnection? = null
        try {
            controller.publishRunning(SetupPhase.Connecting)
            notifyProgress(getString(R.string.transfer_phase_connecting))

            connection = transport.connect(
                DiscoveredDevice(address = pending.address, name = pending.name, rssi = 0),
            )
            val link = FitProLink(connection)

            controller.publishRunning(SetupPhase.ReadingProfile)
            notifyProgress(getString(R.string.transfer_phase_profile))
            val profile = link.queryDialInfo()
                ?: throw IllegalStateException(getString(R.string.transfer_error_no_profile))
            val freeSpace = link.queryRemainSpace()

            val progress: (Int, Int) -> Unit = { sent, total ->
                if (controller.publishProgress(sent, total)) {
                    notifyProgress(
                        getString(R.string.transfer_notification_progress, sent, total),
                        sent,
                        total,
                    )
                }
            }
            val phase: (DialUploader.Phase) -> Unit = { p ->
                if (p == DialUploader.Phase.Verifying) {
                    controller.publishVerifying()
                    notifyProgress(getString(R.string.transfer_phase_verifying))
                }
            }

            val uploader = DialUploader(link)
            val outcome = if (pending.isAnimation) {
                uploader.uploadAnimation(
                    aviBytes = pending.payload,
                    profile = profile,
                    freeSpaceBytes = freeSpace,
                    onProgress = progress,
                    onPhase = phase,
                )
            } else {
                uploader.uploadImage(
                    encodedImage = pending.payload,
                    profile = profile,
                    freeSpaceBytes = freeSpace,
                    onProgress = progress,
                    onPhase = phase,
                )
            }

            when (outcome) {
                UploadOutcome.Completed -> {
                    saveHistory(pending, succeeded = true, details = getString(R.string.transfer_done))
                    controller.publishSuccess()
                    notifyFinal(getString(R.string.transfer_done))
                }

                is UploadOutcome.Failed -> {
                    val message = describe(outcome.reason)
                    saveHistory(pending, succeeded = false, details = message)
                    controller.publishError(message)
                    notifyFinal(message)
                }
            }
        } catch (cancellation: CancellationException) {
            val message = getString(R.string.transfer_cancelled)
            saveHistory(pending, succeeded = false, details = message)
            controller.publishError(message)
            notifyFinal(message)
            throw cancellation
        } catch (failure: Throwable) {
            val message = failure.message ?: failure.javaClass.simpleName
            saveHistory(pending, succeeded = false, details = message)
            controller.publishError(message)
            notifyFinal(message)
        } finally {
            try {
                connection?.close()
            } catch (_: Throwable) {
                // Best effort; the process link is going away anyway.
            }
            stopSelfSafely()
        }
    }

    private suspend fun saveHistory(
        pending: TransferController.PendingTransfer,
        succeeded: Boolean,
        details: String,
    ) {
        withContext(NonCancellable) {
            runCatching {
                mediaLibrary.recordTransfer(
                    TransferRecord(
                        mediaTitle = pending.mediaTitle,
                        badgeAddress = pending.address,
                        badgeName = pending.name,
                        completedAt = System.currentTimeMillis(),
                        succeeded = succeeded,
                        details = details,
                    ),
                )
            }
        }
    }

    private fun describe(reason: UploadFailure): String = when (reason) {
        UploadFailure.Timeout -> getString(R.string.transfer_error_timeout)
        UploadFailure.ConnectionLost -> getString(R.string.transfer_error_connection_lost)
        is UploadFailure.AckMismatch ->
            getString(R.string.transfer_error_ack_mismatch, reason.expected, reason.received)
        is UploadFailure.InsufficientSpace ->
            getString(R.string.transfer_error_no_space, reason.freeBytes)
        is UploadFailure.DeviceRejected -> when (val status = reason.status) {
            is DialStatus.OutOfStorage ->
                getString(R.string.transfer_error_no_space, status.freeBytes ?: 0L)
            is DialStatus.Error -> describeDeviceStatus(status.code)
            else -> getString(R.string.transfer_error_unknown_status, status)
        }
        UploadFailure.InvalidPayload -> getString(R.string.transfer_error_invalid_payload)
    }

    /**
     * Firmware terminal status codes (`0x20`/cmd 1 replies) to localized text.
     * The numeric meanings are hardware-confirmed on the BG02 (e.g. 4 during
     * charging); `DialStatus.messageFor` remains the pure-module fallback.
     */
    private fun describeDeviceStatus(code: Int): String = when (code) {
        1 -> getString(R.string.device_status_verification_failed)
        3 -> getString(R.string.device_status_battery_low)
        4 -> getString(R.string.device_status_charging)
        5 -> getString(R.string.device_status_no_space)
        6 -> getString(R.string.device_status_theme_limit)
        7 -> getString(R.string.device_status_duplicate)
        8 -> getString(R.string.device_status_theme_not_found)
        9 -> getString(R.string.device_status_too_frequent)
        else -> DialStatus.messageFor(code)
    }

    // ------------------------------------------------------------------
    // Notification plumbing
    // ------------------------------------------------------------------

    private fun buildOngoing(text: String, sent: Int = 0, total: Int = 0): Notification {
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val cancelIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, TransferService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_openbadge)
            .setContentTitle(getString(R.string.notification_transfer_title))
            .setContentText(text)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .addAction(0, getString(R.string.cancel), cancelIntent)
        if (total > 0) builder.setProgress(total, sent, false) else builder.setProgress(0, 0, true)
        return builder.build()
    }

    private fun notifyProgress(text: String, sent: Int = 0, total: Int = 0) {
        manager().notify(NOTIFICATION_ID, buildOngoing(text, sent, total))
    }

    private fun notifyFinal(text: String) {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_openbadge)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(false)
            .setAutoCancel(true)
            .build()
        manager().notify(NOTIFICATION_ID, notification)
    }

    private fun ensureChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_transfers),
            NotificationManager.IMPORTANCE_LOW,
        )
        manager().createNotificationChannel(channel)
    }

    private fun manager() =
        getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopSelfSafely() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        const val ACTION_START = "com.openbadge.action.START_TRANSFER"
        const val ACTION_CANCEL = "com.openbadge.action.CANCEL_TRANSFER"
        private const val CHANNEL_ID = "badge_transfers"
        private const val NOTIFICATION_ID = 4201
    }
}
