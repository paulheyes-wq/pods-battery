package app.podsbattery

/**
 * Apple's AirPods control protocol ("AAP"), spoken over a classic Bluetooth L2CAP channel on
 * PSM 0x1001. Packet formats follow the LibrePods project's "AAP Definitions" (captured from
 * AirPods Pro 2 firmware 7A305); older AirPods use the same battery and noise-control packets.
 */
object Aap {
    const val PSM = 0x1001

    /** Must be sent first; the AirPods ignore everything until they get it. */
    val HANDSHAKE = hex("00 00 04 00 01 00 02 00 00 00 00 00 00 00 00 00")

    /** Enables Adaptive Transparency and conversational awareness during playback (newer models). */
    val ENABLE_FEATURES = hex("04 00 04 00 4D 00 FF 00 00 00 00 00 00 00")

    /** Subscribes to battery, ear detection and noise control notifications. */
    val REQUEST_NOTIFICATIONS = hex("04 00 04 00 0F 00 FF FF FF FF")

    private val HEADER = hex("04 00 04 00")
    private const val OP_BATTERY = 0x04
    private const val OP_EAR = 0x06
    private const val OP_CONTROL = 0x09
    private const val CONTROL_NOISE_MODE = 0x0D

    private const val COMPONENT_RIGHT = 0x02
    private const val COMPONENT_LEFT = 0x04
    private const val COMPONENT_CASE = 0x08

    private const val STATUS_CHARGING = 0x01
    private const val STATUS_DISCONNECTED = 0x04

    enum class NoiseMode(val code: Int, val label: String) {
        OFF(1, "Off"), NOISE_CANCELLATION(2, "Noise cancellation"),
        TRANSPARENCY(3, "Transparency"), ADAPTIVE(4, "Adaptive");

        companion object {
            fun of(code: Int) = entries.firstOrNull { it.code == code }
        }
    }

    data class Pod(val level: Int, val charging: Boolean)

    data class Battery(val left: Pod?, val right: Pod?, val case: Pod?)

    sealed interface Message {
        data class BatteryUpdate(val battery: Battery) : Message
        data class NoiseModeUpdate(val mode: NoiseMode) : Message
        /** Each pod: 0 in ear, 1 out of ear, 2 in case (primary pod first). */
        data class EarUpdate(val primary: Int, val secondary: Int) : Message
    }

    fun setNoiseMode(mode: NoiseMode): ByteArray =
        HEADER + byteArrayOf(OP_CONTROL.toByte(), 0x00, CONTROL_NOISE_MODE.toByte(), mode.code.toByte(), 0, 0, 0)

    /** Returns null for packets we don't use. */
    fun parse(p: ByteArray): Message? {
        if (p.size < 6 || !p.copyOfRange(0, 4).contentEquals(HEADER) || p[5].u() != 0) return null
        return when (p[4].u()) {
            OP_BATTERY -> parseBattery(p)?.let { Message.BatteryUpdate(it) }
            OP_EAR -> if (p.size >= 8) Message.EarUpdate(p[6].u(), p[7].u()) else null
            OP_CONTROL -> if (p.size >= 8 && p[6].u() == CONTROL_NOISE_MODE) {
                NoiseMode.of(p[7].u())?.let { Message.NoiseModeUpdate(it) }
            } else null
            else -> null
        }
    }

    // 04 00 04 00 04 00 [count] ([component] 01 [level] [status] 01) x count
    private fun parseBattery(p: ByteArray): Battery? {
        if (p.size < 7) return null
        val count = p[6].u()
        var left: Pod? = null
        var right: Pod? = null
        var case: Pod? = null
        for (i in 0 until count) {
            val at = 7 + i * 5
            if (at + 5 > p.size) break
            val status = p[at + 3].u()
            val level = p[at + 2].u()
            val pod = if (status == STATUS_DISCONNECTED || level > 100) null else Pod(level, status == STATUS_CHARGING)
            when (p[at].u()) {
                COMPONENT_LEFT -> left = pod
                COMPONENT_RIGHT -> right = pod
                COMPONENT_CASE -> case = pod
            }
        }
        return Battery(left, right, case)
    }

    fun hex(s: String): ByteArray = s.split(" ").map { it.toInt(16).toByte() }.toByteArray()

    fun ByteArray.toHex(): String = joinToString(" ") { "%02X".format(it) }

    private fun Byte.u(): Int = toInt() and 0xFF
}
