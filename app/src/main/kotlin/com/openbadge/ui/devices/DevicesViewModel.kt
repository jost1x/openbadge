package com.openbadge.ui.devices

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import com.openbadge.core.protocol.transport.BadgeConnection
import com.openbadge.core.protocol.transport.BadgeTransport
import com.openbadge.core.protocol.transport.DiscoveredDevice
import com.openbadge.core.protocol.transport.FitProLink
import com.openbadge.core.protocol.DialInfo
import com.openbadge.R
import com.openbadge.data.MediaAsset
import com.openbadge.data.MediaLibraryRepository
import com.openbadge.core.common.di.IoDispatcher
import com.openbadge.ui.media.CreativeMediaRenderer
import com.openbadge.ui.media.PatternStyle
import com.openbadge.transfer.BadgeImageLoader
import com.openbadge.transfer.CropRegion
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
 * Owns the badge workflow: scan → connect → read profile → prepare media →
 * upload via the foreground service. Image preparation runs on the IO
 * dispatcher; the upload itself lives in `TransferService` so it survives
 * the screen leaving.
 */
@HiltViewModel
class DevicesViewModel @Inject constructor(
    private val transport: BadgeTransport,
    private val imageLoader: BadgeImageLoader,
    private val transferController: TransferController,
    private val mediaLibrary: MediaLibraryRepository,
    private val creativeRenderer: CreativeMediaRenderer,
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
            val previewFrames: List<android.graphics.Bitmap>,
            val cropRegion: CropRegion?,
            val sizeKb: Int,
            val isAnimation: Boolean,
            val frameCount: Int,
            val mediaAssetId: String,
            val mediaTitle: String,
        ) : ImageState

        data class Error(val message: String) : ImageState
    }

    data class VideoSelection(
        val uri: Uri,
        val durationMs: Int,
        val startMs: Int,
        val endMs: Int,
        val mediaAssetId: String,
        val mediaTitle: String,
    )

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

    private val _video = MutableStateFlow<VideoSelection?>(null)
    val video: StateFlow<VideoSelection?> = _video.asStateFlow()

    /** Transfer progress owned by the service, observed here. */
    val transfer: StateFlow<TransferState> = transferController.state
    val mediaAssets = mediaLibrary.assets
    val transferHistory = mediaLibrary.history
    val preparedCacheBytes = mediaLibrary.preparedCacheBytes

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
        _state.update { it.copy(scanning = false) }
    }

    fun connect(device: DiscoveredDevice) {
        if (connection != null && state.value.profile?.device?.address == device.address) return
        connectJob?.cancel()
        connectJob = viewModelScope.launch {
            stopScan()
            val previousConnection = connection
            connection = null
            if (previousConnection != null) {
                try {
                    previousConnection.close()
                } catch (_: Throwable) {
                    // Continue with the user-requested badge selection.
                }
            }
            _image.value = ImageState.None
            _video.value = null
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
        _video.value = null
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

    /** Decodes and prepares a still image or GIF against the device profile. */
    fun onImagePicked(uri: Uri) {
        viewModelScope.launch(ioDispatcher) {
            runCatching { mediaLibrary.import(uri) }
                .onSuccess(::prepareImageAsset)
                .onFailure { _image.value = ImageState.Error(it.message ?: it.javaClass.simpleName) }
        }
    }

    fun onSelectAsset(asset: MediaAsset) {
        val uri = Uri.fromFile(java.io.File(asset.filePath))
        if (asset.mimeType.startsWith("video/")) onVideoAssetPicked(uri, asset)
        else prepareImageAsset(asset)
    }

    fun createTextContent(value: String) = createGeneratedContent("Text", value) { width, height ->
        creativeRenderer.text(value, width, height)
    }

    fun createQrContent(value: String) = createGeneratedContent("QR code", value) { width, height ->
        creativeRenderer.qr(value, width, height)
    }

    fun createPattern(style: PatternStyle) = createGeneratedContent(style.name, style.name) { width, height ->
        creativeRenderer.pattern(style, width, height)
    }

    fun applyCrop(assetId: String, cropRegion: CropRegion) {
        viewModelScope.launch(ioDispatcher) {
            val asset = mediaLibrary.getAsset(assetId)
            if (asset == null) {
                _image.value = ImageState.Error("This media item is no longer in the library")
            } else {
                prepareImageAsset(asset, cropRegion)
            }
        }
    }

    private fun createGeneratedContent(
        titlePrefix: String,
        label: String,
        render: (Int, Int) -> Bitmap,
    ) {
        val dial = _state.value.profile?.dialInfo ?: run {
            _image.value = ImageState.Error(context.getString(R.string.image_error_no_profile))
            return
        }
        _image.value = ImageState.Preparing
        viewModelScope.launch(ioDispatcher) {
            val result = runCatching {
                val bitmap = render(dial.width, dial.height)
                try {
                    mediaLibrary.saveGeneratedPng("$titlePrefix: $label", creativeRenderer.png(bitmap))
                } finally {
                    bitmap.recycle()
                }
            }
            result.onSuccess(::prepareImageAsset)
                .onFailure { _image.value = ImageState.Error(it.message ?: it.javaClass.simpleName) }
        }
    }

    private fun prepareImageAsset(asset: MediaAsset, cropRegion: CropRegion? = null) {
        _video.value = null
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
            val cacheKey = if (cropRegion == null) {
                "${asset.id}_${dial.width}_${dial.height}"
            } else {
                "${asset.id}_${dial.width}_${dial.height}_crop_${cropRegion.left}_${cropRegion.top}_${cropRegion.right}_${cropRegion.bottom}"
            }
            val result = runCatching {
                val cached = mediaLibrary.readPreparedCache(cacheKey)
                if (cached != null) {
                    val previews = imageLoader.decodePreviewSheet(cached.preview)
                    val sourcePreview = imageLoader.loadSourcePreview(Uri.fromFile(java.io.File(asset.filePath)))
                    PreparedResult(cached.payload, sourcePreview, cached.isAnimation, cached.frameCount, previews)
                } else {
                    val prepared = imageLoader.prepare(
                        Uri.fromFile(java.io.File(asset.filePath)),
                        dial.width,
                        dial.height,
                        budget.toInt(),
                        cropRegion,
                    )
                    mediaLibrary.savePreparedCache(
                        cacheKey,
                        prepared.bytes,
                        imageLoader.previewSheetPng(prepared.previewFrames),
                        prepared.isAnimation,
                        prepared.frameCount,
                    )
                    PreparedResult(prepared.bytes, prepared.preview, prepared.isAnimation, prepared.frameCount, prepared.previewFrames)
                }
            }
            _image.value = result.fold(
                onSuccess = {
                    ImageState.Ready(
                        jpeg = it.payload,
                        preview = it.preview,
                        previewFrames = it.previewFrames,
                        cropRegion = cropRegion,
                        sizeKb = (it.payload.size + 512) / 1024,
                        isAnimation = it.animated,
                        frameCount = it.frames,
                        mediaAssetId = asset.id,
                        mediaTitle = asset.title,
                    )
                },
                onFailure = { t ->
                    if (t is CancellationException) throw t
                    ImageState.Error(t.message ?: t.javaClass.simpleName)
                },
            )
        }
    }

    /** Reads metadata for a picked video and selects an initial short segment. */
    fun onVideoPicked(uri: Uri) {
        viewModelScope.launch(ioDispatcher) {
            runCatching { mediaLibrary.import(uri) }
                .onSuccess { asset -> onVideoAssetPicked(Uri.fromFile(java.io.File(asset.filePath)), asset) }
                .onFailure { _image.value = ImageState.Error(it.message ?: it.javaClass.simpleName) }
        }
    }

    private fun onVideoAssetPicked(uri: Uri, asset: MediaAsset) {
        _video.value = null
        _image.value = ImageState.Preparing
        viewModelScope.launch(ioDispatcher) {
            val result = runCatching { imageLoader.videoDurationMs(uri) }
            result.fold(
                onSuccess = { duration ->
                    if (duration < 1_000) {
                        _image.value = ImageState.Error(
                            context.getString(R.string.video_error_short),
                        )
                    } else {
                        val end = minOf(duration, BadgeImageLoader.MAX_VIDEO_CLIP_MS)
                        _video.value = VideoSelection(uri, duration, 0, end, asset.id, asset.title)
                        _image.value = ImageState.None
                    }
                },
                onFailure = { failure ->
                    _image.value = ImageState.Error(
                        failure.message ?: failure.javaClass.simpleName,
                    )
                },
            )
        }
    }

    /** Updates the chosen video segment and invalidates any prepared payload. */
    fun onVideoSegmentChanged(startMs: Int, endMs: Int) {
        val current = _video.value ?: return
        val maxEnd = minOf(current.durationMs, startMs + BadgeImageLoader.MAX_VIDEO_CLIP_MS)
        val normalizedStart = startMs.coerceIn(0, current.durationMs - 1_000)
        val normalizedEnd = endMs.coerceIn(normalizedStart + 1_000, maxEnd.coerceAtLeast(normalizedStart + 1_000))
        _video.value = current.copy(startMs = normalizedStart, endMs = normalizedEnd)
        _image.value = ImageState.None
    }

    /** Extracts the selected video segment and prepares it as MJPEG/AVI. */
    fun onPrepareVideo() {
        val selected = _video.value ?: return
        val dial = _state.value.profile?.dialInfo ?: return
        val free = _state.value.profile?.remainSpaceBytes
        val budget = (free?.minus(SAFETY_MARGIN_BYTES) ?: DEFAULT_BUDGET_BYTES.toLong())
            .coerceAtLeast(1L)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
        _image.value = ImageState.Preparing
        viewModelScope.launch(ioDispatcher) {
            val cacheKey = "${selected.mediaAssetId}_${dial.width}_${dial.height}_${selected.startMs}_${selected.endMs}"
            val result = runCatching {
                val cached = mediaLibrary.readPreparedCache(cacheKey)
                if (cached != null) {
                    val previews = imageLoader.decodePreviewSheet(cached.preview)
                    PreparedResult(cached.payload, previews.first(), cached.isAnimation, cached.frameCount, previews)
                } else {
                    val prepared = imageLoader.prepareVideo(
                        uri = selected.uri,
                        dialWidth = dial.width,
                        dialHeight = dial.height,
                        maxBytes = budget,
                        startMs = selected.startMs,
                        endMs = selected.endMs,
                    )
                    mediaLibrary.savePreparedCache(
                        cacheKey,
                        prepared.bytes,
                        imageLoader.previewSheetPng(prepared.previewFrames),
                        true,
                        prepared.frameCount,
                    )
                    PreparedResult(prepared.bytes, prepared.preview, true, prepared.frameCount, prepared.previewFrames)
                }
            }
            _image.value = result.fold(
                onSuccess = {
                    ImageState.Ready(
                        jpeg = it.payload,
                        preview = it.preview,
                        previewFrames = it.previewFrames,
                        cropRegion = null,
                        sizeKb = (it.payload.size + 512) / 1024,
                        isAnimation = true,
                        frameCount = it.frames,
                        mediaAssetId = selected.mediaAssetId,
                        mediaTitle = selected.mediaTitle,
                    )
                },
                onFailure = { failure ->
                    if (failure is CancellationException) throw failure
                    ImageState.Error(failure.message ?: failure.javaClass.simpleName)
                },
            )
        }
    }

    fun onSendMedia() {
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
            mediaAssetId = ready.mediaAssetId,
            mediaTitle = ready.mediaTitle,
        )
    }

    fun toggleFavorite(assetId: String) {
        viewModelScope.launch(ioDispatcher) { mediaLibrary.toggleFavorite(assetId) }
    }

    fun deleteAsset(asset: MediaAsset) {
        viewModelScope.launch(ioDispatcher) {
            mediaLibrary.deleteAsset(asset)
            if ((_image.value as? ImageState.Ready)?.mediaAssetId == asset.id) clearImage()
        }
    }

    fun clearTransferHistory() {
        viewModelScope.launch(ioDispatcher) { mediaLibrary.clearHistory() }
    }

    fun clearPreparedCache() {
        viewModelScope.launch(ioDispatcher) { mediaLibrary.clearPreparedCache() }
    }

    fun onCancelTransfer() = transferController.cancel(context)

    fun dismissTransferStatus() = transferController.dismiss()

    fun clearImage() {
        _image.value = ImageState.None
        _video.value = null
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

    private data class PreparedResult(
        val payload: ByteArray,
        val preview: Bitmap,
        val animated: Boolean,
        val frames: Int,
        val previewFrames: List<Bitmap>,
    )
}
