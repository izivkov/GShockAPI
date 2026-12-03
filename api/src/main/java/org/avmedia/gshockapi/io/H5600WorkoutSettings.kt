package org.avmedia.gshockapi.io

/**
 * DW-H5600 / GBX-H5600 workout (activity) settings, read and written one item per workout through the 0x54 wrapper.
 * Every fact here was checked on a GBX-H5600 by writing each value and reading it back.
 *
 * - Read request: `54 00 <activity> <item> 00`. Answer and write: `54 <activity> <item> <value...>`.
 * - One item per write. The watch confirms every write, also one it drops: only a read-back shows what it kept
 *   ([update] reads back).
 * - Activities: [RUNNING], [WALKING], [BIKING], [GYM_WORKOUT], [INTERVAL_TIMER] (others in [ActivityNames]).
 * - Items: [RunSettings] (0x40), [HeartRateSettings] (0x41), [TrainingAlerts] (0x55).
 * - Which workouts are on the watch is the activity list (0x53, [ActivityListCodec]); the watch shows them with the
 *   last used first.
 *
 * A value frame is the item as if it were read on its own: the item byte first, then the value (value index 0 is
 * frame byte 1), so the codecs below work with the [Frame] helpers of the other setting codecs.
 */
object H5600WorkoutSettings {
    const val CODE = 0x54

    const val RUNNING = 0x01
    const val WALKING = 0x02
    const val BIKING = 0x03
    const val GYM_WORKOUT = 0x06
    const val INTERVAL_TIMER = 0x0E

    /** Full frame byte = value frame byte + this (the 54 and activity bytes stand in front). */
    private const val SHIFT = 2

    /** The read request of [item] of [activity]: `54 00 <activity> <item> 00`. */
    fun request(
        activity: Int,
        item: Int,
    ): ByteArray = byteArrayOf(CODE.toByte(), 0, activity.toByte(), item.toByte(), 0)

    /** The value frame (item byte first) of an answer `54 <activity> <item> <value...>`; null for another activity or item. */
    fun value(
        frame: ByteArray,
        activity: Int,
        item: Int,
    ): ByteArray? {
        if (frame.size < 4 || frame[0] != CODE.toByte()) return null
        if (frame[1] != activity.toByte() || frame[2] != item.toByte()) return null
        return frame.copyOfRange(SHIFT, frame.size)
    }

    /** The write frame `54 <activity> <value frame>`. */
    fun frame(
        activity: Int,
        value: ByteArray,
    ): ByteArray = byteArrayOf(CODE.toByte(), activity.toByte()) + value

    /** Reads [item] of [activity]; the value frame, or null when the watch did not answer or refused. */
    suspend fun read(
        activity: Int,
        item: Int,
    ): ByteArray? = readFrame(activity, item)?.let { value(it, activity, item) }

    /**
     * Read, change, write, read back one item. [change] gets the value frame and returns the new one (or null to refuse);
     * [touched] are the value frame bytes it may change (for example [RunSettings.FLAG_BYTES]).
     */
    suspend fun update(
        activity: Int,
        item: Int,
        touched: Set<Int>,
        change: (ByteArray) -> ByteArray?,
    ): SettingWriteResult =
        RawSettingIO.withLock(CODE) {
            update(RawSettingIO.safeWriter(), { readFrame(activity, item) }, activity, item, touched, change)
        }

    internal suspend fun update(
        writer: SafeSettingWrite,
        readFrame: suspend () -> ByteArray?,
        activity: Int,
        item: Int,
        touched: Set<Int>,
        change: (ByteArray) -> ByteArray?,
    ): SettingWriteResult =
        writer.updateWith(CODE, readFrame, touched.map { it + SHIFT }.toSet()) { full ->
            value(full, activity, item)?.let(change)?.let { frame(activity, it) }
        }

    private suspend fun readFrame(
        activity: Int,
        item: Int,
    ): ByteArray? = RawSettingIO.read(request(activity, item)) { value(it, activity, item) != null }.frame

