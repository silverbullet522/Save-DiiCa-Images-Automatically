package io.github.silverbullet522.diica.ui

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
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
import io.github.silverbullet522.diica.data.Item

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
internal class DrawAudio(context: Context) {
    private val pool = runCatching {
        SoundPool.Builder().setMaxStreams(6).setAudioAttributes(AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
            .build()
    }.getOrNull()
    private val ids = mutableMapOf<String, Int>()
    private val streams = IntArray(6)
    private var slot = 0
    var active = false

    init {
        pool?.let { samples ->
            for (name in listOf("deal", "n", "r", "sr", "ur", "limited", "complete")) {
                runCatching {
                    context.assets.openFd("$name.wav").use { ids[name] = samples.load(it, 1) }
                }
            }
        }
    }

    fun play(name: String, volume: Float = 0.64f) {
        if (!active) return
        val id = ids[name] ?: return
        val stream = pool?.play(id, volume, volume, 1, 0, 1f) ?: return
        streams[slot] = stream
        slot = (slot + 1) % streams.size
    }

    fun stop() {
        streams.filter { it > 0 }.forEach { pool?.stop(it) }
        streams.fill(0)
    }

    fun close() {
        active = false
        pool?.release()
    }
}

@Composable
internal fun rememberDrawAudio(): DrawAudio {
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val audio = remember(context, owner) { DrawAudio(context) }
    val prefs = LocalGalleryPreferences.current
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

internal fun soundName(item: Item) = (rarityStyle(item.rarity) ?: RarityStyle.Normal).code.lowercase()

/** Drive sounds from the visual reveal clock. Catch up to a slow frame with one cue, never a queue. */
internal fun revealedCount(cards: List<Item>, progress: Float): Int =
    cards.indices.count { progress >= revealStart(it, cards.size == 1) + revealDuration(cards.size == 1) / 2f }
