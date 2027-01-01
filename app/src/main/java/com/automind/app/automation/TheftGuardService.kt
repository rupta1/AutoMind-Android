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
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import com.automind.app.R
import com.automind.app.monitoring.MonitoringStore
import kotlin.math.sqrt

/**
 * User-armed local theft deterrence. Movement and charger removal are
 * detected only while the user has explicitly armed the guard.
 */
class TheftGuardService : Service(), SensorEventListener {
    private lateinit var sensors: SensorManager
    private lateinit var store: MonitoringStore
    private var accelerometer: Sensor? = null
    private var armedAt = 0L
    private var baselineMagnitude = SensorManager.GRAVITY_EARTH
    private var lastMotionAt = 0L
    private var chargerWasConnected: Boolean? = null
    private var alarmActive = false
    private var tone: ToneGenerator? = null

    private val powerReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_BATTERY_CHANGED) return
            val plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            val previous = chargerWasConnected
            chargerWasConnected = plugged
            if (previous == true && !plugged && System.currentTimeMillis() - armedAt > ARM_GRACE_MS) {
                triggerAlarm("Charging cable disconnected while Theft Guard was armed.")
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        store = MonitoringStore(this)
        sensors = getSystemService(Context.SENSOR_SERVICE) as SensorManager
        accelerometer = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        createChannel()
        startForeground(NOTIFICATION_ID, notification("Theft Guard armed · monitoring device movement and charging."))
        armedAt = System.currentTimeMillis()
        accelerometer?.let { sensors.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL) }
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(powerReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        else registerReceiver(powerReceiver, filter)
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ARMED, true).apply()
        store.append("THEFT GUARD", "Theft Guard armed. Movement and charger-removal monitoring started.")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_DISARM) {
            disarm()
            stopSelf()
            return START_NOT_STICKY
        }
        return START_STICKY
    }

    override fun onSensorChanged(event: SensorEvent?) {
        if (event?.sensor?.type != Sensor.TYPE_ACCELEROMETER || alarmActive) return
        val x = event.values[0]
        val y = event.values[1]
        val z = event.values[2]
        val magnitude = sqrt(x * x + y * y + z * z)
        val now = System.currentTimeMillis()
        if (now - armedAt < ARM_GRACE_MS) {
            baselineMagnitude = magnitude
            return
        }
        val delta = kotlin.math.abs(magnitude - baselineMagnitude)
        baselineMagnitude = baselineMagnitude * 0.92f + magnitude * 0.08f
        if (delta > MOTION_THRESHOLD && now - lastMotionAt > MOTION_COOLDOWN_MS) {
            lastMotionAt = now
            triggerAlarm("Unexpected device movement detected while Theft Guard was armed.")
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun triggerAlarm(reason: String) {
        if (alarmActive) return
        alarmActive = true
        store.append("THEFT ALERT", reason)
        getSystemService(NotificationManager::class.java).notify(ALERT_ID, alertNotification(reason))
        runCatching {
            tone = ToneGenerator(AudioManager.STREAM_ALARM, 100).also {
                it.startTone(ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, ALARM_DURATION_MS)
            }
        }
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= 31) {
                (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else @Suppress("DEPRECATION") (getSystemService(VIBRATOR_SERVICE) as Vibrator)
            if (Build.VERSION.SDK_INT >= 26) vibrator.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 500, 250, 500, 250, 900), 0))
            else @Suppress("DEPRECATION") vibrator.vibrate(longArrayOf(0, 500, 250, 500, 250, 900), 0)
        }
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ALERT_ACTIVE, true).apply()
    }

    private fun disarm() {
        alarmActive = false
        runCatching { tone?.stop() }
        runCatching { tone?.release() }
        tone = null
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= 31) {
                (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else @Suppress("DEPRECATION") (getSystemService(VIBRATOR_SERVICE) as Vibrator)
            vibrator.cancel()
        }
        getSystemService(NotificationManager::class.java).cancel(ALERT_ID)
        getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putBoolean(KEY_ARMED, false).putBoolean(KEY_ALERT_ACTIVE, false).apply()
        store.append("THEFT GUARD", "Theft Guard disarmed by the user.")
    }

    private fun notification(message: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("ThiefTether · Theft Guard")
            .setContentText(message)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()

    private fun alertNotification(message: String): Notification =
        NotificationCompat.Builder(this, ALERT_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("ThiefTether theft alert")
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setAutoCancel(false)
            .build()

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "Theft Guard", NotificationManager.IMPORTANCE_LOW))
            manager.createNotificationChannel(NotificationChannel(ALERT_CHANNEL_ID, "Theft alerts", NotificationManager.IMPORTANCE_HIGH))
        }
    }

    override fun onDestroy() {
        runCatching { sensors.unregisterListener(this) }
        runCatching { unregisterReceiver(powerReceiver) }
        disarm()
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
        private const val MOTION_THRESHOLD = 2.8f
        private const val MOTION_COOLDOWN_MS = 15_000L
        private const val ALARM_DURATION_MS = 10_000
    }
}
