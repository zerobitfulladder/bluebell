package dev.bluebell

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.SoundPool
import kotlinx.coroutines.CompletableDeferred
import kotlin.random.Random

const val WASH_MS = 1200L
const val LONG_WASH_MS = 20_000L

interface Player {
    suspend fun ready()
    /** Plays a note and says which of its recordings was used: [take], or either one. */
    fun note(midi: Int, take: Int = Random.nextInt(2)): Int
    /** A short gliding sound that clears the last note from memory. Says which of them it was. */
    fun wash(): Int
    fun longWash()
    fun stop()
    /** Silences other apps. [onLost] is called if something else takes over, such as a call. */
    fun takeFocus(onLost: () -> Unit)
    fun dropFocus()
    fun muted(): Boolean
    /** Where the sound comes out: speaker, wired or bluetooth. */
    fun output(): String
    /** The names of everything sound can come out of, such as a headphone's model. */
    fun devices(): String
    /** Media volume, from 0 to 1. */
    fun volume(): Double
    fun release()
}

private val BLUETOOTH = setOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET,
    AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_HEARING_AID)
private val WIRED = setOf(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_LINE_ANALOG)

@SuppressLint("DiscouragedApi", "InlinedApi")
class PianoPlayer(private val context: Context) : Player {
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
        .build()
    private val manager = context.getSystemService(AudioManager::class.java)
    private val pool = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(attributes).build()
    private val loaded = CompletableDeferred<Unit>()
    private var focus: AudioFocusRequest? = null
    private var long: MediaPlayer? = null
    private var stream = 0

    // Two takes of every note, struck differently, so no single recording can be memorised.
    private val notes: Map<Int, List<Int>>
    private val washes: List<Int>

    init {
        var waiting = (HIGHEST - LOWEST + 1) * 2 + 4
        pool.setOnLoadCompleteListener { _, _, _ -> if (--waiting == 0) loaded.complete(Unit) }
        notes = (LOWEST..HIGHEST).associateWith { m -> listOf(load("piano_${m}_0"), load("piano_${m}_1")) }
        washes = List(4) { load("wash_$it") }
    }

    private fun load(name: String): Int {
        val id = context.resources.getIdentifier(name, "raw", context.packageName)
        check(id != 0) { "Missing sound $name" }
        return pool.load(context, id, 1)
    }

    override suspend fun ready() = loaded.await()

    private fun play(id: Int) {
        pool.stop(stream)
        stream = pool.play(id, 1f, 1f, 1, 0, 1f)
    }

    override fun note(midi: Int, take: Int): Int {
        play(notes.getValue(midi)[take])
        return take
    }

    override fun wash(): Int {
        val i = washes.indices.random(Random)
        play(washes[i])
        return i
    }

    override fun longWash() {
        long?.release()
        long = MediaPlayer.create(context, R.raw.wash_long, attributes, manager.generateAudioSessionId())
            ?.apply { start() }
    }

    override fun stop() {
        pool.stop(stream)
        long?.release()
        long = null
    }

    override fun takeFocus(onLost: () -> Unit) {
        dropFocus()
        focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { if (it < 0) onLost() }
            .build()
            .also { manager.requestAudioFocus(it) }
    }

    override fun dropFocus() {
        focus?.let { manager.abandonAudioFocusRequest(it) }
        focus = null
    }

    override fun muted() = manager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0

    override fun devices() = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        .joinToString("; ") { "${it.productName} (type ${it.type})" }

    override fun volume() = manager.getStreamVolume(AudioManager.STREAM_MUSIC).toDouble() /
        manager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)

    override fun output(): String {
        val types = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }
        return when {
            types.any { it in BLUETOOTH } -> "bluetooth"
            types.any { it in WIRED } -> "wired"
            else -> "speaker"
        }
    }

    override fun release() {
        stop()
        dropFocus()
        pool.release()
    }
}
