package dev.jahir.blueprint.extensions

import android.view.Surface
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaperTiltAndStageMathTest {

    private fun quatFromAxisAngle(ax: Float, ay: Float, az: Float, angleRad: Float): FloatArray {
        val half = angleRad * 0.5f
        val s = sin(half)
        return floatArrayOf(cos(half), ax * s, ay * s, az * s)
    }

    private fun multiplyQuat(a: FloatArray, b: FloatArray): FloatArray = floatArrayOf(
        a[0] * b[0] - a[1] * b[1] - a[2] * b[2] - a[3] * b[3],
        a[0] * b[1] + a[1] * b[0] + a[2] * b[3] - a[3] * b[2],
        a[0] * b[2] - a[1] * b[3] + a[2] * b[0] + a[3] * b[1],
        a[0] * b[3] + a[1] * b[2] - a[2] * b[1] + a[3] * b[0],
    )

    @Test
    fun arbitraryPostureZeroesOnFirstSample() {
        val filter = PaperTiltFilter()
        // User holding phone tilted 55° upright in bed/chair
        val upright = quatFromAxisAngle(1f, 0f, 0f, Math.toRadians(55.0).toFloat())
        val changed = filter.updateQuaternion(upright[0], upright[1], upright[2], upright[3], 1_000_000_000L)
        assertFalse(changed)
        assertEquals(0f, filter.tiltX, 1e-5f)
        assertEquals(0f, filter.tiltY, 1e-5f)
    }

    @Test
    fun antipodalQuaternionCausesNoJump() {
        val filter = PaperTiltFilter()
        val base = quatFromAxisAngle(1f, 0f, 0f, 0.8f)
        filter.updateQuaternion(base[0], base[1], base[2], base[3], 1_000_000_000L)
        // Negated quaternion represents the exact same 3D orientation
        filter.updateQuaternion(-base[0], -base[1], -base[2], -base[3], 1_020_000_000L)
        assertEquals(0f, filter.tiltX, 1e-4f)
        assertEquals(0f, filter.tiltY, 1e-4f)
    }

    @Test
    fun localRollAndPitchProduceExpectedSignsAndSoftClamp() {
        val filter = PaperTiltFilter(recenterRatePerSec = 0f, smoothingRatePerSec = 1000f)
        val base = quatFromAxisAngle(1f, 0f, 0f, Math.toRadians(60.0).toFloat())
        filter.updateQuaternion(base[0], base[1], base[2], base[3], 1_000_000_000L, Surface.ROTATION_0)

        // Roll right-edge away (+Y) by 20° from arbitrary 60° base posture
        val rollDelta = quatFromAxisAngle(0f, 1f, 0f, Math.toRadians(20.0).toFloat())
        val tilted = multiplyQuat(base, rollDelta)
        filter.updateQuaternion(tilted[0], tilted[1], tilted[2], tilted[3], 1_020_000_000L, Surface.ROTATION_0)
        assertTrue("Expected positive tiltX, got ${filter.tiltX}", filter.tiltX > 0.4f)
        assertTrue("Expected soft-clamped tiltX <= 1f", filter.tiltX <= 1f)
        assertEquals(0f, filter.tiltY, 0.05f)

        // Pitch bottom away (+X) by 20°
        val pitchDelta = quatFromAxisAngle(1f, 0f, 0f, Math.toRadians(20.0).toFloat())
        val pitched = multiplyQuat(base, pitchDelta)
        filter.updateQuaternion(pitched[0], pitched[1], pitched[2], pitched[3], 1_040_000_000L, Surface.ROTATION_0)
        assertTrue("Expected positive tiltY, got ${filter.tiltY}", filter.tiltY > 0.4f)
        assertTrue("Expected soft-clamped tiltY <= 1f", filter.tiltY <= 1f)
    }

    @Test
    fun landscapeDisplayRotationsMapScreenAxesCorrectly() {
        val base = floatArrayOf(1f, 0f, 0f, 0f)
        // Device +pitch (device bottom pushed away) under ROTATION_90 (CCW) pushes viewer's RIGHT edge away -> +tiltX
        val pitchDelta = quatFromAxisAngle(1f, 0f, 0f, Math.toRadians(20.0).toFloat())
        val f90 = PaperTiltFilter(recenterRatePerSec = 0f, smoothingRatePerSec = 1000f)
        f90.updateQuaternion(base[0], base[1], base[2], base[3], 1_000_000_000L, Surface.ROTATION_90)
        f90.updateQuaternion(pitchDelta[0], pitchDelta[1], pitchDelta[2], pitchDelta[3], 1_020_000_000L, Surface.ROTATION_90)
        assertTrue("ROTATION_90 +devicePitch must produce +tiltX, got ${f90.tiltX}", f90.tiltX > 0.4f)
        assertEquals(0f, f90.tiltY, 0.05f)

        // Device +roll (device right pushed away) under ROTATION_90 pushes viewer's TOP edge away -> -tiltY
        val rollDelta = quatFromAxisAngle(0f, 1f, 0f, Math.toRadians(20.0).toFloat())
        val f90Roll = PaperTiltFilter(recenterRatePerSec = 0f, smoothingRatePerSec = 1000f)
        f90Roll.updateQuaternion(base[0], base[1], base[2], base[3], 1_000_000_000L, Surface.ROTATION_90)
        f90Roll.updateQuaternion(rollDelta[0], rollDelta[1], rollDelta[2], rollDelta[3], 1_020_000_000L, Surface.ROTATION_90)
        assertTrue("ROTATION_90 +deviceRoll must produce -tiltY, got ${f90Roll.tiltY}", f90Roll.tiltY < -0.4f)

        // ROTATION_270 is opposite of ROTATION_90
        val f270 = PaperTiltFilter(recenterRatePerSec = 0f, smoothingRatePerSec = 1000f)
        f270.updateQuaternion(base[0], base[1], base[2], base[3], 1_000_000_000L, Surface.ROTATION_270)
        f270.updateQuaternion(pitchDelta[0], pitchDelta[1], pitchDelta[2], pitchDelta[3], 1_020_000_000L, Surface.ROTATION_270)
        assertTrue("ROTATION_270 +devicePitch must produce -tiltX, got ${f270.tiltX}", f270.tiltX < -0.4f)
    }

    @Test
    fun microTremorBelowDeadzoneStaysZero() {
        val filter = PaperTiltFilter(recenterRatePerSec = 0f)
        val base = floatArrayOf(1f, 0f, 0f, 0f)
        filter.updateQuaternion(base[0], base[1], base[2], base[3], 1_000_000_000L)
        val tiny = quatFromAxisAngle(0f, 1f, 0f, 0.002f)
        filter.updateQuaternion(tiny[0], tiny[1], tiny[2], tiny[3], 1_020_000_000L)
        assertEquals(0f, filter.tiltX, 1e-5f)
        assertEquals(0f, filter.tiltY, 1e-5f)
    }

    @Test
    fun gentleDriftAutoRecentersOverTime() {
        val filter = PaperTiltFilter(recenterRatePerSec = 0.5f, smoothingRatePerSec = 50f)
        val base = floatArrayOf(1f, 0f, 0f, 0f)
        val tilted = quatFromAxisAngle(0f, 1f, 0f, Math.toRadians(18.0).toFloat())
        var t = 1_000_000_000L
        filter.updateQuaternion(base[0], base[1], base[2], base[3], t)
        t += 20_000_000L
        filter.updateQuaternion(tilted[0], tilted[1], tilted[2], tilted[3], t)
        val initialTilt = filter.tiltX
        assertTrue(initialTilt > 0.3f)

        // Hold new posture steadily for ~5 seconds
        repeat(250) {
            t += 20_000_000L
            filter.updateQuaternion(tilted[0], tilted[1], tilted[2], tilted[3], t)
        }
        assertTrue("Expected tilt to decay toward zero, was ${filter.tiltX} vs $initialTilt", filter.tiltX < initialTilt * 0.25f)
    }

    @Test
    fun stageTransformGentleConvergenceAndPanBounds() {
        assertEquals(1.0f, PaperStageTransform.tiltConvergenceFactor(1.0f), 1e-4f)
        assertEquals(10.0f, PaperStageTransform.maxTiltDegrees(1.0f), 1e-4f)
        assertEquals(3.5f, PaperStageTransform.pedestalTiltDegrees(1.0f), 1e-4f)
        assertEquals(14.0f, PaperStageTransform.iconTiltDegrees(1.0f, isOriginal = false), 1e-4f)
        assertEquals(5.5f, PaperStageTransform.iconTiltDegrees(1.0f, isOriginal = true), 1e-4f)

        val mid = PaperStageTransform.tiltConvergenceFactor(1.6f)
        assertEquals(0.75f, mid, 1e-3f)

        assertEquals(0.5f, PaperStageTransform.tiltConvergenceFactor(2.2f), 1e-4f)
        assertEquals(5.0f, PaperStageTransform.maxTiltDegrees(3.2f), 1e-4f)
        assertEquals(1.75f, PaperStageTransform.pedestalTiltDegrees(3.2f), 1e-4f)
        assertEquals(7.0f, PaperStageTransform.iconTiltDegrees(3.2f, isOriginal = false), 1e-4f)
        assertEquals(2.75f, PaperStageTransform.iconTiltDegrees(3.2f, isOriginal = true), 1e-4f)

        // Comfortable 12° wrist tilt should produce a clear, lively response (> 0.60)
        val filter = PaperTiltFilter(recenterRatePerSec = 0f, smoothingRatePerSec = 1000f)
        val base = floatArrayOf(1f, 0f, 0f, 0f)
        val wristTilt = quatFromAxisAngle(0f, 1f, 0f, Math.toRadians(12.0).toFloat())
        filter.updateQuaternion(base[0], base[1], base[2], base[3], 1_000_000_000L)
        filter.updateQuaternion(wristTilt[0], wristTilt[1], wristTilt[2], wristTilt[3], 1_020_000_000L)
        assertTrue("Expected lively > 0.60 response at 12° wrist tilt, got ${filter.tiltX}", filter.tiltX > 0.60f)

        // At 1x, no pan is allowed
        val (p1x, p1y) = PaperStageTransform.clampPan(120f, -90f, 900f, 600f, 300f, 1.0f)
        assertEquals(0f, p1x, 1e-4f)
        assertEquals(0f, p1y, 1e-4f)

        // At 2.2x, extreme pan is clamped inside finite safe bounds
        val (p2x, p2y) = PaperStageTransform.clampPan(9999f, -9999f, 900f, 600f, 300f, 2.2f)
        assertTrue(p2x > 0f && p2x < 400f)
        assertTrue(p2y < 0f && p2y > -300f)
    }
}
