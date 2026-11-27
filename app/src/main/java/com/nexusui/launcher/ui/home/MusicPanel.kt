package com.nexusui.launcher.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import com.nexusui.launcher.ui.components.TIcons
import coil.compose.AsyncImage
import com.nexusui.launcher.notify.MediaInfo
import com.nexusui.launcher.notify.QueueEntry
import com.nexusui.launcher.ui.components.IconButtonT
import com.nexusui.launcher.ui.components.pressable
import com.nexusui.launcher.ui.theme.T
import com.nexusui.launcher.ui.theme.TShapes
import com.nexusui.launcher.ui.theme.TType
import com.nexusui.launcher.ui.components.blockTouches

/** What "Up next" shows: the playing song (if it's in the queue) followed by the rest. Pure, unit tested. */
object UpNext {
    fun rows(queue: List<QueueEntry>, activeId: Long): List<QueueEntry> {
        val i = queue.indexOfFirst { it.id == activeId }
        return if (i < 0) queue else queue.drop(i)
    }

    /** Songs still to come after the current one. */
    fun remaining(queue: List<QueueEntry>, activeId: Long): Int {
        val i = queue.indexOfFirst { it.id == activeId }
        return if (i < 0) queue.size else queue.size - i - 1
    }
}

/**
 * The music player over the map: a header ("Music", the source, equaliser, open the app, close); on the left the
 * artwork, song and artist, the seek line with its times and shuffle / previous / play / next / repeat; on the right
 * the app's queue ("Up next"). Swipe it down by its handle to close it.
 */
@Composable
fun MusicPanel(state: HomeUiState, actions: HomeActions, onClose: () -> Unit, modifier: Modifier = Modifier) {
    val live = state.media != null
    val m = state.media ?: state.lastMedia
    val rows = state.media?.let { UpNext.rows(it.queue, it.activeQueueId) }.orEmpty()
    val appLabel = m?.let { mi -> state.apps.firstOrNull { it.packageName == mi.packageName }?.label }
    val swipe = com.nexusui.launcher.ui.components.rememberSwipeToClose(onClose)
    val sheet = if (T.colors.isDark) com.nexusui.launcher.ui.theme.Tesla.N0 else T.colors.panel
    Column(
        swipe.modifier.then(modifier).clip(androidx.compose.foundation.shape.RoundedCornerShape(6.dp)).background(sheet).blockTouches()
            .padding(start = 16.dp, end = 12.dp, bottom = 16.dp),
    ) {
        swipe.Handle(T.colors.muted.copy(alpha = 0.5f))
        // header
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Music", style = TType.title, color = T.colors.text)
            Spacer(Modifier.width(8.dp))
            Text(state.musicSubtitle(appLabel)?.ifBlank { null } ?: appLabel ?: "", style = TType.label, color = T.colors.muted,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (state.equalizerAvailable) IconButtonT(TIcons.Sliders, "Equaliser", size = 40.dp, iconSize = 22.dp, tint = T.colors.muted, onClick = actions::openEqualizer)
            if (m != null) com.nexusui.launcher.ui.components.PillButton(
                "Open " + (appLabel ?: "app"), icon = Icons.AutoMirrored.Rounded.OpenInNew, height = 36.dp, onClick = actions::openMediaApp,
            )
            Spacer(Modifier.width(8.dp))
            IconButtonT(Icons.Rounded.Close, "Close", size = 40.dp, iconSize = 22.dp, onClick = onClose)
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.weight(1f).fillMaxWidth()) {
            NowPlaying(m, actions, live, state.resumingMedia, Modifier.weight(0.42f).fillMaxHeight())
            Spacer(Modifier.width(24.dp))
            Box(Modifier.weight(0.58f).fillMaxHeight()) {
                if (rows.isNotEmpty()) QueueList(m!!, rows, actions, Modifier.fillMaxSize())
                else Text(
                    if (m == null) "Start music in any app" else "${appLabel ?: "This app"} doesn't share its queue",
                    style = TType.label, color = T.colors.muted, modifier = Modifier.align(Alignment.Center),
                )
            }
        }
    }
}

