package app.podsbattery

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.bluetooth.BluetoothSocketSettings
import android.util.Log
import app.podsbattery.Aap.toHex
import java.io.IOException
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * One AAP session with a connected pair of AirPods, on its own thread: connect, handshake,
 * subscribe, then hand every packet to [onMessage] until the socket closes. Retries a few
 * times, because the AirPods sometimes refuse the channel while they're still connecting.
 */
@SuppressLint("MissingPermission") // only started once BLUETOOTH_CONNECT is granted
class AapClient(
    private val device: BluetoothDevice,
    private val onOpen: () -> Unit,
    private val onMessage: (Aap.Message, ByteArray) -> Unit,
    private val onClosed: (error: String?) -> Unit,
) {
    @Volatile private var socket: BluetoothSocket? = null
    @Volatile private var stopped = false
    private val thread = Thread(::run, "aap-${device.address}")

    val address: String get() = device.address

    fun start() = thread.start()

    fun stop() {
        stopped = true
        try { socket?.close() } catch (_: IOException) {}
        thread.interrupt()
    }

    fun send(packet: ByteArray) {
        val s = socket ?: return
        Thread {
            try {
                synchronized(this) { s.outputStream.write(packet) }
            } catch (e: IOException) {
                Log.w(TAG, "send failed", e)
            }
        }.start()
    }

    private fun run() {
        var lastError: String? = null
        for (attempt in 1..ATTEMPTS) {
            if (stopped) break
            try {
                session()
                lastError = null
                if (stopped) break
            } catch (e: Exception) {
                lastError = e.message ?: e.javaClass.simpleName
                Log.w(TAG, "AAP attempt $attempt failed: $lastError")
            } finally {
                try { socket?.close() } catch (_: IOException) {}
                socket = null
            }
            if (!stopped) try { Thread.sleep(RETRY_DELAY_MS) } catch (_: InterruptedException) { break }
        }
        onClosed(if (stopped) null else lastError)
    }

    private fun session() {
        val s = openSocket()
        socket = s
        s.connect()
        val out = s.outputStream
        synchronized(this) {
            out.write(Aap.HANDSHAKE)
            Thread.sleep(PACKET_GAP_MS)
            out.write(Aap.ENABLE_FEATURES)
            Thread.sleep(PACKET_GAP_MS)
            out.write(Aap.REQUEST_NOTIFICATIONS)
        }
        Log.d(TAG, "AAP channel open to ${device.address}")
        onOpen()

        val input = s.inputStream
        val buf = ByteArray(1024)
        while (!stopped) {
            val n = input.read(buf)
            if (n < 0) throw IOException("AirPods closed the connection")
            val packet = buf.copyOf(n)
            if (BuildConfig.DEBUG) Log.d(TAG, "AAP <- ${packet.toHex()}")
            Aap.parse(packet)?.let { onMessage(it, packet) }
        }
    }

    /**
     * Android 17 has no app-facing way to open a *classic* L2CAP channel:
     * createUsingSocketSettings rejects TYPE_L2CAP ("invalid socketType - 3") on the S23. The
     * framework's own createInsecureL2capSocket / createL2capSocket do it, but they are on the
     * blocked hidden-API list, so call them through HiddenApiBypass.
     */
    @SuppressLint("Range", "DiscouragedPrivateApi", "SoonBlockedPrivateApi", "BlockedPrivateApi")
    private fun openSocket(): BluetoothSocket {
        try {
            val settings = BluetoothSocketSettings.Builder()
                .setSocketType(BluetoothSocket.TYPE_L2CAP)
                .setL2capPsm(Aap.PSM)
                .setAuthenticationRequired(false)
                .setEncryptionRequired(false)
                .build()
            return device.createUsingSocketSettings(settings).also { Log.d(TAG, "socket via createUsingSocketSettings") }
        } catch (e: Exception) {
            Log.d(TAG, "createUsingSocketSettings refused: ${e.message}")
        }
        var last: Exception? = null
        for (name in listOf("createInsecureL2capSocket", "createL2capSocket")) {
            try {
                return (HiddenApiBypass.invoke(BluetoothDevice::class.java, device, name, Aap.PSM) as BluetoothSocket).also { Log.d(TAG, "socket via $name") }
            } catch (e: Exception) {
                last = e
                Log.d(TAG, "$name unavailable: $e")
            }
        }
        throw IOException("This phone doesn't let apps open the AirPods control channel", last)
    }

    companion object {
        private const val TAG = "PodsBattery"
        private const val ATTEMPTS = 4
        private const val RETRY_DELAY_MS = 3_000L
        private const val PACKET_GAP_MS = 100L
    }
}
