package com.openbadge.ui.devices

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import com.openbadge.core.protocol.transport.BadgeConnection
import com.openbadge.core.protocol.transport.BadgeTransport
import com.openbadge.core.protocol.transport.DiscoveredDevice
import com.openbadge.core.protocol.transport.FitProLink
import com.openbadge.core.protocol.DialInfo
import com.openbadge.R
import com.openbadge.core.common.di.IoDispatcher
import com.openbadge.transfer.BadgeImageLoader
import com.openbadge.transfer.TestAnimations
import com.openbadge.transfer.TransferController
import com.openbadge.transfer.TransferState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Runtime permissions required on the current Android version. */
object AppPermissions {
    fun required(): Array<String> {
        val base = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            // Scanning requires location on Android 11 and below; declared
            // with maxSdkVersion=30 in the manifest.
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            base + Manifest.permission.POST_NOTIFICATIONS
        } else {
            base
        }
    }

    fun hasAll(context: Context): Boolean =
        required().all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
}

/**
 * Owns the badge workflow: scan → connect → read profile → prepare image →
 * upload via the foreground service. Image preparation runs on the IO
 * dispatcher; the upload itself lives in `TransferService` so it survives
 * the screen leaving.
 */
@HiltViewModel
class DevicesViewModel @Inject constructor(
    private val transport: BadgeTransport,
    private val imageLoader: BadgeImageLoader,
    private val transferController: TransferController,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    @ApplicationContext private val context: Context,
) : ViewModel() {

    /** State of the selected image while it is decoded and encoded. */
    sealed interface ImageState {
        data object None : ImageState
        data object Preparing : ImageState
        data class Ready(
            val jpeg: ByteArray,
            val preview: android.graphics.Bitmap,
            val sizeKb: Int,
            val isAnimation: Boolean,
            val frameCount: Int,
        ) : ImageState

        data class Error(val message: String) : ImageState
    }

    /** A successfully probed device. */
    data class DeviceProfile(
        val device: DiscoveredDevice,
        val dialInfo: DialInfo?,
        val remainSpaceBytes: Long?,
    )

    data class UiState(
        val hasPermission: Boolean = false,
        val scanning: Boolean = false,
        val devices: List<DiscoveredDevice> = emptyList(),
        val connectingAddress: String? = null,
        val profile: DeviceProfile? = null,
        val error: String? = null,
    )

    private val _state = MutableStateFlow(
        UiState(hasPermission = AppPermissions.hasAll(context)),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val _image = MutableStateFlow<ImageState>(ImageState.None)
    val image: StateFlow<ImageState> = _image.asStateFlow()

    /** Transfer progress owned by the service, observed here. */
    val transfer: StateFlow<TransferState> = transferController.state

    private var scanJob: Job? = null
    private var connectJob: Job? = null
    private var connection: BadgeConnection? = null

    /** Called after the permission dialog resolves. */
    fun onPermissionResult() {
        _state.update { it.copy(hasPermission = AppPermissions.hasAll(context)) }
        if (_state.value.hasPermission) startScan()
    }

    fun startScan() {
        if (!AppPermissions.hasAll(context) || scanJob?.isActive == true) return
        scanJob = viewModelScope.launch {
            try {
                transport.scan().collect { device ->
                    _state.update { current ->
                        val others = current.devices.filterNot { it.address == device.address }
                        current.copy(devices = (others + device).sortedBy { it.rssi })
                    }
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                _state.update { it.copy(error = t.message ?: t.javaClass.simpleName) }
            }
        }
        _state.update { it.copy(scanning = true, error = null) }
    }

    fun stopScan() {
        scanJob?.cancel()
        scanJob = null
    }

    fun connect(device: DiscoveredDevice) {
        connectJob?.cancel()
        connectJob = viewModelScope.launch {
            stopScan()
            _image.value = ImageState.None
            _state.update { it.copy(connectingAddress = device.address, profile = null, error = null) }
            try {
                val badge = transport.connect(device)
                connection = badge
                val link = FitProLink(badge)
                val dialInfo = link.queryDialInfo()
                val remain = if (dialInfo != null) link.queryRemainSpace() else null
                _state.update {
                    it.copy(
                        connectingAddress = null,
                        profile = DeviceProfile(device, dialInfo, remain),
                    )
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (t: Throwable) {
                _state.update { it.copy(connectingAddress = null, error = t.message ?: t.javaClass.simpleName) }
            }
        }
    }

    fun disconnect() {
        val badge = connection ?: return
        connection = null
        _image.value = ImageState.None
        if (transfer.value !is TransferState.Idle) transferController.dismiss()
        viewModelScope.launch {
            try {
                badge.close()
            } catch (_: Throwable) {
                // Best effort; the device drops the link anyway.
            }
            _state.update { it.copy(profile = null) }
            startScan()
        }
    }

    /** Decodes and encodes [uri] against the connected device's dial size. */
    fun onImagePicked(uri: Uri) {
        val profile = _state.value.profile
        val dial = profile?.dialInfo
        if (profile == null) {
            _image.value = ImageState.Error(context.getString(R.string.image_error_not_connected))
            return
        }
        if (dial == null) {
            _image.value = ImageState.Error(context.getString(R.string.image_error_no_profile))
            return
        }
        _image.value = ImageState.Preparing
        viewModelScope.launch(ioDispatcher) {
            val free = _state.value.profile?.remainSpaceBytes
            val budget = free?.minus(SAFETY_MARGIN_BYTES) ?: DEFAULT_BUDGET_BYTES
            val result = runCatching {
                imageLoader.prepare(uri, dial.width, dial.height, budget.toInt())
            }
            _image.value = result.fold(
                onSuccess = {
                    ImageState.Ready(
                        jpeg = it.bytes,
                        preview = it.preview,
                        sizeKb = (it.bytes.size + 512) / 1024,
                        isAnimation = it.isAnimation,
                        frameCount = it.frameCount,
                    )
                },
                onFailure = { t ->
                    if (t is CancellationException) throw t
                    ImageState.Error(t.message ?: t.javaClass.simpleName)
                },
            )
        }
    }

    fun onSendImage() {
        val ready = _image.value as? ImageState.Ready ?: return
        val device = _state.value.profile?.device ?: return
        // The service reconnects and re-queries the profile itself; the UI
        // connection is closed first so the device serves one link at a time.
        connection?.let { badge ->
            connection = null
            viewModelScope.launch { runCatching { badge.close() } }
        }
        transferController.start(
            context = context,
            deviceAddress = device.address,
            deviceName = device.name,
            payload = ready.jpeg,
            isAnimation = ready.isAnimation,
        )
    }

    /**
     * Experimental v0.2.0 probe: a tiny two-frame animation (solid red/green
     * at the dial size) built with the pure-Kotlin JPEG encoder and MJPEG/AVI
     * writer, uploaded via `dialType` 1. Used to verify on hardware whether
     * the firmware plays AVI dials before investing in the full GIF pipeline.
     */
    fun onSendTestAnimation() {
        val device = _state.value.profile?.device ?: return
        val dial = _state.value.profile?.dialInfo ?: return
        viewModelScope.launch(ioDispatcher) {
            val avi = runCatching { TestAnimations.twoFrame(dial.width, dial.height) }
            val payload = avi.getOrNull() ?: run {
                _image.value = ImageState.Error(
                    avi.exceptionOrNull()?.message ?: "test animation failed",
                )
                return@launch
            }
            connection?.let { badge ->
                connection = null
                viewModelScope.launch { runCatching { badge.close() } }
            }
            transferController.start(
                context = context,
                deviceAddress = device.address,
                deviceName = device.name,
                payload = payload,
                isAnimation = true,
            )
        }
    }

    fun onCancelTransfer() = transferController.cancel(context)

    fun dismissTransferStatus() = transferController.dismiss()

    fun clearImage() {
        _image.value = ImageState.None
    }

    fun clearError() = _state.update { it.copy(error = null) }

    private companion object {
        /** Keep headroom below reported free space for the dial slot overhead. */
        const val SAFETY_MARGIN_BYTES = 20_000L
        const val DEFAULT_BUDGET_BYTES = 360_000
    }

    override fun onCleared() {
        // The BLE connection must not outlive the view model.
        val badge = connection
        connection = null
        if (badge != null) {
            viewModelScope.launch { runCatching { badge.close() } }
        }
        super.onCleared()
    }
}