    /**
     * Item 0x40. Value index 0: bit 0x01 auto lap, 0x02 auto pause, 0x04 training alerts on/off (the watch's TRAINING ALERT
     * item), 0x08 use the phone's location; 1-2 auto lap distance in 0.1 km (u16, [LAP_RANGE]); 4 lap screen (0 or 1).
     *
     * Running and Walking keep auto lap and auto pause; Gym workout and Interval timer refuse them. The phone location bit
     * is watch-wide: it is kept only on the bare 0x40 frame (read with [RawSettingIO.readFrame]), which this codec also reads.
     */
    object RunSettings {
        const val ITEM = 0x40
        private const val MIN_INDEX = 4
        private const val AUTO_LAP = 0x01
        private const val AUTO_PAUSE = 0x02
        private const val TRAINING_ALERTS = 0x04
        private const val PHONE_LOCATION = 0x08

        /** Auto lap distance in 0.1 km: 0.1 to 10.0 km. */
        val LAP_RANGE: IntRange = 1..100

        val FLAG_BYTES: Set<Int> = setOf(1)
        val LAP_DISTANCE_BYTES: Set<Int> = setOf(2, 3)
        val LAP_SCREEN_BYTES: Set<Int> = setOf(5)

        data class Setting(
            val autoLap: Boolean,
            val autoPause: Boolean,
            val trainingAlerts: Boolean,
            val phoneLocation: Boolean,
            val lapDistanceTenthsKm: Int,
            val lapScreen: Int,
        )

        fun parse(frame: ByteArray): Setting? {
            if (!Frame.hasIndex(frame, ITEM, MIN_INDEX)) return null
            val flags = Frame.u8(frame, 0) ?: return null
            val distance = (Frame.u8(frame, 1) ?: return null) or ((Frame.u8(frame, 2) ?: return null) shl 8)
            return Setting(
                flags and AUTO_LAP != 0,
                flags and AUTO_PAUSE != 0,
                flags and TRAINING_ALERTS != 0,
                flags and PHONE_LOCATION != 0,
                distance,
                Frame.u8(frame, 4) ?: return null,
            )
        }

        fun withAutoLap(
            frame: ByteArray,
            on: Boolean,
        ): ByteArray? = withFlag(frame, AUTO_LAP, on)

        fun withAutoPause(
            frame: ByteArray,
            on: Boolean,
        ): ByteArray? = withFlag(frame, AUTO_PAUSE, on)

        fun withTrainingAlerts(
            frame: ByteArray,
            on: Boolean,
        ): ByteArray? = withFlag(frame, TRAINING_ALERTS, on)

        fun withPhoneLocation(
            frame: ByteArray,
            on: Boolean,
        ): ByteArray? = withFlag(frame, PHONE_LOCATION, on)

        fun withLapDistance(
            frame: ByteArray,
            tenthsKm: Int,
        ): ByteArray? {
            if (parse(frame) == null || tenthsKm !in LAP_RANGE) return null
            return Frame.withBytes(frame, mapOf(1 to (tenthsKm and 0xFF), 2 to (tenthsKm shr 8)))
        }

        fun withLapScreen(
            frame: ByteArray,
            screen: Int,
        ): ByteArray? {
            if (parse(frame) == null || screen !in 0..1) return null
            return Frame.withBytes(frame, mapOf(4 to screen))
        }

        private fun withFlag(
            frame: ByteArray,
            mask: Int,
            on: Boolean,
        ): ByteArray? {
            val flags = parse(frame)?.let { Frame.u8(frame, 0) } ?: return null
            return Frame.withBytes(frame, mapOf(0 to Frame.bits(flags, mask, on)))
        }
    }

    /**
     * Item 0x41 per workout. Value index 0 bit 0x10 zone alert (kept on all workouts); 1 target zone, 1 to 5 (0 and 6
     * refused). The watch refuses bits 0x04 and 0x08 and the mode bits per workout. The measurement mode is watch-wide,
     * on the bare 0x41 frame ([HeartRateSettingCodec]: index 0 bits 0-1, 0 off, 1 workouts and night, 2 always).
     */
    object HeartRateSettings {
        const val ITEM = 0x41
        private const val ZONE_ALERT = 0x10

        /** Target zones the watch keeps. */
        val ZONES: IntRange = 1..5

        val FLAG_BYTES: Set<Int> = setOf(1)
        val ZONE_BYTES: Set<Int> = setOf(2)

        data class Setting(val zoneAlert: Boolean, val zone: Int)

