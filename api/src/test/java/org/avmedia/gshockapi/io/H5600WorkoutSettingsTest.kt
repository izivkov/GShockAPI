package org.avmedia.gshockapi.io

import kotlinx.coroutines.runBlocking
import org.avmedia.gshockapi.io.H5600WorkoutSettings.HeartRateSettings
import org.avmedia.gshockapi.io.H5600WorkoutSettings.RunSettings
import org.avmedia.gshockapi.io.H5600WorkoutSettings.TrainingAlerts
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The 0x54 wrapper and the per-workout items of the DW-H5600, on frames in the layouts read from a GBX-H5600. */
class H5600WorkoutSettingsTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun changed(
        a: ByteArray,
        b: ByteArray,
    ) = a.indices.filter { a[it] != b[it] }.toSet()

    // Running, item 0x40: auto pause + training alerts, lap 1.0 km, 0xEE unknown, lap screen 1.
    private val running40 = bytes(0x54, 0x01, 0x40, 0x06, 0x0A, 0x00, 0xEE, 0x01)

    @Test
    fun requestIs54ZeroActivityItemZero() {
        assertArrayEquals(bytes(0x54, 0, 0x01, 0x40, 0), H5600WorkoutSettings.request(H5600WorkoutSettings.RUNNING, RunSettings.ITEM))
        assertArrayEquals(
            bytes(0x54, 0, 0x0E, 0x55, 0),
            H5600WorkoutSettings.request(H5600WorkoutSettings.INTERVAL_TIMER, TrainingAlerts.ITEM),
        )
    }

    @Test
    fun valueFrameRoundTripsThroughTheWrapper() {
        val value = H5600WorkoutSettings.value(running40, 0x01, 0x40)!!
        assertArrayEquals(bytes(0x40, 0x06, 0x0A, 0x00, 0xEE, 0x01), value)
        assertArrayEquals(running40, H5600WorkoutSettings.frame(0x01, value))
    }

    @Test
    fun answerForAnotherActivityOrItemIsNotTaken() {
        assertNull(H5600WorkoutSettings.value(running40, 0x02, 0x40))
        assertNull(H5600WorkoutSettings.value(running40, 0x01, 0x41))
        assertNull(H5600WorkoutSettings.value(bytes(0x53, 0x01, 0x40, 0x06), 0x01, 0x40))
        assertNull(H5600WorkoutSettings.value(bytes(0x54, 0x01, 0x40), 0x01, 0x40))
    }

    @Test
    fun runSettingsBitsAndLapDistance() {
        val value = H5600WorkoutSettings.value(running40, 0x01, 0x40)!!
        assertEquals(RunSettings.Setting(false, true, true, false, 10, 1), RunSettings.parse(value))

        val lap = RunSettings.withAutoLap(value, true)!!
        assertEquals(setOf(1), changed(value, lap))
        assertTrue(RunSettings.parse(lap)!!.autoLap)

        val off = RunSettings.withTrainingAlerts(value, false)!!
        assertFalse(RunSettings.parse(off)!!.trainingAlerts)
        assertTrue(RunSettings.parse(off)!!.autoPause)

        val distance = RunSettings.withLapDistance(value, 100)!!
        assertEquals(100, RunSettings.parse(distance)!!.lapDistanceTenthsKm)
        assertTrue(changed(value, distance).all { it in RunSettings.LAP_DISTANCE_BYTES })
        assertNull(RunSettings.withLapDistance(value, 0))
        assertNull(RunSettings.withLapDistance(value, 101))

        assertEquals(0, RunSettings.parse(RunSettings.withLapScreen(value, 0)!!)!!.lapScreen)
        assertNull(RunSettings.withLapScreen(value, 2))
        assertTrue(RunSettings.parse(RunSettings.withPhoneLocation(value, true)!!)!!.phoneLocation)
    }

    @Test
    fun heartRateZoneAlertAndZone() {
        val value = bytes(0x41, 0x01, 0x03, 0x00, 0x00)
        assertEquals(HeartRateSettings.Setting(false, 3), HeartRateSettings.parse(value))
        val alert = HeartRateSettings.withZoneAlert(value, true)!!
        assertEquals(0x11, alert[1].toInt())
        assertEquals(setOf(1), changed(value, alert))
        assertEquals(5, HeartRateSettings.parse(HeartRateSettings.withZone(value, 5)!!)!!.zone)
        assertNull(HeartRateSettings.withZone(value, 0))
        assertNull(HeartRateSettings.withZone(value, 6))
    }

    @Test
    fun trainingAlertLayoutAndRepeatCounts() {
        val value = bytes(0x55, 3, 0x1E, 0, 0x3C, 0, 255, 0xE8, 0x03, 0xD0, 0x07, 0, 50, 1, 100)
        val s = TrainingAlerts.parse(value)!!
        assertEquals(TrainingAlerts.Setting(3, 30, 60, 255, 1000, 2000, 0, 50, 1, 100), s)

        val time = TrainingAlerts.withTimeRepeat(value, 10)!!
        assertEquals(TrainingAlerts.TIME_REPEAT_BYTES, changed(value, time))
        val distance = TrainingAlerts.withDistanceRepeat(value, 0)!!
        assertEquals(TrainingAlerts.DISTANCE_REPEAT_BYTES, changed(value, distance))
        val calories = TrainingAlerts.withCaloriesRepeat(value, TrainingAlerts.NO_LIMIT)!!
        assertEquals(TrainingAlerts.CALORIES_REPEAT_BYTES, changed(value, calories))
        assertEquals(TrainingAlerts.ALTITUDE_REPEAT_BYTES, changed(value, TrainingAlerts.withAltitudeRepeat(value, 2)!!))

        assertNull(TrainingAlerts.withTimeRepeat(value, 11))
        assertNull(TrainingAlerts.withTimeRepeat(value, 254))
        assertNull(TrainingAlerts.parse(value.copyOf(14)))
    }

    /** A watch that confirms every write but keeps only what [keeps] allows, like the real one. */
    private class FakeWatch(var frame: ByteArray, val keeps: (ByteArray) -> Boolean) {
        val written = mutableListOf<ByteArray>()

        suspend fun read(): ByteArray = frame.copyOf()

        suspend fun write(out: ByteArray) {
            written += out
            if (keeps(out)) frame = out.copyOf()
        }
    }

    @Test
    fun updateWritesTheWrappedFrameAndReadsBack() =
        runBlocking {
            val watch = FakeWatch(running40) { true }
            val result =
                H5600WorkoutSettings.update(SafeSettingWrite({ null }, watch::write), watch::read, 0x01, 0x40, RunSettings.FLAG_BYTES) {
                    RunSettings.withAutoLap(it, true)
                }
            assertEquals(SettingWriteResult.Done, result)
            assertArrayEquals(bytes(0x54, 0x01, 0x40, 0x07, 0x0A, 0x00, 0xEE, 0x01), watch.written.single())
        }

    @Test
    fun aDroppedWriteIsReportedByTheReadBack() =
        runBlocking {
            // Gym workout refuses auto pause: the write is confirmed, the value is not kept.
            val gym = bytes(0x54, 0x06, 0x40, 0x04, 0x0A, 0x00, 0x00, 0x00)
            val watch = FakeWatch(gym) { false }
            val result =
                H5600WorkoutSettings.update(SafeSettingWrite({ null }, watch::write), watch::read, 0x06, 0x40, RunSettings.FLAG_BYTES) {
                    RunSettings.withAutoPause(it, true)
                }
            assertTrue(result is SettingWriteResult.Failed)
        }

    @Test
    fun aChangeOutsideTheTouchedBytesIsRefused() =
        runBlocking {
            val watch = FakeWatch(running40) { true }
            val result =
                H5600WorkoutSettings.update(SafeSettingWrite({ null }, watch::write), watch::read, 0x01, 0x40, RunSettings.FLAG_BYTES) {
                    RunSettings.withLapDistance(it, 25)
                }
            assertTrue(result is SettingWriteResult.Failed)
            assertTrue(watch.written.isEmpty())
        }
}
