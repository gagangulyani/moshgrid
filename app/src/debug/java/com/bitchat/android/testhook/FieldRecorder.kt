package com.bitchat.android.testhook

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.bitchat.android.R
import com.bitchat.android.mosh.CloseRangeSignal
import com.bitchat.android.services.AppStateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Debug only (field-test build): a spoken walk ([FieldScript]) that records what close-range Find sees, once a
 * second, for every MoshGrid phone in Bluetooth range, to files/fieldtest/session-*.jsonl on this phone. No
 * location: signal, transmit level, readings per second, band, compass and walk state, plus the step name.
 * `tools/release_gate/field_pull.py` copies finished sessions to the computer when the phone is plugged in.
 */
object FieldRecorder {
    private const val CHANNEL = "field_test"
    private const val NOTIFICATION_ID = 0x4F1E
    private var job: Job? = null
    @Volatile var currentStep: String? = null
        private set

    fun isRunning() = job?.isActive == true

    fun dir(context: Context) = File(context.filesDir, "fieldtest").apply { mkdirs() }

    fun start(context: Context, script: FieldScript = FieldScript.CHECK): String {
        stop()
        val app = context.applicationContext
        val name = "session-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val part = File(dir(app), "$name.jsonl.part")
        val watches = HashMap<String, () -> Unit>()
        var tts: TextToSpeech? = null
        tts = TextToSpeech(app) { }
        @Suppress("DEPRECATION")
        val wake = (app.getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "moshgrid:fieldtest")
            .apply { acquire(script.totalSeconds * 1000L + 60_000L) }
        // Same as the Finding page: scan without pause and advertise loudly while it records.
        val releaseBoost = runCatching { com.bitchat.android.mesh.PowerManager.getInstance(app).acquireCloseRangeBoost() }.getOrNull()
        // Every raw reading and sensor sample, tagged with the step, so the walk can be replayed offline.
        val raw = java.util.concurrent.ConcurrentLinkedQueue<JSONObject>()
        fun rawRow(kind: String, at: Long) = JSONObject().put("k", kind).put("ms", at).put("step", currentStep ?: "ready")
        CloseRangeSignal.tap = { peer, src, rssi, tx, at ->
            raw.add(rawRow("rssi", at).put("peer", peer.take(8)).put("src", src).put("rssi", rssi).put("tx", tx ?: JSONObject.NULL))
        }
        var magAccuracy = -1
        // Compass and steps, as the Finding page feeds them (direction from turning and from walking).
        val sm = app.getSystemService(Context.SENSOR_SERVICE) as? android.hardware.SensorManager
        val rot = FloatArray(9); var sx = 0.0; var sy = 0.0; var smoothed = false
        val sensors = object : android.hardware.SensorEventListener {
            override fun onSensorChanged(e: android.hardware.SensorEvent) {
                val now = SystemClock.elapsedRealtime()
                when (e.sensor.type) {
                    android.hardware.Sensor.TYPE_ROTATION_VECTOR -> {
                        android.hardware.SensorManager.getRotationMatrixFromVector(rot, e.values)
                        val h = com.bitchat.android.mosh.headingFromRotationMatrix(rot)
                        raw.add(rawRow("head", now).put("deg", h?.let { Math.round(it * 10) / 10.0 } ?: JSONObject.NULL)
                            .put("acc_deg", if (e.values.size > 4 && e.values[4] >= 0) Math.round(Math.toDegrees(e.values[4].toDouble())) else JSONObject.NULL)
                            .put("mag_acc", magAccuracy))
                        if (h == null) return
                        val x = Math.cos(Math.toRadians(h)); val y = Math.sin(Math.toRadians(h))
                        if (!smoothed) { sx = x; sy = y; smoothed = true } else { sx += 0.25 * (x - sx); sy += 0.25 * (y - sy) }
                        CloseRangeSignal.onHeading(now, (Math.toDegrees(Math.atan2(sy, sx)) + 360) % 360)
                    }
                    android.hardware.Sensor.TYPE_ACCELEROMETER -> {
                        raw.add(rawRow("acc", now).put("x", r2(e.values[0])).put("y", r2(e.values[1])).put("z", r2(e.values[2])))
                        CloseRangeSignal.onAccel(now,
                            Math.sqrt((e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]).toDouble()))
                    }
                    android.hardware.Sensor.TYPE_GYROSCOPE ->
                        raw.add(rawRow("gyro", now).put("x", r2(e.values[0])).put("y", r2(e.values[1])).put("z", r2(e.values[2])))
                    android.hardware.Sensor.TYPE_STEP_DETECTOR -> raw.add(rawRow("footstep", now))
                }
            }
            override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {
                if (s?.type == android.hardware.Sensor.TYPE_MAGNETIC_FIELD || s?.type == android.hardware.Sensor.TYPE_ROTATION_VECTOR) magAccuracy = a
            }
        }
        sm?.getDefaultSensor(android.hardware.Sensor.TYPE_ROTATION_VECTOR)?.let { sm.registerListener(sensors, it, android.hardware.SensorManager.SENSOR_DELAY_GAME) }
        sm?.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER)?.let { sm.registerListener(sensors, it, android.hardware.SensorManager.SENSOR_DELAY_GAME) }
        listOf(android.hardware.Sensor.TYPE_GYROSCOPE, android.hardware.Sensor.TYPE_STEP_DETECTOR, android.hardware.Sensor.TYPE_MAGNETIC_FIELD)
            .forEach { t -> sm?.getDefaultSensor(t)?.let { sm.registerListener(sensors, it, android.hardware.SensorManager.SENSOR_DELAY_GAME) } }
        // Wi-Fi distance too, if both phones can (this app only; both phones need the debug hook "ranging" on=true and Find open).
        val aware = com.bitchat.android.wifiaware.WifiAwareController
        val rangingWas = aware.rangingEnabled
        // Off: walk 5 got no Wi-Fi distance at all (other phone not a friend of this app) and readings thinned out.
        val responder: AutoCloseable? = null
        val ranging = HashMap<String, Job>()
        fun say(text: String) { tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, text.hashCode().toString()) }
        notify(app, "Field test recording", "Follow the spoken steps. Keep this app open.", running = true)
        job = CoroutineScope(SupervisorJob() + Dispatchers.Default).launch {
            try {
                delay(1_500) // speech engine start-up
                val t0 = SystemClock.elapsedRealtime()
                val tick = android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 60)
                var lastCount = CloseRangeSignal.readingCount()
                var lastReadingAt = SystemClock.elapsedRealtime()
                part.bufferedWriter().use { w ->
                    w.write(JSONObject().put("k", "start").put("ms", t0).put("model", android.os.Build.MODEL)
                        .put("sdk", android.os.Build.VERSION.SDK_INT).put("script", JSONArray(script.steps.map { JSONObject()
                            .put("id", it.id).put("seconds", it.seconds).put("still", it.still) })).toString()); w.newLine()
                    var el = 0
                    while (isActive) {
                        val step = script.stepAt(el) ?: break
                        currentStep = step.id
                        script.cueAt(el)?.let { say(it) }
                        // Watch every MoshGrid phone linked now (the tester's other phone need not be a friend here).
                        AppStateStore.peers.value.forEach { p -> if (p !in watches) watches[p] = CloseRangeSignal.watch(p) }
                        AppStateStore.peers.value.forEach { p ->
                            if (aware.rangingEnabled && p !in ranging) ranging[p] = launch {
                                runCatching { aware.rangeTo(p).collect { r ->
                                    raw.add(rawRow("rtt", SystemClock.elapsedRealtime()).put("peer", p.take(8))
                                        .put("mm", r?.distanceMm ?: JSONObject.NULL).put("sd_mm", r?.stdDevMm ?: JSONObject.NULL))
                                } }
                            }
                        }
                        val now = SystemClock.elapsedRealtime()
                        CloseRangeSignal.trace(now).forEach { (peer, m) ->
                            val o = JSONObject().put("t", el).put("step", step.id).put("peer", peer.take(8))
                            m.forEach { (k, v) -> o.put(k, if (v is List<*>) JSONArray(v) else v ?: JSONObject.NULL) }
                            w.write(o.toString()); w.newLine()
                        }
                        w.flush()
                        el++
                        // Until the next second: a tick for every new reading, "No signal" after 8 quiet seconds.
                        val until = t0 + el * 1000L
                        while (SystemClock.elapsedRealtime() < until) {
                            val n = CloseRangeSignal.readingCount()
                            if (n > lastCount) { tick.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 40); lastCount = n; lastReadingAt = SystemClock.elapsedRealtime() }
                            delay(100)
                            while (true) { val r = raw.poll() ?: break; w.write(r.toString()); w.newLine() }
                        }
                        if (SystemClock.elapsedRealtime() - lastReadingAt > 8_000 && script.cueAt(el) == null && el > 10) {
                            say("No signal."); lastReadingAt = SystemClock.elapsedRealtime()
                        }
                    }
                }
                ranging.values.forEach { it.cancel() }
                                part.renameTo(File(part.parentFile, "$name.jsonl"))
                say("Field test done. Recording saved. Plug the phone into the computer.")
                delay(5_000)
            } finally {
                currentStep = null
                watches.values.forEach { it() }
                releaseBoost?.invoke()
                sm?.unregisterListener(sensors)
                CloseRangeSignal.tap = null
                ranging.values.forEach { it.cancel() }
                runCatching { responder?.close() }
                runCatching { aware.setRangingEnabled(rangingWas) }
                runCatching { if (wake.isHeld) wake.release() }
                tts?.shutdown()
                notify(app, "Field test saved", "Plug into the computer to copy it, or start another.", running = false)
            }
        }
        return name
    }

    fun stop() { job?.cancel(); job = null }

    /** Done: offers "Start again" so another walk needs no computer. */
    private fun notify(context: Context, title: String, text: String, running: Boolean) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL) == null)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Field test", NotificationManager.IMPORTANCE_DEFAULT))
        val start = PendingIntent.getBroadcast(context, 1,
            Intent(TestHookReceiver.ACTION).setComponent(ComponentName(context, TestHookReceiver::class.java))
                .putExtra("cmd", "field_record_start"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getBroadcast(context, 2,
            Intent(TestHookReceiver.ACTION).setComponent(ComponentName(context, TestHookReceiver::class.java))
                .putExtra("cmd", "field_record_stop"),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification).setContentTitle(title).setContentText(text)
            .setOngoing(running)
            .apply { if (running) addAction(0, "Stop", stop) else addAction(0, "Start field test", start) }
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(NOTIFICATION_ID, n) }
    }

    private fun r2(v: Float) = Math.round(v * 100) / 100.0
}
