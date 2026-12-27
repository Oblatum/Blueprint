package dev.jahir.blueprint.extensions

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Display
import android.view.Surface
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Pure math state for relative 3D tilt estimation.
 * Kept platform-free so quaternion zeroing, recentering, and damping can be unit-tested on JVM.
 */
class PaperTiltFilter(
    private val sensitivityRad: Float = 0.24f,
    private val deadzoneRad: Float = 0.0025f,
    private val recenterRatePerSec: Float = 0.055f,
    private val smoothingRatePerSec: Float = 16f,
) {
    private var hasBaseQuat = false
    private val baseQuat = FloatArray(4)

    private var hasBaseGravity = false
    private val baseGravity = FloatArray(3)

    private var lastTimestampNs = 0L

    var tiltX: Float = 0f
        private set
    var tiltY: Float = 0f
        private set

    fun reset() {
        hasBaseQuat = false
        hasBaseGravity = false
        lastTimestampNs = 0L
        tiltX = 0f
        tiltY = 0f
    }

    /**
     * Feeds a unit quaternion `[w, x, y, z]` (same layout as [SensorManager.getQuaternionFromVector]).
     * Returns true if the smoothed tilt changed meaningfully.
     */
    fun updateQuaternion(
        w: Float,
        x: Float,
        y: Float,
        z: Float,
        timestampNs: Long,
        displayRotation: Int = Surface.ROTATION_0,
    ): Boolean {
        val norm = sqrt(w * w + x * x + y * y + z * z)
        if (norm < 1e-5f) return false
        val nw = w / norm
        val nx = x / norm
        val ny = y / norm
        val nz = z / norm

        if (!hasBaseQuat) {
            baseQuat[0] = nw
            baseQuat[1] = nx
            baseQuat[2] = ny
            baseQuat[3] = nz
            hasBaseQuat = true
            lastTimestampNs = timestampNs
            return false
        }

        val dt = computeDtSeconds(timestampNs)
        lastTimestampNs = timestampNs

        // Ensure shortest-arc hemisphere relative to current baseline
        val dot = baseQuat[0] * nw + baseQuat[1] * nx + baseQuat[2] * ny + baseQuat[3] * nz
        val cw = if (dot < 0f) -nw else nw
        val cx = if (dot < 0f) -nx else nx
        val cy = if (dot < 0f) -ny else ny
        val cz = if (dot < 0f) -nz else nz

        // Relative rotation qRel = conj(base) * current (in device-local coordinates)
        val bw = baseQuat[0]
        val bx = -baseQuat[1]
        val by = -baseQuat[2]
        val bz = -baseQuat[3]

        var rw = bw * cw - bx * cx - by * cy - bz * cz
        var rx = bw * cx + bx * cw + by * cz - bz * cy
        var ry = bw * cy - bx * cz + by * cw + bz * cx
        var rz = bw * cz + bx * cy - by * cx + bz * cw
        if (rw < 0f) {
            rw = -rw
            rx = -rx
            ry = -ry
            rz = -rz
        }

        // Local device-axis angles (rad):
        // pitchRad > 0 => phone bottom pushed away (card faces down)
        // rollRad  > 0 => phone right edge pushed away (card faces right)
        val rawPitch = atan2(2f * (rw * rx + ry * rz), 1f - 2f * (rx * rx + ry * ry))
        val sinRoll = (2f * (rw * ry - rz * rx)).coerceIn(-1f, 1f)
        val rawRoll = kotlin.math.asin(sinRoll)

        // Gently drift baseline toward current posture so changing grip/reclining auto-rezeros
        val driftAlpha = (1f - exp(-dt * recenterRatePerSec)).coerceIn(0f, 0.25f)
        if (driftAlpha > 0f) {
            val mw = baseQuat[0] + (cw - baseQuat[0]) * driftAlpha
            val mx = baseQuat[1] + (cx - baseQuat[1]) * driftAlpha
            val my = baseQuat[2] + (cy - baseQuat[2]) * driftAlpha
            val mz = baseQuat[3] + (cz - baseQuat[3]) * driftAlpha
            val mNorm = sqrt(mw * mw + mx * mx + my * my + mz * mz)
            if (mNorm > 1e-5f) {
                baseQuat[0] = mw / mNorm
                baseQuat[1] = mx / mNorm
                baseQuat[2] = my / mNorm
                baseQuat[3] = mz / mNorm
            }
        }

        return applyScreenMappedAngles(rawRoll, rawPitch, dt, displayRotation)
    }

    /**
     * Fallback for devices without rotation-vector sensors (gravity / accelerometer vector).
     */
    fun updateGravity(
        gx: Float,
        gy: Float,
        gz: Float,
        timestampNs: Long,
        displayRotation: Int = Surface.ROTATION_0,
    ): Boolean {
        val norm = sqrt(gx * gx + gy * gy + gz * gz)
        if (norm < 1e-4f) return false
        val nx = gx / norm
        val ny = gy / norm
        val nz = gz / norm

        if (!hasBaseGravity) {
            baseGravity[0] = nx
            baseGravity[1] = ny
            baseGravity[2] = nz
            hasBaseGravity = true
            lastTimestampNs = timestampNs
            return false
        }

        val dt = computeDtSeconds(timestampNs)
        lastTimestampNs = timestampNs

        // Cross product base × current approximates small-angle local rotation around X/Y
        val crossX = baseGravity[1] * nz - baseGravity[2] * ny
        val crossY = baseGravity[2] * nx - baseGravity[0] * nz
        val rawPitch = -crossX
        val rawRoll = -crossY

        val driftAlpha = (1f - exp(-dt * recenterRatePerSec)).coerceIn(0f, 0.25f)
        if (driftAlpha > 0f) {
            val mx = baseGravity[0] + (nx - baseGravity[0]) * driftAlpha
            val my = baseGravity[1] + (ny - baseGravity[1]) * driftAlpha
            val mz = baseGravity[2] + (nz - baseGravity[2]) * driftAlpha
            val mNorm = sqrt(mx * mx + my * my + mz * mz)
            if (mNorm > 1e-4f) {
                baseGravity[0] = mx / mNorm
                baseGravity[1] = my / mNorm
                baseGravity[2] = mz / mNorm
            }
        }

        return applyScreenMappedAngles(rawRoll, rawPitch, dt, displayRotation)
    }

    private fun computeDtSeconds(timestampNs: Long): Float {
        if (lastTimestampNs <= 0L || timestampNs <= lastTimestampNs) return 1f / 60f
        return ((timestampNs - lastTimestampNs) / 1_000_000_000f).coerceIn(1f / 240f, 0.12f)
    }

    private fun applyScreenMappedAngles(
        deviceRollRad: Float,
        devicePitchRad: Float,
        dt: Float,
        displayRotation: Int,
    ): Boolean {
        val screenRoll: Float
        val screenPitch: Float
        when (displayRotation) {
            Surface.ROTATION_90 -> {
                // Device turned 90° CCW: viewer's right (+X_screen) is device bottom (-Y_dev),
                // viewer's up (+Y_screen) is device right (+X_dev).
                screenRoll = devicePitchRad
                screenPitch = -deviceRollRad
            }
            Surface.ROTATION_180 -> {
                screenRoll = -deviceRollRad
                screenPitch = -devicePitchRad
            }
            Surface.ROTATION_270 -> {
                screenRoll = -devicePitchRad
                screenPitch = deviceRollRad
            }
            else -> {
                screenRoll = deviceRollRad
                screenPitch = devicePitchRad
            }
        }

        val cleanRoll = applyDeadzone(screenRoll)
        val cleanPitch = applyDeadzone(screenPitch)

        val targetX = tanh((cleanRoll / sensitivityRad).toDouble()).toFloat().coerceIn(-1f, 1f)
        val targetY = tanh((cleanPitch / sensitivityRad).toDouble()).toFloat().coerceIn(-1f, 1f)

        val smoothAlpha = (1f - exp(-dt * smoothingRatePerSec)).coerceIn(0.05f, 1f)
        val nextX = tiltX + (targetX - tiltX) * smoothAlpha
        val nextY = tiltY + (targetY - tiltY) * smoothAlpha
        val changed = hypot((nextX - tiltX).toDouble(), (nextY - tiltY).toDouble()) > 0.0005
        tiltX = nextX
        tiltY = nextY
        return changed
    }

    private fun applyDeadzone(rad: Float): Float {
        val mag = abs(rad)
        if (mag <= deadzoneRad) return 0f
        return if (rad > 0f) mag - deadzoneRad else -(mag - deadzoneRad)
    }
}

