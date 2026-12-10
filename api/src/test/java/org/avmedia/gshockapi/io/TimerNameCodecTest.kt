package org.avmedia.gshockapi.io

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** The interval timer's names (0x44): `44 <n>` and the name in ASCII, filled with 00. */
class TimerNameCodecTest {
    private fun frame(vararg bytes: Int) = ByteArray(bytes.size) { bytes[it].toByte() }

    private fun answer(
        n: Int,
        name: String,
    ) = frame(0x44, n) + name.toByteArray(Charsets.US_ASCII) + ByteArray(18 - name.length)

    @Test
    fun theWatchsOwnNameIsRead() {
        val read = answer(3, "WORKOUT_3")
        assertEquals(20, read.size)
        assertEquals(TimerNameCodec.Name(3, "WORKOUT_3"), TimerNameCodec.parse(read))
    }

    @Test
    fun aNameThatFillsTheFrameIsReadWhole() {
        assertEquals("ABCDEFGHIJKLMNOPQR", TimerNameCodec.parse(answer(1, "ABCDEFGHIJKLMNOPQR"))!!.name)
    }

    @Test
    fun theRequestNamesTheTimer() = assertArrayEquals(frame(0x44, 0x05), TimerNameCodec.request(5))

    @Test
    fun otherFramesAreNotRead() {
        assertNull(TimerNameCodec.parse(answer(0, "WORKOUT_1")))
        assertNull(TimerNameCodec.parse(answer(6, "WORKOUT_1")))
        assertNull(TimerNameCodec.parse(frame(0x44, 0x01)))
        assertNull(TimerNameCodec.parse(frame(0x2A, 0x01, 0x41)))
    }
}