/** The left column: artwork, song and artist, the seek line with its times, and the controls. */
@Composable
private fun NowPlaying(m: MediaInfo?, actions: HomeActions, live: Boolean, resuming: Boolean, modifier: Modifier) {
    val ink = T.colors.text
    val soft = T.colors.muted
    Column(modifier) {
        // The artwork as big as the column allows, square, leaving room for the text and controls below.
        BoxWithConstraints(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.TopCenter) {
            val side = minOf(maxWidth, maxHeight)
            AlbumArt(m, Modifier.size(side).clip(androidx.compose.foundation.shape.RoundedCornerShape(8.dp)))
        }
        Spacer(Modifier.height(12.dp))
        Text(m?.title?.ifBlank { null } ?: "Not playing", style = TType.title.copy(fontSize = 20.sp), color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
        Text(m?.artist?.ifBlank { null } ?: "", style = TType.body, color = soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.height(8.dp))
        SeekLine(m, actions, live, ink, soft)
        val pos = if (LocalInspectionMode.current) m?.positionMs ?: 0 else livePosition(m)
        val dur = (m?.durationMs ?: 0).coerceAtLeast(0)
        Row(Modifier.fillMaxWidth()) {
            Text(if (m != null && dur > 0) fmt(pos.coerceIn(0, dur)) else "", style = TType.caption, color = soft)
            Spacer(Modifier.weight(1f))
            Text(if (dur > 0) fmt(dur) else "", style = TType.caption, color = soft)
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            m?.shuffleOn?.let { on ->
                IconButtonT(Icons.Rounded.Shuffle, if (on) "Shuffle on" else "Shuffle off", size = 40.dp, iconSize = 20.dp,
                    tint = if (on) T.colors.accent else soft, onClick = actions::toggleShuffle)
            }
            IconButtonT(TIcons.Previous, "Previous", size = 44.dp, iconSize = 24.dp, tint = ink, enabled = live) { actions.previous() }
            // Play / pause in a round button, as in the music bar.
            Box(
                Modifier.size(52.dp).clip(androidx.compose.foundation.shape.CircleShape).background(T.colors.card)
                    .pressable(enabled = m != null && !resuming) { actions.playPause() },
                contentAlignment = Alignment.Center,
            ) { Icon(if (m?.isPlaying == true) TIcons.Pause else TIcons.Play, "Play/Pause", tint = ink, modifier = Modifier.size(26.dp)) }
            IconButtonT(TIcons.Next, "Next", size = 44.dp, iconSize = 24.dp, tint = ink, enabled = live) { actions.next() }
            m?.repeatMode?.let { mode ->
                IconButtonT(if (mode == 1) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    when (mode) { 1 -> "Repeat one"; 2 -> "Repeat all"; else -> "Repeat off" }, size = 40.dp, iconSize = 20.dp,
                    tint = if (mode != 0) T.colors.accent else soft, onClick = actions::cycleRepeat)
            }
        }
    }
}

/** The kit's seek line: a hairline across the card with a dot at the position. Tap or drag it to seek. */
@Composable
private fun SeekLine(m: MediaInfo?, actions: HomeActions, live: Boolean, ink: androidx.compose.ui.graphics.Color, soft: androidx.compose.ui.graphics.Color) {
    val pos = if (LocalInspectionMode.current) m?.positionMs ?: 0 else livePosition(m)
    val dur = (m?.durationMs ?: 0).coerceAtLeast(0)
    val canSeek = live && dur > 0
    var dragging by remember { mutableStateOf<Float?>(null) }
    val frac = dragging ?: if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f
    val seek = androidx.compose.runtime.rememberUpdatedState { f: Float -> actions.seekTo((f.coerceIn(0f, 1f) * dur).toLong()) }
    androidx.compose.foundation.Canvas(
        Modifier.fillMaxWidth().height(14.dp)
            .then(if (!canSeek) Modifier else Modifier
                .pointerInput(dur) { detectTapGestures { seek.value(it.x / size.width) } }
                .pointerInput(dur) {
                    detectHorizontalDragGestures(
                        onDragStart = { dragging = (it.x / size.width).coerceIn(0f, 1f) },
                        onDragEnd = { dragging?.let { seek.value(it) }; dragging = null },
                        onDragCancel = { dragging = null },
                    ) { change, _ -> dragging = (change.position.x / size.width).coerceIn(0f, 1f) }
                }),
    ) {
        val y = size.height / 2
        val w = 1.5.dp.toPx()
        drawLine(soft.copy(alpha = 0.45f), androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), w)
        val x = size.width * frac
        drawLine(ink, androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(x, y), w)
        if (m != null && dur > 0) drawCircle(ink, 4.dp.toPx(), androidx.compose.ui.geometry.Offset(x, y))
    }
}

@Composable
internal fun QueueList(m: MediaInfo, rows: List<QueueEntry>, actions: HomeActions, modifier: Modifier, compact: Boolean = false) {
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Up next", style = TType.button, color = T.colors.text)
            Spacer(Modifier.weight(1f))
            val n = UpNext.remaining(m.queue, m.activeQueueId)
            Text(if (n == 1) "1 song" else "$n songs", style = TType.caption, color = T.colors.muted)
        }
        LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(rows, key = { it.id }) { q ->
                val current = q.id == m.activeQueueId
                Row(
                    Modifier.fillMaxWidth().clip(TShapes.card)
                        .background(if (current) T.colors.card else androidx.compose.ui.graphics.Color.Transparent)
                        .then(if (current) Modifier else Modifier.pressable { actions.playQueueItem(q.id) })
                        .padding(horizontal = 8.dp, vertical = if (compact) 4.dp else 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    QueueArt(q, Modifier.size(if (compact) 32.dp else 44.dp).clip(TShapes.inner))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(q.title, style = TType.body, color = T.colors.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (q.subtitle.isNotBlank()) Text(q.subtitle, style = TType.caption, color = T.colors.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.width(8.dp))
                    when {
                        current -> Icon(Icons.Rounded.MusicNote, "Playing", tint = T.colors.text, modifier = Modifier.size(18.dp))
                        q.durationMs != null -> Text(fmt(q.durationMs), style = TType.caption, color = T.colors.muted)
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueArt(q: QueueEntry, modifier: Modifier) {
    Box(modifier.background(T.colors.card), contentAlignment = Alignment.Center) {
        when {
            q.art != null -> Image(q.art.asImageBitmap(), null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            q.artUri != null && !LocalInspectionMode.current -> AsyncImage(q.artUri, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            else -> Icon(Icons.Rounded.MusicNote, null, tint = T.colors.muted, modifier = Modifier.size(18.dp))
        }
    }
}

internal fun fmt(ms: Long): String {
    val s = ms / 1000
    return "%d:%02d".format(s / 60, s % 60)
}
