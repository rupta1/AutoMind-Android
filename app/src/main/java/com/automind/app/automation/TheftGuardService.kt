package com.automind.app.automation

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.BatteryManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.automind.app.monitoring.MonitoringStore
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * User-armed local theft deterrence. Runs as a foreground service, uses
 * wake-up accelerometer when available, and monitors charger state from the
 * sticky battery broadcast. Explicit disarm is the only action that clears
 * the armed preference.
 */
class TheftGuardService : Service(), SensorEventListener {
    private lateinit var sensors: SensorManager
    private lateinit var store: MonitoringStore
    private var accelerometer: Sensor? = null
    private var armedAt = 0L
    private var gravity = SensorManager.GRAVITY_EARTH
    private var lastMotionAt = 0L
    private var lastAlarmAt = 0L
    private var chargerWasConnected: Boolean? = null
    private var alarmActive = false
    private var tone: ToneGenerator? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val handler = Handler(Looper.getMainLooper())
    private var alarmReset: Runnable? = null

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            val previous = chargerWasConnected
            chargerWasConnected = plugged
            if (previous == true && !plugged && isArmedAndPastGrace()) {
                triggerAlarm("Charging cable disconnected while Theft Guard was armed.")
            }
            updateOngoingNotification()
        }
    }

    override fun onCreate() {
        super.onCreate()
        store = MonitoringStore(this)
        sensors = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelerometer = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER_WAKE_UP)
            ?: sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        createChannel()
        startForeground(NOTIFICATION_ID, notification("Theft Guard armed · monitoring movement and charging."))
        armedAt = System.currentTimeMillis()

        // Seed the charger baseline from the sticky battery state before
        // registering the receiver; this avoids missing the first unplug edge.
        val batteryFilter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        val initialBattery = registerReceiver(null, batteryFilter)
        chargerWasConnected = initialBattery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)?.let { it != 0 }

        if (Build.VERSION.SDK_INT >= 33) registerReceiver(powerReceiver, batteryFilter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(powerReceiver, batteryFilter)

        accelerometer?.let { sensor ->
            // Request low-latency samples so a short pickup is less likely to
            // be lost when the UI is backgrounded.
            sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME, 0)
        }

        acquireWakeLock()
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ARMED, true)
            .putBoolean(KEY_ALERT_ACTIVE, false)
            .apply()
        store.append(
            "THEFT GUARD",
            "Theft Guard armed. Movement sensor: ${if (accelerometer != null) "available" else "unavailable"}; charger monitoring active."
        )
        if (accelerometer == null) {
            store.append("THEFT GUARD", "This device has no accelerometer; movement detection is unavailable.")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISARM) {
            disarmByUser()
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    private fun acquireWakeLock() {
        runCatching {
            val power = getSystemService(Context.POWER_SERVICE) as PowerManager
            wakeLock = power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "$packageName:TheftGuard").apply {
                setReferenceCounted(false)
                acquire()
            }
        }.onFailure {
            store.append("THEFT GUARD", "Wake lock unavailable: ${it.javaClass.simpleName}.")
        }
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_ACCELEROMETER &&
            event?.sensor?.type != Sensor.TYPE_ACCELEROMETER_WAKE_UP) return
        if (!isArmedAndPastGrace() || alarmActive) return

        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val magnitude = sqrt(x * x + y * y + z * z)
        val delta = abs(magnitude - gravity)
        // Slow gravity baseline prevents the filter from adapting away a
        // real pickup immediately. Peak acceleration is used for triggering.
        gravity = gravity * 0.96f + magnitude * 0.04f
        val now = System.currentTimeMillis()
        if (delta >= MOTION_THRESHOLD && now - lastMotionAt >= MOTION_COOLDOWN_MS) {
            lastMotionAt = now
            triggerAlarm("Unexpected device movement detected while Theft Guard was armed.")
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun isArmedAndPastGrace(): Boolean =
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ARMED, false) &&
            System.currentTimeMillis() - armedAt >= ARM_GRACE_MS

    private fun triggerAlarm(reason: String) {
        val now = System.currentTimeMillis()
        if (alarmActive || now - lastAlarmAt < ALARM_COOLDOWN_MS) return
        alarmActive = true
        lastAlarmAt = now
        store.append("THEFT ALERT", reason)
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ALERT_ACTIVE, true).apply()

        getSystemService(NotificationManager::class.java).notify(ALERT_ID, alertNotification(reason))
        runCatching {
            tone?.release()
            tone = ToneGenerator(AudioManager.STREAM_ALARM, 100).also {
                it.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, ALARM_DURATION_MS)
            }
        }.onFailure {
            store.append("THEFT ALERT", "Alarm audio could not start: ${it.javaClass.simpleName}.")
        }
        runCatching { vibrateAlarm() }
        updateOngoingNotification()

        alarmReset?.let(handler::removeCallbacks)
        alarmReset = Runnable {
            stopAlarmOutput()
            alarmActive = false
            getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ALERT_ACTIVE, false).apply()
            getSystemService(NotificationManager::class.java).cancel(ALERT_ID)
            updateOngoingNotification()
        }.also { handler.postDelayed(it, ALARM_ACTIVE_DURATION_MS) }
    }

    private fun stopAlarmOutput() {
        runCatching { tone?.stopTone() }
        runCatching { tone?.release() }
        tone = null
        runCatching { getVibrator().cancel() }
    }

    private fun disarmByUser() {
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ARMED, false).putBoolean(KEY_ALERT_ACTIVE, false).apply()
        alarmReset?.let(handler::removeCallbacks)
        alarmReset = null
        alarmActive = false
        stopAlarmOutput()
        getSystemService(NotificationManager::class.java).cancel(ALERT_ID)
        store.append("THEFT GUARD", "Theft Guard disarmed by the user.")
    }

    private fun updateOngoingNotification() {
        val message = if (alarmActive) "Theft alert active · disarm in ThiefTether"
            else "Armed · monitoring movement and charger connection"
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(message))
    }

    @Suppress("DEPRECATION")
    private fun vibrateAlarm() {
        val vibrator = getVibrator()
        if (Build.VERSION.SDK_INT >= 26) {
            vibrator.vibrate(
                VibrationEffect.createWaveform(
                    longArrayOf(0, 600, 250, 600, 250, 900),
                    0
                )
            )
        } else {
            vibrator.vibrate(longArrayOf(0, 600, 250, 600, 250, 900), 0)
        }
    }

    @Suppress("DEPRECATION")
    private fun getVibrator(): Vibrator =
        if (Build.VERSION.SDK_INT >= 31) {
            (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
        } else {
            getSystemService(VIBRATOR_SERVICE) as Vibrator
        }

    private fun notification(message: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("ThiefTether · Theft Guard")
            .setContentText(message)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()

    private fun alertNotification(message: String): Notification =
        NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("ThiefTether theft alert")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(false)
            .build()

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "Theft Guard", NotificationManager.IMPORTANCE_LOW)
            )
            manager.createNotificationChannel(
                NotificationChannel(ALERT_CHANNEL_ID, "Theft alerts", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Audible and visible alerts when armed theft detection is triggered."
                    setSound(null, null)
                    enableVibration(true)
                }
            )
        }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep the foreground service armed when the user removes the UI task.
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        alarmReset?.let(handler::removeCallbacks)
        stopAlarmOutput()
        runCatching { sensors.unregisterListener(this) }
        runCatching { unregisterReceiver(powerReceiver) }
        runCatching { wakeLock?.let { if (it.isHeld) it.release() } }
        wakeLock = null
        // Do not clear KEY_ARMED here: Android may recreate a START_STICKY
        // service after process reclamation. Only explicit user disarm clears it.
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val PREFS = "thieftether_theft_guard"
        const val KEY_ARMED = "armed"
        const val KEY_ALERT_ACTIVE = "alert_active"
        const val ACTION_DISARM = "com.automind.app.action.DISARM_THEFT_GUARD"
        private const val CHANNEL_ID = "thieftether_theft_guard"
        private const val ALERT_CHANNEL_ID = "thieftether_theft_alerts"
        private const val NOTIFICATION_ID = 7301
        private const val ALERT_ID = 7302
        private const val ARM_GRACE_MS = 5_000L
        private const val MOTION_THRESHOLD = 2.3f
        private const val MOTION_COOLDOWN_MS = 4_000L
        private const val ALARM_COOLDOWN_MS = 4_000L
        private const val ALARM_DURATION_MS = 10_000
        private const val ALARM_ACTIVE_DURATION_MS = 12_000L
    }
}
