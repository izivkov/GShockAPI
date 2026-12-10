package org.avmedia.gshockapi.io

/**
 * DW-H5600 family timer frame (0x18): index 0 to 2 are hours, minutes and seconds of the countdown timer's start time,
 * index 4 the breathing exercise length in minutes. The watch sets the timer in 1 second steps up to 60 minutes; the
 * hours byte is written 0. Every other byte stays as read, so a timer change keeps the breathing length (a fresh 0x18
 * frame would set it to 0). Checked on a GBX-H5600: 10'00", 10'30", 3'00", 0'10" and 56'10" written and kept, and the
 * breathing length 3 and 4 written and kept.
 */
object CountdownTimerCodec {
    const val CODE = 0x18
    private const val BREATHING_INDEX = 4
    val SECONDS_RANGE: IntRange = 1..3599
    val BREATHING_RANGE: IntRange = 1..10

    /** The start time in seconds; null for a frame of another code, too short, or with a minute or second above 59. */
    fun seconds(frame: ByteArray): Int? {
        if (!Frame.hasIndex(frame, CODE, BREATHING_INDEX)) return null
        val h = Frame.u8(frame, 0) ?: return null
        val m = Frame.u8(frame, 1) ?: return null
        val s = Frame.u8(frame, 2) ?: return null
        if (h > 23 || m > 59 || s > 59) return null
        return h * 3600 + m * 60 + s
    }

    /** The breathing exercise length in minutes, as the watch has it. */
    fun breathingMinutes(frame: ByteArray): Int? = if (seconds(frame) == null) null else Frame.u8(frame, BREATHING_INDEX)

    /** [frame] with the start time [seconds] (hours 0); null when the frame is not readable or the value is outside [SECONDS_RANGE]. */
    fun withSeconds(
        frame: ByteArray,
        seconds: Int,
    ): ByteArray? {
        if (seconds(frame) == null || seconds !in SECONDS_RANGE) return null
        return Frame.withBytes(frame, mapOf(0 to 0, 1 to seconds / 60, 2 to seconds % 60))
    }

    /** [frame] with the breathing exercise length [minutes] ([BREATHING_RANGE]); the timer stays. */
    fun withBreathingMinutes(
        frame: ByteArray,
        minutes: Int,
    ): ByteArray? {
        if (seconds(frame) == null || minutes !in BREATHING_RANGE) return null
        return Frame.withBytes(frame, mapOf(BREATHING_INDEX to minutes))
    }

    val TIMER_BYTES: Set<Int> = setOf(1, 2, 3)
    val BREATHING_BYTES: Set<Int> = setOf(BREATHING_INDEX + 1)
}
