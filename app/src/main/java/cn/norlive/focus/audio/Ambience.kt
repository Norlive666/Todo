package cn.norlive.focus.audio

import android.content.*
import android.media.*
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import cn.norlive.focus.R
import cn.norlive.focus.data.*

internal fun AudioDeviceInfo?.isHeadset() = when (this?.type) {
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID -> true
    else -> false
}

/** Owned by the foreground service. The player and callbacks live on its main thread. */
class Ambience(private val context: Context) {
    private val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val main = Handler(Looper.getMainLooper())
    private val attrs = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private var player: MediaPlayer? = null
    private var source = ""
    private var privateOnly = false
    private var privateRoute = false
    private var ready = false
    private var level = .2f
    private var gain = 1f
    private var registered = false
    private var hasFocus = false
    private var blocked: Long? = null
    private var session = 0L
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
        .setAudioAttributes(attrs)
        .setOnAudioFocusChangeListener({ change ->
            when (change) {
                AudioManager.AUDIOFOCUS_LOSS -> interrupt()
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> if (ready) player?.pause()
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> { gain = .16f; volume() }
                AudioManager.AUDIOFOCUS_GAIN -> {
                    gain = 1f
                    if (ready) { player?.start(); volume() }
                }
            }
        }, main).build()

    private val unplugged = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = interrupt()
    }

    private fun interrupt() { blocked = session; close() }

    private fun volume() {
        val p = player ?: return
        val v = if (privateOnly && !p.routedDevice.isHeadset()) 0f else level * gain
        p.setVolume(v, v)
    }

    fun sync(state: AppState) {
        val s = state.settings
        if (!state.needsAmbient()) { blocked = null; close(); return }
        session = if (state.timer.isStopwatch) state.timer.runningSince else state.timer.endTimeMillis
        if (blocked == session) return
        level = s.ambientVolume / 100f
        if (source == s.ambient && privateOnly == s.headphonesOnly && player != null) {
            if (ready) volume()
            return
        }
        close()
        source = s.ambient
        privateOnly = s.headphonesOnly
        val id = when (s.ambient) {
            "white" -> R.raw.white
            "brown" -> R.raw.brown
            "waves" -> R.raw.waves
            else -> return
        }
        if (privateOnly && audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).none { it.isHeadset() }) return
        runCatching {
            if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
            hasFocus = true
            ContextCompat.registerReceiver(context, unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED)
            registered = true
            val p = MediaPlayer()
            player = p
            p.setAudioAttributes(attrs)
            context.resources.openRawResourceFd(id).use { fd ->
                requireNotNull(fd)
                p.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            }
            p.isLooping = true
            p.setVolume(0f, 0f)
            p.addOnRoutingChangedListener(AudioRouting.OnRoutingChangedListener { route ->
                if (player === p && ready) {
                    val headset = route.routedDevice.isHeadset()
                    if (!headset && (privateOnly || privateRoute)) interrupt()
                    else { privateRoute = headset; volume() }
                }
            }, main)
            p.setOnErrorListener { _, _, _ -> if (player === p) close(); true }
            p.setOnPreparedListener {
                if (player === p) {
                    ready = true
                    p.start()
                    privateRoute = p.routedDevice.isHeadset()
                    volume()
                }
            }
            p.prepareAsync()
        }.onFailure { close() }
    }

    fun close() {
        ready = false
        privateRoute = false
        gain = 1f
        val previous = player
        player = null
        previous?.release()
        if (registered) runCatching { context.unregisterReceiver(unplugged) }
        if (hasFocus) runCatching { audio.abandonAudioFocusRequest(focus) }
        registered = false
        hasFocus = false
    }
}
