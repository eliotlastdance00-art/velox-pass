package tm.veloxpass.core.security

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import tm.veloxpass.core.model.AlarmSoundPreset
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

object TicketAlarmPlayer {
    const val ACTION_STOP_ALARM = "tm.veloxpass.action.STOP_ALARM"
    private const val SAMPLE_RATE = 44100

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    @Volatile
    private var activeToken = 0L

    @Volatile
    private var activeTrack: AudioTrack? = null

    @Volatile
    private var activeMediaPlayer: MediaPlayer? = null

    @Volatile
    private var activeVibrator: Vibrator? = null

    @Synchronized
    fun startAlarm(context: Context, settings: SettingsStore, isPurchase: Boolean) {
        if (!settings.isAlarmSoundEnabled()) return
        // A hold is not a ticket yet: never make it sound like a purchase.
        if (!isPurchase && !settings.isAlarmOnHoldEnabled()) {
            if (settings.isAlarmVibrateEnabled()) vibrateOnly(context)
            return
        }
        val preset = settings.getAlarmPreset()
        val customUri = settings.getCustomAlarmUri()
        val durationMs = if (isPurchase) 15_000L else 8_000L
        val vibrate = settings.isAlarmVibrateEnabled()
        playInternal(context.applicationContext, preset, customUri, durationMs, 800L, vibrate)
    }

