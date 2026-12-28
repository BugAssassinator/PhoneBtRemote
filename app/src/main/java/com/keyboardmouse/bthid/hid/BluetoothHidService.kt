package com.keyboardmouse.bthid.hid

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import com.keyboardmouse.bthid.MainActivity
import com.keyboardmouse.bthid.R
import kotlinx.coroutines.flow.StateFlow

/**
 * Foreground service keeping the [HidController] and Bluetooth HID connection alive
 * when the phone screen dims or the app moves to the background.
 */
class BluetoothHidService : Service() {

    inner class LocalBinder : Binder() {
        fun getService(): BluetoothHidService = this@BluetoothHidService
    }

    private val binder = LocalBinder()
    private lateinit var controller: HidController

    val connectionState: StateFlow<HidConnectionState>
        get() = controller.connectionState

    val isHidRegistered: StateFlow<Boolean>
        get() = controller.isRegistered

    private var wakeLock: PowerManager.WakeLock? = null
    private var notificationManager: NotificationManager? = null

    override fun onCreate() {
        super.onCreate()
        notificationManager = getSystemService(NotificationManager::class.java)
        createNotificationChannel()
        controller = HidController(this) { state ->
            handleStateTransition(state)
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                controller.shutdown()
                releaseWakeLock()
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_DISCONNECT -> {
                controller.disconnect()
                return START_STICKY
            }
        }

        promoteToForeground(buildNotification(getString(R.string.status_starting)))
        controller.initialize()
        return START_STICKY
    }

    override fun onDestroy() {
        releaseWakeLock()
        controller.shutdown()
        controller.releaseExecutors()
        super.onDestroy()
    }

    fun ensureInitialized() = controller.initialize()

    fun getBondedDevices(): List<BondedDeviceItem> = controller.getBondedDevices()

    fun connectToAddress(address: String): Boolean = controller.connect(address)

    fun disconnectCurrentHost() = controller.disconnect()

    fun sendMouseMove(dx: Int, dy: Int) = controller.sendMouseMove(dx, dy)

    fun sendCursorWiggle(dx: Int = 20, dy: Int = 20, onResult: (Boolean) -> Unit) =
        controller.sendCursorWiggle(dx, dy, onResult)

    fun sendMouseScroll(wheelDelta: Int) = controller.sendMouseScroll(wheelDelta)

    fun sendMouseClick(buttonMask: Byte) = controller.sendMouseClick(buttonMask)

    fun setMouseButton(buttonMask: Byte, pressed: Boolean) =
        controller.setMouseButton(buttonMask, pressed)

    fun sendText(text: CharSequence) = controller.sendText(text)

    fun sendKeyStroke(stroke: HidKeyStroke) = controller.sendKeyStroke(stroke)

    fun sendConsumerKey(usageId: Int) = controller.sendConsumerKey(usageId)

    private fun handleStateTransition(state: HidConnectionState) {
        if (state is HidConnectionState.Connected) {
            acquireWakeLock()
        } else {
            releaseWakeLock()
        }

        val text = when (state) {
            HidConnectionState.Disconnected -> getString(R.string.status_disconnected)
            HidConnectionState.Registering -> getString(R.string.status_starting)
            HidConnectionState.WaitingForHost -> getString(R.string.status_waiting_for_tv)
            is HidConnectionState.Connecting -> getString(R.string.status_connecting, state.deviceName)
            is HidConnectionState.Connected -> getString(R.string.status_connected_to, state.deviceName)
            is HidConnectionState.Error -> state.message
        }
        notificationManager?.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun promoteToForeground(notification: Notification) {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (e: SecurityException) {
            Log.e(TAG, "Unable to promote to connectedDevice foreground service", e)
        } catch (e: IllegalStateException) {
            Log.e(TAG, "Foreground service start disallowed", e)
        }
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.notification_channel_desc)
            setShowBadge(false)
        }
        notificationManager?.createNotificationChannel(channel)
    }

    private fun buildNotification(statusText: String): Notification {
        val openAppIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentPendingIntent = PendingIntent.getActivity(
            this,
            0,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val stopIntent = Intent(this, BluetoothHidService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_bluetooth_remote)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(statusText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentPendingIntent)
            .addAction(0, getString(R.string.action_stop_service), stopPendingIntent)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun acquireWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(PowerManager::class.java) ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:HidConnectionLock").apply {
            setReferenceCounted(false)
            acquire(WAKE_LOCK_TIMEOUT_MS)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) {
                it.release()
            }
        }
    }

    companion object {
        private const val TAG = "BluetoothHidService"
        private const val CHANNEL_ID = "bt_hid_service_channel"
        private const val NOTIFICATION_ID = 1001
        private const val WAKE_LOCK_TIMEOUT_MS = 4 * 60 * 60 * 1000L

        const val ACTION_START = "com.keyboardmouse.bthid.action.START"
        const val ACTION_STOP = "com.keyboardmouse.bthid.action.STOP"
        const val ACTION_DISCONNECT = "com.keyboardmouse.bthid.action.DISCONNECT"
    }
}
