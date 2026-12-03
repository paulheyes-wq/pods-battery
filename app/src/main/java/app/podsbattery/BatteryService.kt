package app.podsbattery

import android.annotation.SuppressLint
import android.app.Service
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import app.podsbattery.Aap.toHex

/**
 * Runs in the foreground: watches for the AirPods connecting, opens Apple's control channel to
 * them, keeps the ongoing notification up to date, and shows the pop-down alert when they
 * connect (which is what opening the case does).
 */
@SuppressLint("MissingPermission") // every Bluetooth call happens after Permissions.bluetoothGranted()
class BatteryService : Service() {

    private val main = Handler(Looper.getMainLooper())
    private val adapter: BluetoothAdapter? by lazy { getSystemService(BluetoothManager::class.java).adapter }
    private var receiverRegistered = false
    private var lastNotified: String? = null
    /** Show the pop-down with the first battery packet after a fresh connection. */
    private var popupPending = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!Permissions.bluetoothGranted(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        Notifications.createChannels(this)
        startForeground(
            Notifications.ID_STATUS,
            Notifications.status(this, PodsRepository.state.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE,
        )
        if (!receiverRegistered) {
            registerReceiver(receiver, IntentFilter().apply {
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(BluetoothDevice.ACTION_ACL_CONNECTED)
                addAction(BluetoothDevice.ACTION_ACL_DISCONNECTED)
            })
            receiverRegistered = true
            PodsRepository.update { it.copy(bluetoothOn = adapter?.isEnabled == true) }
            loadConnectedDevices()
        }
        refreshStatus()
        return START_STICKY
    }

    override fun onDestroy() {
        PodsRepository.client?.stop()
        PodsRepository.client = null
        if (receiverRegistered) unregisterReceiver(receiver)
        receiverRegistered = false
        super.onDestroy()
    }

    // --- connection tracking ----------------------------------------------------------------

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    val on = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR) == BluetoothAdapter.STATE_ON
                    PodsRepository.update { it.copy(bluetoothOn = on) }
                    if (!on) disconnect()
                    refreshStatus()
                }
                BluetoothDevice.ACTION_ACL_CONNECTED ->
                    deviceFrom(intent)?.let { onConnected(it, fresh = true) }
                BluetoothDevice.ACTION_ACL_DISCONNECTED ->
                    deviceFrom(intent)?.takeIf { it.address == PodsRepository.client?.address }?.let { disconnect() }
            }
        }
    }

    private fun deviceFrom(intent: Intent): BluetoothDevice? =
        intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)

    /** On start, ask the audio profiles which devices are already connected. No pop-down for those. */
    private fun loadConnectedDevices() {
        val bt = adapter ?: return
        for (profile in intArrayOf(BluetoothProfile.A2DP, BluetoothProfile.HEADSET)) {
            bt.getProfileProxy(this, object : BluetoothProfile.ServiceListener {
                override fun onServiceConnected(p: Int, proxy: BluetoothProfile) {
                    try {
                        proxy.connectedDevices.forEach { onConnected(it, fresh = false) }
                    } finally {
                        bt.closeProfileProxy(p, proxy)
                    }
                }
                override fun onServiceDisconnected(p: Int) {}
            }, profile)
        }
    }

    private fun onConnected(device: BluetoothDevice, fresh: Boolean) = main.post {
        val name = device.name ?: return@post
        if (!isAirPods(name)) return@post
        val current = PodsRepository.client
        if (current != null && current.address == device.address) return@post
        current?.stop()

        popupPending = fresh
        PodsRepository.update {
            it.copy(connected = true, name = name, link = Link.CONNECTING, error = null)
        }
        val client = AapClient(
            device,
            onOpen = { main.post { PodsRepository.update { it.copy(link = Link.OPEN, error = null) }; refreshStatus() } },
            onMessage = { msg, raw -> main.post { handle(msg, raw) } },
            onClosed = { error ->
                main.post {
                    if (PodsRepository.client?.address == device.address) {
                        PodsRepository.client = null
                        PodsRepository.update { it.copy(link = if (error != null) Link.FAILED else Link.DISCONNECTED, error = error) }
                        refreshStatus()
                    }
                }
            },
        )
        PodsRepository.client = client
        client.start()
        refreshStatus()
    }

    private fun disconnect() {
        PodsRepository.client?.stop()
        PodsRepository.client = null
        popupPending = false
        PodsRepository.update { it.copy(connected = false, link = Link.DISCONNECTED, error = null, noiseMode = null) }
        refreshStatus()
    }

    private fun handle(msg: Aap.Message, raw: ByteArray) {
        when (msg) {
            is Aap.Message.BatteryUpdate -> {
                PodsRepository.update {
                    it.copy(battery = msg.battery, batteryAt = System.currentTimeMillis(), lastPacketHex = raw.toHex())
                }
                if (popupPending && Permissions.notificationsGranted(this)) {
                    popupPending = false
                    Notifications.showCaseOpened(this, PodsRepository.state.value)
                }
            }
            is Aap.Message.NoiseModeUpdate -> PodsRepository.update { it.copy(noiseMode = msg.mode) }
            is Aap.Message.EarUpdate -> {
                // The AirPods don't resend battery when a bud leaves the case, so a bud that's out of
                // the case can't still be charging. (Ear packets say primary/secondary, not left/right.)
                if (msg.primary != IN_CASE && msg.secondary != IN_CASE) PodsRepository.update { s ->
                    val b = s.battery
                    if (b == null) s
                    else s.copy(battery = b.copy(left = b.left?.copy(charging = false), right = b.right?.copy(charging = false)))
                }
            }
        }
        refreshStatus()
    }

    private fun refreshStatus() {
        val state = PodsRepository.state.value
        val shown = Notifications.status(this, state).extras.let {
            "${it.getCharSequence("android.title")}|${it.getCharSequence("android.text")}"
        }
        if (shown != lastNotified) {
            lastNotified = shown
            Notifications.updateStatus(this, state)
        }
    }

    companion object {
        private const val TAG = "PodsBattery"
        private const val IN_CASE = 2

        fun isAirPods(name: String) = name.contains("AirPods", ignoreCase = true)

        fun start(context: Context) {
            if (!Permissions.bluetoothGranted(context)) return
            try {
                context.startForegroundService(Intent(context, BatteryService::class.java))
            } catch (e: Exception) {
                // Android may refuse to start a foreground service from the background.
                Log.w(TAG, "could not start service", e)
            }
        }
    }
}

/** Restarts the service after the phone reboots or the app is updated. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED || intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            BatteryService.start(context)
        }
    }
}