    /** Short, gentle buzz used when a hold arrives but the siren is muted. */
    @Synchronized
    fun vibrateOnly(context: Context) {
        runCatching {
            val vibrator = resolveVibrator(context.applicationContext) ?: return
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(
                    VibrationEffect.createWaveform(longArrayOf(0L, 120L, 140L, 120L), -1),
                )
            } else {
                @Suppress("DEPRECATION")
                vibrator.vibrate(longArrayOf(0L, 120L, 140L, 120L), -1)
            }
        }
    }

    @Synchronized
    fun playQuickPreview(context: Context, preset: AlarmSoundPreset, customUri: String? = null) {
        playInternal(context.applicationContext, preset, customUri, 2_200L, 800L, vibrate = false)
    }

    @Synchronized
    fun playTestSound(context: Context, settings: SettingsStore) {
        playInternal(
            appContext = context.applicationContext,
            preset = settings.getAlarmPreset(),
            customUri = settings.getCustomAlarmUri(),
            durationMs = 4_500L,
            intervalMs = 800L,
            vibrate = settings.isAlarmVibrateEnabled(),
        )
    }

    @Synchronized
    fun stopAlarm(context: Context? = null) {
        activeToken++
        _isPlaying.value = false
        runCatching {
            activeMediaPlayer?.stop()
            activeMediaPlayer?.release()
        }
        activeMediaPlayer = null
        runCatching {
            activeTrack?.pause()
            activeTrack?.flush()
            activeTrack?.stop()
            activeTrack?.release()
        }
        activeTrack = null
        runCatching { activeVibrator?.cancel() }
        if (context != null) {
            runCatching { resolveVibrator(context.applicationContext)?.cancel() }
        }
        activeVibrator = null
    }

    private fun playInternal(
        appContext: Context,
        preset: AlarmSoundPreset,
        customUri: String?,
        durationMs: Long,
        intervalMs: Long,
        vibrate: Boolean,
    ) {
        stopAlarm(appContext)
        val token = ++activeToken
        _isPlaying.value = true

        if (vibrate) {
            runCatching {
                val vib = resolveVibrator(appContext)
                if (vib != null && vib.hasVibrator()) {
                    activeVibrator = vib
                    val pattern = longArrayOf(0L, 320L, 420L)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        vib.vibrate(VibrationEffect.createWaveform(pattern, 0))
                    } else {
                        @Suppress("DEPRECATION")
                        vib.vibrate(pattern, 0)
                    }
                }
            }
        }

        if (preset == AlarmSoundPreset.CUSTOM && !customUri.isNullOrBlank()) {
            val startedCustom = tryPlayCustomUri(appContext, customUri, durationMs, token)
            if (startedCustom) return
        }

        val effectivePreset = if (preset == AlarmSoundPreset.CUSTOM) AlarmSoundPreset.CYBER_PULSE else preset

        thread(name = "VeloxAlarmThread", isDaemon = true) {
            var track: AudioTrack? = null
            try {
                val pcm = buildCyclePcm(effectivePreset, intervalMs)
                val minBuf = AudioTrack.getMinBufferSize(
                    SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(4096)

                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                val fmt = AudioFormat.Builder()
                    .setSampleRate(SAMPLE_RATE)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()

                track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    .setBufferSizeInBytes(maxOf(minBuf, pcm.size * 2))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                activeTrack = track
                track.play()

                val endAt = System.currentTimeMillis() + durationMs
                while (activeToken == token && System.currentTimeMillis() < endAt) {
                    val written = track.write(pcm, 0, pcm.size)
                    if (written <= 0 || activeToken != token) break
                }
            } catch (_: Throwable) {
                // Keep UI resilient even if audio subsystem is unavailable
            } finally {
                runCatching {
                    track?.pause()
                    track?.flush()
                    track?.stop()
                    track?.release()
                }
                if (activeToken == token) {
                    activeTrack = null
                    runCatching { activeVibrator?.cancel() }
                    activeVibrator = null
                    _isPlaying.value = false
                }
            }
        }
    }

    private fun buildCyclePcm(preset: AlarmSoundPreset, intervalMs: Long): ShortArray {
        val totalSamples = ((SAMPLE_RATE * intervalMs) / 1000L).toInt().coerceAtLeast(SAMPLE_RATE / 3)
        val out = ShortArray(totalSamples)
        val amp = 26000.0
        for (i in 0 until totalSamples) {
            val t = i.toDouble() / SAMPLE_RATE
            val cycleFrac = i.toDouble() / totalSamples
            val sample = when (preset) {
                AlarmSoundPreset.CYBER_PULSE -> {
                    val p1 = if (t < 0.14) {
                        sin(2.0 * PI * 880.0 * t) * 0.6 + sin(2.0 * PI * 1318.5 * t) * 0.4
                    } else 0.0
                    val p2 = if (t in 0.18..0.34) {
                        sin(2.0 * PI * 1174.7 * t) * 0.6 + sin(2.0 * PI * 1760.0 * t) * 0.4
                    } else 0.0
                    val env = if (t < 0.14) exp(-10.0 * t) else if (t in 0.18..0.34) exp(-10.0 * (t - 0.18)) else 0.0
                    (p1 + p2) * env
                }
                AlarmSoundPreset.CHIME -> {
                    when {
                        t < 0.16 -> sin(2.0 * PI * 523.25 * t) * exp(-7.0 * t)
                        t < 0.32 -> sin(2.0 * PI * 659.25 * t) * exp(-7.0 * (t - 0.16))
                        t < 0.56 -> {
                            val tone = sin(2.0 * PI * 783.99 * t) * 0.65 + sin(2.0 * PI * 1046.5 * t) * 0.35
                            tone * exp(-5.0 * (t - 0.32))
                        }
                        else -> 0.0
                    }
                }
                AlarmSoundPreset.RAIL_BELL -> {
                    if (t < 0.65) {
                        val env = exp(-5.5 * t)
                        val strike = sin(2.0 * PI * 987.77 * t) * 0.55 +
                            sin(2.0 * PI * 1975.5 * t) * 0.30 +
                            sin(2.0 * PI * 2963.0 * t) * 0.15
                        strike * env
                    } else 0.0
                }
                AlarmSoundPreset.SIREN -> {
                    val freq = if (cycleFrac < 0.5) {
                        620.0 + 780.0 * (cycleFrac * 2.0)
                    } else {
                        1400.0 - 780.0 * ((cycleFrac - 0.5) * 2.0)
                    }
                    sin(2.0 * PI * freq * t) * 0.85
                }
                AlarmSoundPreset.CUSTOM -> 0.0
            }
            out[i] = (sample * amp).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }
        return out
    }

    private fun tryPlayCustomUri(
        appContext: Context,
        uriString: String,
        durationMs: Long,
        token: Long,
    ): Boolean {
        return runCatching {
            val uri = Uri.parse(uriString)
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val mp = MediaPlayer().apply {
                setAudioAttributes(attrs)
                setDataSource(appContext, uri)
                isLooping = true
                prepare()
                start()
            }
            activeMediaPlayer = mp
            thread(name = "VeloxCustomAlarmWatchdog", isDaemon = true) {
                try {
                    val endAt = System.currentTimeMillis() + durationMs
                    while (activeToken == token && System.currentTimeMillis() < endAt) {
                        Thread.sleep(200L)
                    }
                } catch (_: InterruptedException) {
                    // ignore
                } finally {
                    if (activeToken == token) {
                        runCatching {
                            mp.stop()
                            mp.release()
                        }
                        activeMediaPlayer = null
                        runCatching { activeVibrator?.cancel() }
                        activeVibrator = null
                        _isPlaying.value = false
                    }
                }
            }
            true
        }.getOrDefault(false)
    }

    private fun resolveVibrator(context: Context): Vibrator? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }
    }
}

class StopAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        TicketAlarmPlayer.stopAlarm(context)
    }
}
