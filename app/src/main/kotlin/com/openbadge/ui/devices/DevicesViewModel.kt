package com.openbadge.ui.devices

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import com.openbadge.core.protocol.transport.BadgeConnection
import com.openbadge.core.protocol.transport.BadgeTransport
import com.openbadge.core.protocol.transport.DiscoveredDevice
import com.openbadge.core.protocol.transport.FitProLink
import com.openbadge.core.protocol.DialInfo
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Bluetooth runtime permissions required by the current Android version. */
object BlePermissions {
    fun required(): Array<String> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        } else {
            // Scanning requires location on Android 11 and below; declared
            // with maxSdkVersion=30 in the manifest.
            arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
        }

    fun hasAll(context: Context): Boolean =
        required().all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        }
}

/**
 * Drives the first hardware-verification slice: scan → connect → read the
 * device profile (dial-info query). No transfers yet; the screen must not
 * promise them.
 */
@HiltViewModel
class DevicesViewModel @Inject constructor(
    private val transport: BadgeTransport,
    @ApplicationContext private val context: Context,
) : ViewModel() {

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
        UiState(hasPermission = BlePermissions.hasAll(context)),
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    private var scanJob: Job? = null
    private var connectJob: Job? = null
    private var connection: BadgeConnection? = null

    /** Called after the permission dialog resolves. */
    fun onPermissionResult() {
        _state.update { it.copy(hasPermission = BlePermissions.hasAll(context)) }
        if (_state.value.hasPermission) startScan()
    }

    fun startScan() {
        if (!BlePermissions.hasAll(context) || scanJob?.isActive == true) return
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

    fun clearError() = _state.update { it.copy(error = null) }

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
