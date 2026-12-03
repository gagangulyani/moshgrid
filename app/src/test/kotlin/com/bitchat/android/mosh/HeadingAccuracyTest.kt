package com.bitchat.android.mosh

import android.hardware.SensorManager
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadingAccuracyTest {
    // Many phones report LOW most of the time; its 10-30° error is inside the ±45° wedge.
    @Test fun `a low-accuracy compass still guides the direction`() {
        assertTrue(HeadingAccuracy.usableForDirection(SensorManager.SENSOR_STATUS_ACCURACY_LOW))
        assertTrue(HeadingAccuracy.usableForDirection(SensorManager.SENSOR_STATUS_ACCURACY_HIGH))
    }

    @Test fun `an unreliable compass does not`() {
        assertFalse(HeadingAccuracy.usableForDirection(SensorManager.SENSOR_STATUS_UNRELIABLE))
    }

    @Test fun `low accuracy still asks for a figure of 8`() {
        assertTrue(HeadingAccuracy.needsCalibration(SensorManager.SENSOR_STATUS_ACCURACY_LOW))
        assertFalse(HeadingAccuracy.needsCalibration(SensorManager.SENSOR_STATUS_ACCURACY_MEDIUM))
    }
}
