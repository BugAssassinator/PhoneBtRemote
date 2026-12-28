package com.keyboardmouse.bthid.hid

/**
 * Represents the lifecycle and Bluetooth HID connection state observed by the UI.
 */
sealed class HidConnectionState {
    data object Disconnected : HidConnectionState()
    data object Registering : HidConnectionState()
    data object WaitingForHost : HidConnectionState()
    data class Connecting(val deviceName: String) : HidConnectionState()
    data class Connected(val deviceName: String, val deviceAddress: String) : HidConnectionState()
    data class Error(val message: String) : HidConnectionState()
}

data class BondedDeviceItem(
    val name: String,
    val address: String
)
