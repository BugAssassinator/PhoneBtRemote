package com.keyboardmouse.bthid

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.keyboardmouse.bthid.databinding.ActivityMainBinding
import com.keyboardmouse.bthid.hid.BluetoothHidService
import com.keyboardmouse.bthid.hid.BondedDeviceItem
import com.keyboardmouse.bthid.hid.HidConnectionState
import com.keyboardmouse.bthid.hid.HidConstants
import com.keyboardmouse.bthid.hid.HidKeyMap
import com.keyboardmouse.bthid.hid.HidKeyStroke
import com.keyboardmouse.bthid.hid.TextDiffUtil
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private var hidService: BluetoothHidService? = null
    private var serviceBound = false
    private var stateObserverJob: Job? = null
    private var currentState: HidConnectionState = HidConnectionState.Disconnected

    private var bondedDevices: List<BondedDeviceItem> = emptyList()
    private lateinit var devicesAdapter: ArrayAdapter<String>
    private var keyboardPanelOpen: Boolean = false

    // Tracks visible EditText contents for TextWatcher diffing
    private var previousInputText: String = ""
    private var suppressTextWatcher: Boolean = false

    private val bluetoothAdapter: BluetoothAdapter? by lazy {
        getSystemService(BluetoothManager::class.java)?.adapter
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
            val binder = service as? BluetoothHidService.LocalBinder ?: return
            val connectedService = binder.getService()
            hidService = connectedService
            serviceBound = true
            observeServiceState(connectedService)
            connectedService.ensureInitialized()
            refreshBondedDevices()
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            stateObserverJob?.cancel()
            stateObserverJob = null
            hidService = null
            serviceBound = false
        }
    }

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (hasRequiredBluetoothPermissions()) {
            ensureBluetoothEnabledAndStartService()
        } else {
            val permanentlyDenied = requiredBluetoothPermissions().any { permission ->
                results[permission] == false && !shouldShowRequestPermissionRationale(permission)
            }
            if (permanentlyDenied) {
                showPermissionSettingsDialog()
            } else {
                Toast.makeText(this, R.string.error_permission_required, Toast.LENGTH_LONG).show()
            }
        }
    }

    private val enableBluetoothLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        if (bluetoothAdapter?.isEnabled == true) {
            startAndBindHidService()
            refreshBondedDevices()
        } else {
            Toast.makeText(this, R.string.toast_bt_required, Toast.LENGTH_SHORT).show()
        }
    }

    private val discoverableLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode > 0) {
            Toast.makeText(
                this,
                getString(R.string.toast_discoverable_enabled, result.resultCode),
                Toast.LENGTH_LONG
            ).show()
        } else {
            Toast.makeText(this, R.string.toast_discoverable_cancelled, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        applyEdgeInsets()
        setupDeviceSpinner()
        setupControls()
        setupVisibleKeyboardInput()
        requestPermissionsOrStart()
    }

    override fun onStart() {
        super.onStart()
        if (hasRequiredBluetoothPermissions() && bluetoothAdapter?.isEnabled == true && !serviceBound) {
            bindService(
                Intent(this, BluetoothHidService::class.java),
                serviceConnection,
                Context.BIND_AUTO_CREATE
            )
        }
        if (hasRequiredBluetoothPermissions()) {
            refreshBondedDevices()
        }
    }

    override fun onStop() {
        stateObserverJob?.cancel()
        stateObserverJob = null
        if (serviceBound) {
            unbindService(serviceConnection)
            serviceBound = false
            hidService = null
        }
        super.onStop()
    }

    private fun applyEdgeInsets() {
        val padStart = binding.rootLayout.paddingStart
        val padTop = binding.rootLayout.paddingTop
        val padEnd = binding.rootLayout.paddingEnd
        val padBottom = binding.rootLayout.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(binding.rootLayout) { view, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime()
            )
            view.setPadding(
                padStart + bars.left,
                padTop + bars.top,
                padEnd + bars.right,
                padBottom + bars.bottom
            )
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun setupDeviceSpinner() {
        devicesAdapter = ArrayAdapter(
            this,
            R.layout.item_spinner_device,
            mutableListOf(getString(R.string.label_no_paired_devices))
        ).apply {
            setDropDownViewResource(R.layout.item_spinner_device_dropdown)
        }
        binding.spinnerDevices.adapter = devicesAdapter
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupControls() {
        binding.btnRefreshDevices.setOnClickListener {
            if (!hasRequiredBluetoothPermissions()) {
                requestPermissionsOrStart()
            } else {
                refreshBondedDevices()
            }
        }

        binding.btnConnect.setOnClickListener {
            if (!hasRequiredBluetoothPermissions()) {
                requestPermissionsOrStart()
                return@setOnClickListener
            }
            if (bluetoothAdapter?.isEnabled != true) {
                promptEnableBluetooth()
                return@setOnClickListener
            }
            if (currentState is HidConnectionState.Connected) {
                hidService?.disconnectCurrentHost()
                return@setOnClickListener
            }
            val service = hidService
            if (service == null) {
                startAndBindHidService()
                Toast.makeText(this, R.string.status_starting, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val selected = selectedBondedDevice()
            if (selected == null) {
                Toast.makeText(this, R.string.toast_select_device_first, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val started = service.connectToAddress(selected.address)
            val msgRes = if (started) R.string.toast_connect_initiated else R.string.toast_connect_failed
            Toast.makeText(this, getString(msgRes, selected.name), Toast.LENGTH_SHORT).show()
        }

        binding.btnDiscoverable.setOnClickListener {
            triggerMakeDiscoverable()
        }

        binding.btnTestWiggle.setOnClickListener { view ->
            view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            val service = hidService
            if (service == null) {
                Toast.makeText(this, R.string.toast_wiggle_failed, Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            service.sendCursorWiggle(dx = 20, dy = 20) { ok ->
                runOnUiThread {
                    val res = if (ok) R.string.toast_wiggle_sent else R.string.toast_wiggle_failed
                    Toast.makeText(this, res, Toast.LENGTH_SHORT).show()
                }
            }
        }

        // Multi-touch trackpad callbacks (Report ID 1: strictly 4 bytes)
        binding.trackpadView.onCursorMove = { dx, dy ->
            hidService?.sendMouseMove(dx, dy)
        }
        binding.trackpadView.onScroll = { wheelDelta ->
            hidService?.sendMouseScroll(wheelDelta)
        }
        binding.trackpadView.onLeftClick = {
            hidService?.sendMouseClick(HidConstants.MOUSE_BUTTON_LEFT)
        }
        binding.trackpadView.onRightClick = {
            hidService?.sendMouseClick(HidConstants.MOUSE_BUTTON_RIGHT)
        }

        // Mouse buttons support click and hold-to-drag
        binding.btnLeftClick.setOnTouchListener { view, event ->
            handleMouseButtonTouch(view, event, HidConstants.MOUSE_BUTTON_LEFT)
        }
        binding.btnRightClick.setOnTouchListener { view, event ->
            handleMouseButtonTouch(view, event, HidConstants.MOUSE_BUTTON_RIGHT)
        }

        // Back (AC Back 0x0224) & Home (AC Home 0x0223) via Consumer Control (Report ID 3)
        attachRemoteHaptics(binding.btnBack)
        binding.btnBack.setOnClickListener {
            hidService?.sendConsumerKey(HidConstants.CONSUMER_AC_BACK)
        }
        attachRemoteHaptics(binding.btnHome)
        binding.btnHome.setOnClickListener {
            hidService?.sendConsumerKey(HidConstants.CONSUMER_AC_HOME)
        }

        // Physical remote 5-way D-Pad (Report ID 2)
        attachRemoteHaptics(binding.btnDpadUp)
        binding.btnDpadUp.setOnClickListener { sendSpecialKey(HidKeyMap.KEY_UP_ARROW) }
        attachRemoteHaptics(binding.btnDpadDown)
        binding.btnDpadDown.setOnClickListener { sendSpecialKey(HidKeyMap.KEY_DOWN_ARROW) }
        attachRemoteHaptics(binding.btnDpadLeft)
        binding.btnDpadLeft.setOnClickListener { sendSpecialKey(HidKeyMap.KEY_LEFT_ARROW) }
        attachRemoteHaptics(binding.btnDpadRight)
        binding.btnDpadRight.setOnClickListener { sendSpecialKey(HidKeyMap.KEY_RIGHT_ARROW) }
        attachRemoteHaptics(binding.btnDpadOk)
        binding.btnDpadOk.setOnClickListener { sendSpecialKey(HidKeyMap.KEY_ENTER) }

        // Keyboard panel toggle button
        attachRemoteHaptics(binding.btnKeyboardToggle)
        binding.btnKeyboardToggle.setOnClickListener {
            setKeyboardPanelOpen(!keyboardPanelOpen)
        }

        // Extra keyboard utility keys
        attachRemoteHaptics(binding.btnKeyEsc)
        binding.btnKeyEsc.setOnClickListener { sendSpecialKey(HidKeyMap.KEY_ESCAPE) }
        attachRemoteHaptics(binding.btnKeyTab)
        binding.btnKeyTab.setOnClickListener { sendSpecialKey(HidKeyMap.KEY_TAB) }
        attachRemoteHaptics(binding.btnKeyDel)
        binding.btnKeyDel.setOnClickListener { sendSpecialKey(HidKeyMap.KEY_DELETE) }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachRemoteHaptics(view: View) {
        view.setOnTouchListener { v, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                v.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
            }
            // Return false so Material ripple and OnClickListener continue normally
            false
        }
    }

    private fun setKeyboardPanelOpen(open: Boolean) {
        keyboardPanelOpen = open
        val imm = getSystemService(InputMethodManager::class.java)
        if (open) {
            binding.keyboardPanel.visibility = View.VISIBLE
            binding.keyboardInput.requestFocus()
            binding.keyboardInput.post {
                imm?.showSoftInput(binding.keyboardInput, InputMethodManager.SHOW_IMPLICIT)
            }
        } else {
            binding.keyboardPanel.visibility = View.GONE
            imm?.hideSoftInputFromWindow(binding.keyboardInput.windowToken, 0)
            binding.keyboardInput.clearFocus()
        }
    }

    private fun setupVisibleKeyboardInput() {
        binding.keyboardInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit

            override fun afterTextChanged(s: Editable?) {
                if (suppressTextWatcher) return
                val current = s?.toString().orEmpty()
                val diff = TextDiffUtil.computeDiff(previousInputText, current)
                previousInputText = current

                repeat(diff.backspaces) {
                    sendSpecialKey(HidKeyMap.KEY_BACKSPACE)
                }
                if (diff.addedText.isNotEmpty()) {
                    hidService?.sendText(diff.addedText)
                }
            }
        })

        binding.keyboardInput.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEND ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                actionId == EditorInfo.IME_NULL
            ) {
                sendSpecialKey(HidKeyMap.KEY_ENTER)
                true
            } else {
                false
            }
        }

        attachRemoteHaptics(binding.btnSendEnter)
        binding.btnSendEnter.setOnClickListener {
            sendSpecialKey(HidKeyMap.KEY_ENTER)
        }

        attachRemoteHaptics(binding.btnBackspace)
        binding.btnBackspace.setOnClickListener {
            sendSpecialKey(HidKeyMap.KEY_BACKSPACE)
            val current = binding.keyboardInput.text?.toString().orEmpty()
            if (current.isNotEmpty()) {
                setInputTextSilently(current.dropLast(1))
            }
        }

        attachRemoteHaptics(binding.btnClearBox)
        binding.btnClearBox.setOnClickListener {
            setInputTextSilently("")
        }
    }

    private fun setInputTextSilently(value: String) {
        suppressTextWatcher = true
        binding.keyboardInput.setText(value)
        binding.keyboardInput.setSelection(value.length)
        previousInputText = value
        suppressTextWatcher = false
    }

    private fun handleMouseButtonTouch(view: View, event: MotionEvent, buttonMask: Byte): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                view.isPressed = true
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                hidService?.setMouseButton(buttonMask, true)
                return true
            }
            MotionEvent.ACTION_UP -> {
                view.isPressed = false
                hidService?.setMouseButton(buttonMask, false)
                view.performClick()
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                view.isPressed = false
                hidService?.setMouseButton(buttonMask, false)
                return true
            }
        }
        return false
    }

    private fun sendSpecialKey(hidKeyCode: Byte) {
        hidService?.sendKeyStroke(HidKeyStroke(hidKeyCode))
    }

    @SuppressLint("MissingPermission")
    private fun refreshBondedDevices() {
        val previouslySelectedAddress = selectedBondedDevice()?.address
        val list = hidService?.getBondedDevices() ?: run {
            if (!hasRequiredBluetoothPermissions()) return
            try {
                bluetoothAdapter?.bondedDevices.orEmpty()
                    .map {
                        val safeName = try {
                            it.name?.takeIf { n -> n.isNotBlank() } ?: it.address
                        } catch (_: SecurityException) {
                            it.address
                        }
                        BondedDeviceItem(name = safeName, address = it.address)
                    }
                    .sortedBy { it.name.lowercase() }
            } catch (_: SecurityException) {
                emptyList()
            }
        }

        bondedDevices = list
        devicesAdapter.clear()
        if (list.isEmpty()) {
            devicesAdapter.add(getString(R.string.label_no_paired_devices))
            devicesAdapter.notifyDataSetChanged()
            binding.spinnerDevices.isEnabled = false
            return
        }

        binding.spinnerDevices.isEnabled = true
        devicesAdapter.addAll(list.map { "${it.name} (${it.address})" })
        devicesAdapter.notifyDataSetChanged()

        val restoreIndex = previouslySelectedAddress?.let { addr ->
            list.indexOfFirst { it.address == addr }.takeIf { it >= 0 }
        } ?: list.indexOfFirst { it.name.contains("haier", ignoreCase = true) || it.name.contains("tv", ignoreCase = true) }
            .takeIf { it >= 0 }
            ?: 0

        binding.spinnerDevices.setSelection(restoreIndex)
    }

    private fun selectedBondedDevice(): BondedDeviceItem? {
        if (bondedDevices.isEmpty()) return null
        val pos = binding.spinnerDevices.selectedItemPosition
        return bondedDevices.getOrNull(pos)
    }

    private fun requestPermissionsOrStart() {
        val missing = requiredPermissionsToRequest().filter { permission ->
            ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            ensureBluetoothEnabledAndStartService()
        } else {
            permissionLauncher.launch(missing.toTypedArray())
        }
    }

    private fun requiredBluetoothPermissions(): List<String> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_SCAN,
                Manifest.permission.BLUETOOTH_ADVERTISE
            )
        } else {
            emptyList()
        }
    }

    private fun requiredPermissionsToRequest(): List<String> {
        val list = requiredBluetoothPermissions().toMutableList()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            list.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        return list
    }

    private fun hasRequiredBluetoothPermissions(): Boolean {
        return requiredBluetoothPermissions().all { permission ->
            ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED
        }
    }

    private fun ensureBluetoothEnabledAndStartService() {
        val adapter = bluetoothAdapter
        if (adapter == null) {
            renderState(HidConnectionState.Error(getString(R.string.error_no_bluetooth)))
            return
        }
        if (!adapter.isEnabled) {
            promptEnableBluetooth()
            return
        }
        startAndBindHidService()
        refreshBondedDevices()
    }

    private fun promptEnableBluetooth() {
        try {
            enableBluetoothLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
        } catch (_: SecurityException) {
            Toast.makeText(this, R.string.error_permission_required, Toast.LENGTH_SHORT).show()
        }
    }

    private fun startAndBindHidService() {
        val serviceIntent = Intent(this, BluetoothHidService::class.java).apply {
            action = BluetoothHidService.ACTION_START
        }
        ContextCompat.startForegroundService(this, serviceIntent)
        if (!serviceBound) {
            bindService(serviceIntent, serviceConnection, Context.BIND_AUTO_CREATE)
        } else {
            hidService?.ensureInitialized()
        }
    }

    private fun triggerMakeDiscoverable() {
        if (!hasRequiredBluetoothPermissions()) {
            requestPermissionsOrStart()
            return
        }
        if (bluetoothAdapter?.isEnabled == true) {
            startAndBindHidService()
        }
        val intent = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
            putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, DISCOVERABLE_DURATION_SEC)
        }
        try {
            discoverableLauncher.launch(intent)
        } catch (_: SecurityException) {
            Toast.makeText(this, R.string.error_permission_required, Toast.LENGTH_SHORT).show()
        }
    }

    private fun observeServiceState(service: BluetoothHidService) {
        stateObserverJob?.cancel()
        stateObserverJob = lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                service.connectionState.collect { state ->
                    renderState(state)
                }
            }
        }
    }

    private fun renderState(state: HidConnectionState) {
        currentState = state
        val dotColorRes: Int
        val statusLabel: String
        val connectButtonTextRes: Int

        when (state) {
            HidConnectionState.Disconnected -> {
                dotColorRes = R.color.status_idle
                statusLabel = getString(R.string.status_disconnected)
                connectButtonTextRes = R.string.btn_connect_tv
            }
            HidConnectionState.Registering -> {
                dotColorRes = R.color.status_connecting
                statusLabel = getString(R.string.status_starting)
                connectButtonTextRes = R.string.btn_connect_tv
            }
            HidConnectionState.WaitingForHost -> {
                dotColorRes = R.color.status_connecting
                statusLabel = getString(R.string.status_waiting_for_tv)
                connectButtonTextRes = R.string.btn_connect_tv
            }
            is HidConnectionState.Connecting -> {
                dotColorRes = R.color.status_connecting
                statusLabel = getString(R.string.status_connecting, state.deviceName)
                connectButtonTextRes = R.string.btn_connect_tv
            }
            is HidConnectionState.Connected -> {
                dotColorRes = R.color.status_connected
                statusLabel = getString(R.string.status_connected_to, state.deviceName)
                connectButtonTextRes = R.string.btn_disconnect
            }
            is HidConnectionState.Error -> {
                dotColorRes = R.color.status_disconnected
                statusLabel = state.message
                connectButtonTextRes = R.string.btn_connect_tv
            }
        }

        binding.statusText.text = statusLabel
        binding.btnConnect.setText(connectButtonTextRes)
        val dotDrawable = binding.statusDot.background.mutate() as? GradientDrawable
        dotDrawable?.setColor(ContextCompat.getColor(this, dotColorRes))
    }

    private fun showPermissionSettingsDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.dialog_permission_title)
            .setMessage(R.string.dialog_permission_message)
            .setPositiveButton(R.string.dialog_settings) { _, _ ->
                val intent = Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", packageName, null)
                )
                startActivity(intent)
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    companion object {
        private const val DISCOVERABLE_DURATION_SEC = 300
    }
}
