package com.sammykins.ptv.voice

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import java.util.Locale
import java.util.UUID

/** Says things in the phone's own voice, and has music go quiet meanwhile. */
class Voice(
    private val context: Context,
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val sound = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK).setAudioAttributes(sound).build()

    /** What to say once the voice has loaded, which takes a moment. */
    private val waiting = mutableListOf<String>()
    private var isReady = false

    /** What the last thing it was given to say is called, until that's over. The voice can still call itself busy as it says so. */
    private var last: String? = null
    private val mouth: TextToSpeech = TextToSpeech(context.applicationContext) { if (it == TextToSpeech.SUCCESS) start() }

    /** Whoever pulls out their headphones doesn't want the rest of it read to everyone. */
    private val unplugged =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) = stop()
        }

    init {
        context.registerReceiver(unplugged, IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY))
    }

    private fun start() {
        // A phone without an Australian voice uses its own.
        if (mouth.isLanguageAvailable(AUSTRALIAN) >= TextToSpeech.LANG_AVAILABLE) mouth.language = AUSTRALIAN
        mouth.setAudioAttributes(sound)
        mouth.setOnUtteranceProgressListener(
            object : UtteranceProgressListener() {
                override fun onStart(id: String) = Unit

                override fun onDone(id: String) = over(id)

                override fun onStop(
                    id: String,
                    interrupted: Boolean,
                ) = over(id)

                @Deprecated("Android still asks for it")
                override fun onError(id: String) = over(id)
            },
        )
        isReady = true
        waiting.forEach(::say)
        waiting.clear()
    }

    /** Says it after whatever it's saying now. Someone on a call hears nothing. */
    fun say(text: String) {
        if (!isReady) {
            waiting += text
            return
        }
        val id = UUID.randomUUID().toString()
        synchronized(focus) {
            if (audio.mode != AudioManager.MODE_NORMAL || audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
            last = id
        }
        if (mouth.speak(text, TextToSpeech.QUEUE_ADD, null, id) != TextToSpeech.SUCCESS) over(id)
    }

    fun stop() {
        waiting.clear()
        mouth.stop()
        over(last)
    }

    fun close() {
        stop()
        mouth.shutdown()
        context.unregisterReceiver(unplugged)
    }

    /** Music gets louder again only once nothing is left to say. Android says so on a thread of its own. */
    private fun over(id: String?) {
        synchronized(focus) {
            if (id == null || id != last) return
            last = null
            audio.abandonAudioFocusRequest(focus)
        }
    }

    private companion object {
        val AUSTRALIAN: Locale = Locale.forLanguageTag("en-AU")
    }
}

/** A voice for as long as something shows. */
@Composable
fun rememberVoice(): Voice {
    val context = LocalContext.current
    val voice = remember { Voice(context) }
    DisposableEffect(voice) { onDispose(voice::close) }
    return voice
}

/** Android can't tell a Bluetooth speaker or a car from headphones unless it's a newer kind of Bluetooth. */
private val HEADPHONES = setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_HEARING_AID)

/** Whether only the rider would hear it. */
val AudioManager.hasHeadphones get() = getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADPHONES }

@Composable
fun rememberHeadphones(): Boolean {
    val context = LocalContext.current
    val audio = remember { context.getSystemService(AudioManager::class.java) }
    var on by remember { mutableStateOf(audio.hasHeadphones) }
    DisposableEffect(audio) {
        val watch =
            object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<AudioDeviceInfo>) {
                    on = audio.hasHeadphones
                }

                override fun onAudioDevicesRemoved(removed: Array<AudioDeviceInfo>) {
                    on = audio.hasHeadphones
                }
            }
        audio.registerAudioDeviceCallback(watch, null)
        onDispose { audio.unregisterAudioDeviceCallback(watch) }
    }
    return on
}