/**
 * Lifecycle-friendly gyroscope controller shared by both HyperOS (Compose) and Blueprint (View)
 * icon preview stages. Zero runtime permissions; unregisters immediately when stopped.
 */
class PaperTiltSensorController(
    context: Context,
    private val onTiltChanged: (tiltX: Float, tiltY: Float) -> Unit,
) : SensorEventListener {

    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val displayManager = appContext.getSystemService(Context.DISPLAY_SERVICE) as? DisplayManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val filter = PaperTiltFilter()
    private val quatBuffer = FloatArray(4)

    @Volatile
    private var cachedRotation: Int = readDefaultDisplayRotation(displayManager)
    private var activeSensor: Sensor? = null
    private var usingQuaternion = false
    private var listening = false

    private val displayListener = object : DisplayManager.DisplayListener {
        override fun onDisplayAdded(displayId: Int) = Unit
        override fun onDisplayRemoved(displayId: Int) = Unit
        override fun onDisplayChanged(displayId: Int) {
            if (!listening || displayId != Display.DEFAULT_DISPLAY) return
            val next = readDefaultDisplayRotation(displayManager)
            if (next != cachedRotation) {
                cachedRotation = next
                filter.reset()
                onTiltChanged(0f, 0f)
            }
        }
    }

    fun start(enabled: Boolean = true) {
        if (!enabled || !areSystemAnimatorsEnabled(appContext)) {
            stop()
            return
        }
        if (listening) return
        val manager = sensorManager ?: return
        val sensor = resolvePreferredSensor(manager) ?: return
        filter.reset()
        cachedRotation = readDefaultDisplayRotation(displayManager)
        activeSensor = sensor
        usingQuaternion =
            sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR ||
            sensor.type == Sensor.TYPE_ROTATION_VECTOR
        listening = runCatching {
            manager.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
        }.getOrDefault(false)
        if (listening) {
            runCatching { displayManager?.registerDisplayListener(displayListener, mainHandler) }
        } else {
            activeSensor = null
        }
    }

    fun stop() {
        if (listening) {
            runCatching { sensorManager?.unregisterListener(this) }
            runCatching { displayManager?.unregisterDisplayListener(displayListener) }
            listening = false
        }
        activeSensor = null
        filter.reset()
        onTiltChanged(0f, 0f)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!listening || event.values.size < 3) return
        val rotation = cachedRotation
        val changed = if (usingQuaternion) {
            SensorManager.getQuaternionFromVector(quatBuffer, event.values)
            filter.updateQuaternion(
                w = quatBuffer[0],
                x = quatBuffer[1],
                y = quatBuffer[2],
                z = quatBuffer[3],
                timestampNs = event.timestamp,
                displayRotation = rotation,
            )
        } else {
            filter.updateGravity(
                gx = event.values[0],
                gy = event.values[1],
                gz = event.values[2],
                timestampNs = event.timestamp,
                displayRotation = rotation,
            )
        }
        if (changed) {
            onTiltChanged(filter.tiltX, filter.tiltY)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    companion object {
        fun areSystemAnimatorsEnabled(context: Context): Boolean = runCatching {
            Settings.Global.getFloat(
                context.contentResolver,
                Settings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) > 0f
        }.getOrDefault(true)

        private fun resolvePreferredSensor(manager: SensorManager): Sensor? =
            manager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
                ?: manager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
                ?: manager.getDefaultSensor(Sensor.TYPE_GRAVITY)
                ?: manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        private fun readDefaultDisplayRotation(displayManager: DisplayManager?): Int = runCatching {
            displayManager?.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: Surface.ROTATION_0
        }.getOrDefault(Surface.ROTATION_0)
    }
}
