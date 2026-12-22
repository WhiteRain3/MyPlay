package net.prototux.aare.dj

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/** The right to be heard, one for both decks. The phone itself lowers the music under a spoken direction. */
interface DjFocus {
    /** Asks for it; [lost] is told when another sound takes it (true: only for a while), [back] when it returns. */
    fun take(lost: (forAWhile: Boolean) -> Unit, back: () -> Unit): Boolean
    fun leave()
}

/** Main thread. */
class PhoneFocus(private val context: Context) : DjFocus {
    private val audio = context.getSystemService(AudioManager::class.java)
    private var request: AudioFocusRequest? = null
    private var unplugged: BroadcastReceiver? = null

    override fun take(lost: (Boolean) -> Unit, back: () -> Unit): Boolean {
        if (request != null) return true
        val r = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN).setAudioAttributes(PhoneOutput.ATTRIBUTES)
            .setOnAudioFocusChangeListener({ change ->
                when (change) {
                    AudioManager.AUDIOFOCUS_GAIN -> back()
                    AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> lost(true)
                    AudioManager.AUDIOFOCUS_LOSS -> { leave(); lost(false) }
                    // AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK: the phone turns the music down and up again by itself.
                }
            }, Handler(Looper.getMainLooper())).build()
        if (audio.requestAudioFocus(r) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return false
        request = r
        // The car's Bluetooth or a cable went away: stop, rather than go on from the phone's speaker.
        unplugged = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { lost(false) }
        }.also { ContextCompat.registerReceiver(context, it, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY), ContextCompat.RECEIVER_NOT_EXPORTED) }
        return true
    }

    override fun leave() {
        request?.let(audio::abandonAudioFocusRequest)
        request = null
        unplugged?.let { runCatching { context.unregisterReceiver(it) } }
        unplugged = null
    }
}
