package app.podsbattery

import app.podsbattery.Aap.Message
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AapTest {

    @Test
    fun `parses the documented AirPods Pro 2 battery packet`() {
        val m = Aap.parse(Aap.hex("04 00 04 00 04 00 03 02 01 64 02 01 04 01 63 01 01 08 01 11 02 01"))
        val b = (m as Message.BatteryUpdate).battery
        assertEquals(Aap.Pod(100, charging = false), b.right)
        assertEquals(Aap.Pod(99, charging = true), b.left)
        assertEquals(Aap.Pod(17, charging = false), b.case)
    }

    @Test
    fun `a disconnected component has no level`() {
        val m = Aap.parse(Aap.hex("04 00 04 00 04 00 02 02 01 50 02 01 08 01 00 04 01")) as Message.BatteryUpdate
        assertEquals(Aap.Pod(80, false), m.battery.right)
        assertNull(m.battery.left)
        assertNull(m.battery.case)
    }

    @Test
    fun `truncated battery packet keeps the complete entries`() {
        val m = Aap.parse(Aap.hex("04 00 04 00 04 00 03 04 01 2D 02 01 02 01")) as Message.BatteryUpdate
        assertEquals(Aap.Pod(45, false), m.battery.left)
        assertNull(m.battery.right)
    }

    @Test
    fun `parses noise mode and ear detection`() {
        assertEquals(
            Message.NoiseModeUpdate(Aap.NoiseMode.TRANSPARENCY),
            Aap.parse(Aap.hex("04 00 04 00 09 00 0D 03 00 00 00")),
        )
        assertEquals(Message.EarUpdate(0, 2), Aap.parse(Aap.hex("04 00 04 00 06 00 00 02")))
    }

    @Test
    fun `ignores other packets`() {
        assertNull(Aap.parse(Aap.hex("01 00 04 00 00 00")))
        assertNull(Aap.parse(Aap.hex("04 00 04 00 4B 00 02 00 01 05")))
        assertNull(Aap.parse(Aap.hex("04 00 04 00 09 00 28 01 00 00 00")))
        assertNull(Aap.parse(byteArrayOf(0x04, 0x00)))
    }

    @Test
    fun `builds the noise mode command`() {
        assertArrayEquals(
            Aap.hex("04 00 04 00 09 00 0D 02 00 00 00"),
            Aap.setNoiseMode(Aap.NoiseMode.NOISE_CANCELLATION),
        )
    }
}
