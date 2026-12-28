package com.keyboardmouse.bthid.hid

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.content.ContextCompat
import com.keyboardmouse.bthid.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * Encapsulates BluetoothHidDevice registration, explicit device connection, protocol callbacks,
 * and strictly aligned Report ID 1 (4-byte mouse) / Report ID 2 (8-byte keyboard) transmission.
 */
class HidController(
    private val context: Context,
    private val onStateChangedCallback: (HidConnectionState) -> Unit
) {
    private val _connectionState = MutableStateFlow<HidConnectionState>(HidConnectionState.Disconnected)
    val connectionState: StateFlow<HidConnectionState> = _connectionState.asStateFlow()

    private val _isRegistered = MutableStateFlow(false)
    val isRegistered: StateFlow<Boolean> = _isRegistered.asStateFlow()

    private val callbackExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    private val reportExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private val bluetoothAdapter: BluetoothAdapter? =
        context.getSystemService(BluetoothManager::class.java)?.adapter

    private var hidDevice: BluetoothHidDevice? = null

    @Volatile
    private var hostDevice: BluetoothDevice? = null

    @Volatile
    private var protocolMode: Byte = BluetoothHidDevice.PROTOCOL_REPORT_MODE

    private val heldMouseButtons = AtomicInteger(0)

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            Log.i(TAG, "HID_DEVICE profile proxy connected")
            hidDevice = proxy as BluetoothHidDevice
            registerApp()
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            Log.w(TAG, "HID_DEVICE profile proxy disconnected")
            hidDevice = null
            hostDevice = null
            _isRegistered.value = false
            heldMouseButtons.set(0)
            emitState(HidConnectionState.Disconnected)
        }
    }

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        @SuppressLint("MissingPermission")
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            Log.i(TAG, "onAppStatusChanged: registered=$registered, plugged=${safeDeviceName(pluggedDevice)}")
            _isRegistered.value = registered
            if (!registered) {
                hostDevice = null
                heldMouseButtons.set(0)
                emitState(HidConnectionState.Disconnected)
                return
            }

            // First check the pluggedDevice reported by the framework
            if (pluggedDevice != null) {
                hostDevice = pluggedDevice
                if (syncStateForDevice(pluggedDevice)) {
                    return
                }
            }

            // Also inspect any host already connected/connecting at the HID profile layer
            val hid = hidDevice
            if (hid != null && hasConnectPermission()) {
                try {
                    val active = hid.getDevicesMatchingConnectionStates(
                        intArrayOf(
                            BluetoothProfile.STATE_CONNECTED,
                            BluetoothProfile.STATE_CONNECTING
                        )
                    )
                    val first = active.firstOrNull()
                    if (first != null) {
                        hostDevice = first
                        if (syncStateForDevice(first)) {
                            return
                        }
                    }
                } catch (e: SecurityException) {
                    Log.w(TAG, "SecurityException querying active HID devices", e)
                }
            }

            emitState(HidConnectionState.WaitingForHost)
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            val name = safeDeviceName(device)
            Log.i(TAG, "onConnectionStateChanged: device=$name, state=$state")
            when (state) {
                BluetoothProfile.STATE_CONNECTING -> {
                    hostDevice = device
                    emitState(HidConnectionState.Connecting(name))
                }
                BluetoothProfile.STATE_CONNECTED -> {
                    hostDevice = device
                    emitState(HidConnectionState.Connected(name, device.address))
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (hostDevice?.address == device.address) {
                        hostDevice = null
                        heldMouseButtons.set(0)
                    }
                    emitState(
                        if (_isRegistered.value) HidConnectionState.WaitingForHost
                        else HidConnectionState.Disconnected
                    )
                }
                BluetoothProfile.STATE_DISCONNECTING -> {
                    emitState(HidConnectionState.Connecting(name))
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            if (!hasConnectPermission()) return
            val reportId = id.toInt() and 0xFF
            val payload = HidConstants.emptyReportForId(reportId)
            try {
                if (payload != null) {
                    Log.d(TAG, "onGetReport id=$reportId type=$type -> replying ${payload.size} zero bytes")
                    hidDevice?.replyReport(device, type, id, payload)
                } else {
                    Log.w(TAG, "onGetReport unknown id=$reportId")
                    hidDevice?.reportError(device, BluetoothHidDevice.ERROR_RSP_INVALID_RPT_ID)
                }
            } catch (e: SecurityException) {
                Log.w(TAG, "SecurityException on onGetReport", e)
            }
        }

        @SuppressLint("MissingPermission")
        override fun onSetReport(device: BluetoothDevice, type: Byte, id: Byte, data: ByteArray) {
            if (!hasConnectPermission()) return
            try {
                hidDevice?.reportError(device, BluetoothHidDevice.ERROR_RSP_SUCCESS)
            } catch (e: SecurityException) {
                Log.w(TAG, "SecurityException on onSetReport", e)
            }
        }

        override fun onSetProtocol(device: BluetoothDevice, protocol: Byte) {
            protocolMode = protocol
            val modeName = if (protocol == BluetoothHidDevice.PROTOCOL_BOOT_MODE) "BOOT" else "REPORT"
            Log.i(TAG, "onSetProtocol: device=${safeDeviceName(device)}, protocol=$modeName ($protocol)")
        }

        override fun onVirtualCableUnplug(device: BluetoothDevice) {
            Log.i(TAG, "onVirtualCableUnplug: ${safeDeviceName(device)}")
            if (hostDevice?.address == device.address) {
                hostDevice = null
                heldMouseButtons.set(0)
                emitState(
                    if (_isRegistered.value) HidConnectionState.WaitingForHost
                    else HidConnectionState.Disconnected
                )
            }
        }
    }

    fun initialize() {
        val adapter = bluetoothAdapter
        if (adapter == null) {
            emitState(HidConnectionState.Error(context.getString(R.string.error_no_bluetooth)))
            return
        }
        if (!hasConnectPermission()) {
            emitState(HidConnectionState.Error(context.getString(R.string.error_permission_required)))
            return
        }
        if (!adapter.isEnabled) {
            emitState(HidConnectionState.Error(context.getString(R.string.error_bluetooth_disabled)))
            return
        }

        if (hidDevice != null) {
            if (!_isRegistered.value) {
                registerApp()
            } else {
                // Re-sync current connection state when UI binds back
                val currentHost = hostDevice
                if (currentHost != null) {
                    syncStateForDevice(currentHost)
                }
            }
            return
        }

        emitState(HidConnectionState.Registering)
        try {
            val ok = adapter.getProfileProxy(context, profileListener, BluetoothProfile.HID_DEVICE)
            if (!ok) {
                emitState(HidConnectionState.Error(context.getString(R.string.error_hid_unsupported)))
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Missing permission acquiring HID_DEVICE proxy", e)
            emitState(HidConnectionState.Error(context.getString(R.string.error_permission_required)))
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerApp() {
        val hid = hidDevice ?: return
        if (!hasConnectPermission()) {
            emitState(HidConnectionState.Error(context.getString(R.string.error_permission_required)))
            return
        }

        val sdpSettings = BluetoothHidDeviceAppSdpSettings(
            HidConstants.SDP_NAME,
            HidConstants.SDP_DESCRIPTION,
            HidConstants.SDP_PROVIDER,
            BluetoothHidDevice.SUBCLASS1_COMBO,
            HidConstants.REPORT_DESCRIPTOR
        )

        emitState(HidConnectionState.Registering)
        try {
            val accepted = hid.registerApp(sdpSettings, null, null, callbackExecutor, hidCallback)
            Log.i(TAG, "registerApp(SUBCLASS1_COMBO, ${HidConstants.REPORT_DESCRIPTOR.size}B) = $accepted")
            if (!accepted) {
                emitState(HidConnectionState.Error(context.getString(R.string.error_register_failed)))
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException registering HID app", e)
            emitState(HidConnectionState.Error(context.getString(R.string.error_permission_required)))
        }
    }

    @SuppressLint("MissingPermission")
    fun getBondedDevices(): List<BondedDeviceItem> {
        if (!hasConnectPermission()) return emptyList()
        val adapter = bluetoothAdapter ?: return emptyList()
        return try {
            adapter.bondedDevices.orEmpty()
                .map { BondedDeviceItem(name = safeDeviceName(it), address = it.address) }
                .sortedBy { it.name.lowercase() }
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException reading bonded devices", e)
            emptyList()
        }
    }

    /**
     * Explicitly initiates a Bluetooth HID peripheral connection to the selected paired device.
     */
    @SuppressLint("MissingPermission")
    fun connect(address: String): Boolean {
        val adapter = bluetoothAdapter
        val hid = hidDevice
        if (adapter == null || hid == null || !_isRegistered.value) {
            Log.w(TAG, "connect called before HID app registered; initializing")
            initialize()
            return false
        }
        if (!hasConnectPermission()) {
            emitState(HidConnectionState.Error(context.getString(R.string.error_permission_required)))
            return false
        }

        return try {
            val device = adapter.getRemoteDevice(address)
            val name = safeDeviceName(device)
            hostDevice = device

            val existingState = hid.getConnectionState(device)
            if (existingState == BluetoothProfile.STATE_CONNECTED) {
                emitState(HidConnectionState.Connected(name, device.address))
                return true
            }

            emitState(HidConnectionState.Connecting(name))
            val initiated = hid.connect(device)
            Log.i(TAG, "hid.connect($name / $address) = $initiated")
            if (!initiated) {
                emitState(HidConnectionState.WaitingForHost)
            }
            initiated
        } catch (e: IllegalArgumentException) {
            Log.e(TAG, "Invalid Bluetooth address: $address", e)
            false
        } catch (e: SecurityException) {
            Log.e(TAG, "SecurityException connecting to $address", e)
            emitState(HidConnectionState.Error(context.getString(R.string.error_permission_required)))
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun disconnect() {
        val hid = hidDevice ?: return
        val device = hostDevice ?: return
        if (!hasConnectPermission()) return
        try {
            hid.disconnect(device)
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException disconnecting host", e)
        }
    }

    fun sendMouseMove(dx: Int, dy: Int) {
        val chunks = HidConstants.chunkRelativeDeltas(dx, dy, 0)
        if (chunks.isEmpty()) return
        reportExecutor.execute {
            val buttons = heldMouseButtons.get().toByte()
            for ((cx, cy, _) in chunks) {
                sendMouseReportInternal(buttons, cx, cy, 0)
            }
        }
    }

    /**
     * Immediately sends a diagnostic mouse movement (dx=20, dy=20) and returns whether
     * the Bluetooth stack accepted the 4-byte Report ID 1 packet.
     */
    fun sendCursorWiggle(dx: Int = 20, dy: Int = 20, onResult: (Boolean) -> Unit) {
        reportExecutor.execute {
            val buttons = heldMouseButtons.get().toByte()
            val ok = sendMouseReportInternal(buttons, dx, dy, 0)
            onResult(ok)
        }
    }

    fun sendMouseScroll(wheelDelta: Int) {
        val chunks = HidConstants.chunkRelativeDeltas(0, 0, wheelDelta)
        if (chunks.isEmpty()) return
        reportExecutor.execute {
            val buttons = heldMouseButtons.get().toByte()
            for ((_, _, cw) in chunks) {
                sendMouseReportInternal(buttons, 0, 0, cw)
            }
        }
    }

    fun sendMouseClick(buttonMask: Byte) {
        reportExecutor.execute {
            val base = heldMouseButtons.get()
            val downMask = (base or (buttonMask.toInt() and 0xFF)).toByte()
            sendMouseReportInternal(downMask, 0, 0, 0)
            sleepQuietly(CLICK_HOLD_MS)
            sendMouseReportInternal(base.toByte(), 0, 0, 0)
        }
    }

    fun setMouseButton(buttonMask: Byte, pressed: Boolean) {
        reportExecutor.execute {
            val updated = heldMouseButtons.updateAndGet { current ->
                if (pressed) {
                    current or (buttonMask.toInt() and 0xFF)
                } else {
                    current and (buttonMask.toInt() and 0xFF).inv()
                }
            }.toByte()
            sendMouseReportInternal(updated, 0, 0, 0)
        }
    }

    fun sendText(text: CharSequence) {
        for (i in 0 until text.length) {
            HidKeyMap.fromChar(text[i])?.let { sendKeyStroke(it) }
        }
    }

    fun sendKeyStroke(stroke: HidKeyStroke) {
        reportExecutor.execute {
            val pressReport = HidConstants.buildKeyboardReport(stroke.modifier, stroke.keyCode)
            sendReportInternal(HidConstants.REPORT_ID_KEYBOARD, pressReport)
            sleepQuietly(KEY_HOLD_MS)
            // Always follow every key press report with an all-zero 8-byte release report
            sendReportInternal(
                HidConstants.REPORT_ID_KEYBOARD,
                HidConstants.EMPTY_KEYBOARD_REPORT.copyOf()
            )
            sleepQuietly(KEY_GAP_MS)
        }
    }

    /**
     * Sends a 16-bit little-endian Consumer Control usage ID on Report ID 3
     * (e.g. 0x0223 AC Home, 0x0224 AC Back), waits 15ms, then sends the 2-byte release report.
     */
    fun sendConsumerKey(usageId: Int) {
        reportExecutor.execute {
            sendReportInternal(
                HidConstants.REPORT_ID_CONSUMER,
                HidConstants.buildConsumerReport(usageId)
            )
            sleepQuietly(CONSUMER_HOLD_MS)
            sendReportInternal(
                HidConstants.REPORT_ID_CONSUMER,
                HidConstants.EMPTY_CONSUMER_REPORT.copyOf()
            )
        }
    }

    private fun sendMouseReportInternal(buttons: Byte, dx: Int, dy: Int, wheel: Int): Boolean {
        val payload = byteArrayOf(
            buttons,
            dx.coerceIn(-127, 127).toByte(),
            dy.coerceIn(-127, 127).toByte(),
            wheel.coerceIn(-127, 127).toByte()
        )
        return sendReportInternal(HidConstants.REPORT_ID_MOUSE, payload)
    }

    @SuppressLint("MissingPermission")
    private fun sendReportInternal(reportId: Int, payload: ByteArray): Boolean {
        val hid = hidDevice
        val device = hostDevice
        if (hid == null || device == null) {
            Log.w(TAG, "sendReport(id=$reportId) skipped: hid=$hid device=$device")
            return false
        }
        if (!hasConnectPermission()) {
            Log.w(TAG, "sendReport(id=$reportId) skipped: missing BLUETOOTH_CONNECT permission")
            return false
        }
        return try {
            val ok = hid.sendReport(device, reportId, payload)
            if (!ok) {
                Log.w(
                    TAG,
                    "sendReport(id=$reportId, len=${payload.size}, mode=$protocolMode) returned false"
                )
            }
            ok
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException sending report id=$reportId", e)
            false
        }
    }

    @SuppressLint("MissingPermission")
    private fun syncStateForDevice(device: BluetoothDevice): Boolean {
        val hid = hidDevice ?: return false
        if (!hasConnectPermission()) return false
        return try {
            when (hid.getConnectionState(device)) {
                BluetoothProfile.STATE_CONNECTED -> {
                    emitState(HidConnectionState.Connected(safeDeviceName(device), device.address))
                    true
                }
                BluetoothProfile.STATE_CONNECTING -> {
                    emitState(HidConnectionState.Connecting(safeDeviceName(device)))
                    true
                }
                else -> false
            }
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException syncing state for device", e)
            false
        }
    }

    @SuppressLint("MissingPermission")
    fun shutdown() {
        val hid = hidDevice
        val adapter = bluetoothAdapter
        hidDevice = null
        hostDevice = null
        _isRegistered.value = false
        heldMouseButtons.set(0)
        if (hid != null && hasConnectPermission()) {
            try {
                hid.unregisterApp()
            } catch (e: SecurityException) {
                Log.w(TAG, "SecurityException unregistering HID app", e)
            }
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid)
        }
        emitState(HidConnectionState.Disconnected)
    }

    fun releaseExecutors() {
        callbackExecutor.shutdownNow()
        reportExecutor.shutdownNow()
    }

    private fun emitState(state: HidConnectionState) {
        _connectionState.value = state
        onStateChangedCallback(state)
    }

    @SuppressLint("MissingPermission")
    private fun safeDeviceName(device: BluetoothDevice?): String {
        if (device == null) return context.getString(R.string.unknown_device)
        if (!hasConnectPermission()) return device.address
        return try {
            device.name?.takeIf { it.isNotBlank() } ?: device.address
        } catch (_: SecurityException) {
            device.address
        }
    }

    private fun hasConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    private fun sleepQuietly(ms: Long) {
        try {
            Thread.sleep(ms)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
    }

    companion object {
        private const val TAG = "HidController"
        private const val CLICK_HOLD_MS = 18L
        private const val KEY_HOLD_MS = 12L
        private const val KEY_GAP_MS = 8L
        private const val CONSUMER_HOLD_MS = 15L
    }
}
