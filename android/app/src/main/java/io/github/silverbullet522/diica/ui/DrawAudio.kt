package io.github.silverbullet522.diica.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.SystemClock
import androidx.compose.material.icons.materialIcon
import androidx.compose.material.icons.materialPath
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner

private val speaker = materialIcon(name = "Speaker") {
    materialPath {
        moveTo(3f, 9f); lineTo(7f, 9f); lineTo(12f, 4f); lineTo(12f, 20f); lineTo(7f, 15f); lineTo(3f, 15f); close()
        moveTo(14f, 8f); curveTo(17.5f, 10f, 17.5f, 14f, 14f, 16f); close()
        moveTo(16f, 4f); curveTo(24f, 7f, 24f, 17f, 16f, 20f)
        lineTo(15.3f, 18f); curveTo(21.5f, 15.7f, 21.5f, 8.3f, 15.3f, 6f); close()
    }
}
private val mutedSpeaker = materialIcon(name = "MutedSpeaker") {
    materialPath {
        moveTo(3f, 9f); lineTo(7f, 9f); lineTo(12f, 4f); lineTo(12f, 20f); lineTo(7f, 15f); lineTo(3f, 15f); close()
        moveTo(14f, 10f); lineTo(15.5f, 8.5f); lineTo(18f, 11f); lineTo(20.5f, 8.5f)
        lineTo(22f, 10f); lineTo(19.5f, 12.5f); lineTo(22f, 15f); lineTo(20.5f, 16.5f)
        lineTo(18f, 14f); lineTo(15.5f, 16.5f); lineTo(14f, 15f); lineTo(16.5f, 12.5f); close()
    }
}

@Composable
internal fun DrawSoundToggle(tint: Color = MaterialTheme.colorScheme.primary) {
    val prefs = LocalGalleryPreferences.current
    IconButton(onClick = prefs::toggleSound) {
        Icon(if (prefs.soundOn) speaker else mutedSpeaker,
            if (prefs.soundOn) "关闭抽卡音效" else "开启抽卡音效", tint = tint)
    }
}

/** Samples are short and decoded asynchronously. Losing audio must never interrupt a pull. */
internal class DrawAudio(context: Context, private val enabled: () -> Boolean) {
    private val pool = runCatching {
        SoundPool.Builder().setMaxStreams(6).setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .build()
    }.getOrNull()
    private val ids = mutableMapOf<String, Int>()
    private val ready = mutableSetOf<Int>()
    // A quiet tap may end while an earlier two-second impact is still sounding.
    // Keep every handle for this round so stopping doesn't miss an older tail.
    private val streams = mutableListOf<Int>()
    private var pending: DrawCue? = null
    private var deadline = 0L
    var active = false

    init {
        pool?.let { samples ->
            samples.setOnLoadCompleteListener { _, id, status ->
                if (status == 0) {
                    ready += id
                    val cue = pending
                    if (cue != null && ids[cue.sample] == id && SystemClock.uptimeMillis() <= deadline) play(cue)
                }
            }
            for (name in listOf("deal", "charge", "n", "r", "spark", "sr", "ur", "limited", "complete")) {
                runCatching {
                    context.assets.openFd("$name.wav").use { ids[name] = samples.load(it, 1) }
                }
            }
        }
    }

    fun play(cue: DrawCue) {
        if (!active || !enabled()) return
        val id = ids[cue.sample]?.takeIf { it > 0 } ?: return
        pending = null
        if (id !in ready) {
            // A quick first tap can beat SoundPool's asynchronous decode. Accept only a fresh cue.
            pending = cue
            deadline = SystemClock.uptimeMillis() + if (cue.sample == "charge") 45L else 180L
            return
        }
        val stream = pool?.play(id, cue.gain, cue.gain, cue.priority, 0, cue.rate) ?: return
        if (stream > 0) streams += stream
    }

    fun stop() {
        pending = null
        streams.forEach { pool?.stop(it) }
        streams.clear()
    }

    fun close() {
        active = false
        stop()
        pool?.setOnLoadCompleteListener(null)
        pool?.release()
    }
}

@Composable
internal fun rememberDrawAudio(): DrawAudio {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val prefs = LocalGalleryPreferences.current
    val audio = remember(context, owner, prefs) { DrawAudio(context) { prefs.soundOn } }
    DisposableEffect(audio) {
        val observer = LifecycleEventObserver { _, _ ->
            audio.active = owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (!audio.active) audio.stop()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer); audio.close() }
    }
    LaunchedEffect(prefs.soundOn) { if (!prefs.soundOn) audio.stop() }
    return audio
}