        fun parse(frame: ByteArray): Setting? {
            if (!Frame.hasIndex(frame, ITEM, 1)) return null
            val flags = Frame.u8(frame, 0) ?: return null
            return Setting(flags and ZONE_ALERT != 0, Frame.u8(frame, 1) ?: return null)
        }

        fun withZoneAlert(
            frame: ByteArray,
            on: Boolean,
        ): ByteArray? {
            val flags = parse(frame)?.let { Frame.u8(frame, 0) } ?: return null
            return Frame.withBytes(frame, mapOf(0 to Frame.bits(flags, ZONE_ALERT, on)))
        }

        fun withZone(
            frame: ByteArray,
            zone: Int,
        ): ByteArray? {
            if (parse(frame) == null || zone !in ZONES) return null
            return Frame.withBytes(frame, mapOf(1 to zone))
        }
    }

    /**
     * Item 0x55. Value index 0 time alert repeat, 1-2 and 3-4 time intervals 1 and 2 (u16, unit not confirmed), 5 distance
     * repeat, 6-7 and 8-9 distances 1 and 2 (u16), 10 calories repeat, 11 calories interval, 12 altitude repeat,
     * 13 altitude interval. A repeat is a count: 0 off, 1 to [MAX_TIMES], [NO_LIMIT].
     *
     * The distance alert is kept on Running and Walking only. The altitude alert is stored on Running and Walking, but
     * the watch has no altimeter and its menu lists only calories, time and distance. The on/off switch of all
     * alerts of a workout is [RunSettings.withTrainingAlerts].
     */
    object TrainingAlerts {
        const val ITEM = 0x55
        private const val MIN_INDEX = 13
        const val MAX_TIMES = 10
        const val NO_LIMIT = 255

        private const val TIME_REPEAT = 0
        private const val DISTANCE_REPEAT = 5
        private const val CALORIES_REPEAT = 10
        private const val ALTITUDE_REPEAT = 12

        val TIME_REPEAT_BYTES: Set<Int> = setOf(TIME_REPEAT + 1)
        val DISTANCE_REPEAT_BYTES: Set<Int> = setOf(DISTANCE_REPEAT + 1)
        val CALORIES_REPEAT_BYTES: Set<Int> = setOf(CALORIES_REPEAT + 1)
        val ALTITUDE_REPEAT_BYTES: Set<Int> = setOf(ALTITUDE_REPEAT + 1)

        /** A repeat count the watch takes: 0 off, 1 to [MAX_TIMES], [NO_LIMIT]. */
        fun validRepeat(value: Int): Boolean = value in 0..MAX_TIMES || value == NO_LIMIT

        data class Setting(
            val timeRepeat: Int,
            val time1: Int,
            val time2: Int,
            val distanceRepeat: Int,
            val distance1: Int,
            val distance2: Int,
            val caloriesRepeat: Int,
            val caloriesInterval: Int,
            val altitudeRepeat: Int,
            val altitudeInterval: Int,
        )

        fun parse(frame: ByteArray): Setting? {
            if (!Frame.hasIndex(frame, ITEM, MIN_INDEX)) return null
            val u = (0..MIN_INDEX).map { Frame.u8(frame, it) ?: return null }
            return Setting(
                u[0],
                u[1] or (u[2] shl 8),
                u[3] or (u[4] shl 8),
                u[5],
                u[6] or (u[7] shl 8),
                u[8] or (u[9] shl 8),
                u[10],
                u[11],
                u[12],
                u[13],
            )
        }

        fun withTimeRepeat(
            frame: ByteArray,
            count: Int,
        ): ByteArray? = withRepeat(frame, TIME_REPEAT, count)

        fun withDistanceRepeat(
            frame: ByteArray,
            count: Int,
        ): ByteArray? = withRepeat(frame, DISTANCE_REPEAT, count)

        fun withCaloriesRepeat(
            frame: ByteArray,
            count: Int,
        ): ByteArray? = withRepeat(frame, CALORIES_REPEAT, count)

        fun withAltitudeRepeat(
            frame: ByteArray,
            count: Int,
        ): ByteArray? = withRepeat(frame, ALTITUDE_REPEAT, count)

        private fun withRepeat(
            frame: ByteArray,
            index: Int,
            count: Int,
        ): ByteArray? {
            if (parse(frame) == null || !validRepeat(count)) return null
            return Frame.withBytes(frame, mapOf(index to count))
        }
    }
}
