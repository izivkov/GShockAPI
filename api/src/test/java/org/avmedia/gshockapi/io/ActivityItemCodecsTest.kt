package org.avmedia.gshockapi.io

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The per-activity codecs of the 0x54 wrapper: run measurement (0x40), heart rate (0x41) and training alerts (0x55). */
class ActivityItemCodecsTest {
    private fun bytes(vararg values: Int) = ByteArray(values.size) { values[it].toByte() }

    private fun changed(
        a: ByteArray,
        b: ByteArray,
    ) = a.indices.filter { a[it] != b[it] }.toSet()

    @Test
    fun runMeasurementBitZeroIsAutoLapAndBitTwoTrainingAlerts() {
        // Auto pause + training alerts, auto lap off, lap 1.0 km, lap screen 0.
        val inner = bytes(0x40, 0x06, 0x0A, 0x00, 0x00, 0x00)
        val s = RunMeasurementCodec.parse(inner)!!
        assertFalse(s.autoLap)
        assertTrue(s.autoPause)
        assertTrue(s.trainingAlerts)

        val lap = RunMeasurementCodec.withAutoLap(inner, true)!!
        assertEquals(0x07, lap[1].toInt())
        assertEquals(RunMeasurementCodec.FLAG_BYTES, changed(inner, lap))

        val off = RunMeasurementCodec.withTrainingAlerts(inner, false)!!
        assertFalse(RunMeasurementCodec.parse(off)!!.trainingAlerts)
        assertTrue(RunMeasurementCodec.parse(off)!!.autoPause)
    }

    @Test
    fun autoLapDistanceIsInTenthsOfAKilometre() {
        val inner = bytes(0x40, 0x06, 0x0A, 0x00, 0x00, 0x00)
        assertEquals(10, RunMeasurementCodec.parse(inner)!!.lapDistanceRaw)
        val lap = RunMeasurementCodec.withLapDistance(inner, 100)!!
        assertEquals(100, RunMeasurementCodec.parse(lap)!!.lapDistanceRaw)
        assertTrue(changed(inner, lap).all { it in RunMeasurementCodec.LAP_BYTES })
        assertNull(RunMeasurementCodec.withLapDistance(inner, 0))
        assertNull(RunMeasurementCodec.withLapDistance(inner, 101))
    }

    @Test
    fun heartRateTargetZoneIsWritable() {
        val inner = bytes(0x41, 0x01, 0x03, 0x00, 0x00)
        val zone = HeartRateFlagsCodec.withZone(inner, 5)!!
        assertEquals(5, zone[2].toInt())
        assertEquals(HeartRateFlagsCodec.ZONE_BYTES, changed(inner, zone))
        assertNull(HeartRateFlagsCodec.withZone(inner, 0))
        assertNull(HeartRateFlagsCodec.withZone(inner, 6))
    }

    @Test
    fun trainingAlertRepeatIsACount() {
        val inner = bytes(0x55, 3, 0x1E, 0, 0x3C, 0, 255, 0xE8, 0x03, 0xD0, 0x07, 0, 50, 1, 100)
        val s = TrainingAlertCodec.parse(inner)!!
        assertEquals(TrainingAlertCodec.NO_LIMIT, s.distanceRepeat)
        assertEquals(0, s.caloriesRepeat)
        assertEquals(1, s.altitudeRepeat)

        val calories = TrainingAlertCodec.withCaloriesRepeat(inner, TrainingAlertCodec.MAX_TIMES)!!
        assertEquals(10, TrainingAlertCodec.parse(calories)!!.caloriesRepeat)
        assertEquals(TrainingAlertCodec.CALORIES_BYTES, changed(inner, calories))
        assertEquals(3, TrainingAlertCodec.parse(TrainingAlertCodec.withDistanceRepeat(inner, 3)!!)!!.distanceRepeat)
        assertNull(TrainingAlertCodec.withDistanceRepeat(inner, 11))
        assertNull(TrainingAlertCodec.withDistanceRepeat(inner, 254))
        assertNull(TrainingAlertCodec.parse(bytes(0x55, 0, 0, 0, 0, 0, 77, 0, 0, 0, 0, 0, 0, 0, 0)))
    }
}
