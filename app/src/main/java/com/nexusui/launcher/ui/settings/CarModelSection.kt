package com.nexusui.launcher.ui.settings

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nexusui.launcher.car.CarCatalog
import com.nexusui.launcher.car.CarModel
import com.nexusui.launcher.ui.components.ButtonKind
import com.nexusui.launcher.ui.components.PillButton
import com.nexusui.launcher.ui.home.HomeActions
import com.nexusui.launcher.ui.home.HomeUiState
import com.nexusui.launcher.ui.theme.T
import com.nexusui.launcher.ui.theme.TShapes
import com.nexusui.launcher.ui.theme.TType
import com.nexusui.launcher.ui.theme.Tesla
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Settings → Car → Car Models: a catalog of cards, each with the car's photo (a raised 3/4 front view): the
 * built-in Tesla Model 3 and the cars in the repository's "cars" release. A car is downloaded once (then it works offline),
 * used, updated or deleted; the one showing has a blue outline and says In use.
 */
@Composable
internal fun CarModelList(state: HomeUiState, a: HomeActions, pictures: Boolean = false) {
    val cm = state.carModels
    // The release's list, fetched when the section first opens.
    LaunchedEffect(Unit) { if (cm.available == null) a.refreshCarModels() }
    SmallTitle("Car Models")
    if (pictures) { PictureCarList(state, a); return }
    val shown = CarCatalog.shown(state.settings.carModel, cm.installed)
    val installedIds = cm.installed.map { it.id }.toSet()
    // The built-in car, then downloaded ones, then those still to download. Two cards a row.
    val cars = listOf(CarCatalog.BUILT_IN) + cm.installed + cm.available.orEmpty().filter { it.id !in installedIds }
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (row in cars.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (m in row) {
                // A newer build of a downloaded car (another checksum in the list): offered as an update.
                val update = cm.available?.firstOrNull { it.id == m.id && it.sha256 != m.sha256 && m.id in installedIds }
                CarCard(
                    m, shown = m.id == shown.id, installed = m.builtIn || m.id in installedIds, update, cm.downloading[m.id], cm.failed[m.id],
                    cm.photos[m.id], a, Modifier.weight(1f),
                )
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    when {
        cm.loading -> Text("Looking for more cars…", style = TType.label, color = T.colors.muted, modifier = Modifier.padding(top = 8.dp))
        cm.error != null -> SettingRow("More cars", cm.error) { PillButton("Try again", onClick = a::refreshCarModels) }
        cm.available?.none { it.id !in installedIds } == true ->
            Text("No more cars to download yet", style = TType.label, color = T.colors.muted, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun CarCard(
    m: CarModel, shown: Boolean, installed: Boolean, update: CarModel?, progress: Float?, failed: String?, photoPath: String?,
    a: HomeActions, modifier: Modifier,
) {
    val size = "%.1f MB".format((update ?: m).bytes / 1_048_576.0)
    val status = when {
        progress != null -> "Downloading ${(progress * 100).toInt()}%"
        failed != null -> "Download failed: $failed"
        shown -> "In use"
        m.builtIn -> "Built in"
        update != null -> "Update available · $size"
        installed -> "Downloaded · $size"
        else -> "$size download"
    }
    Column(
        modifier.clip(TShapes.surface).background(T.colors.card)
            .then(if (shown) Modifier.border(2.dp, Tesla.Blue, TShapes.surface) else Modifier)
            .padding(12.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentAlignment = Alignment.Center) {
            val photo = carPhoto(m, photoPath)
            if (photo != null) Image(photo, m.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
            else Text(m.name, style = TType.label, color = T.colors.muted)
        }
        Text(m.name, style = TType.button, color = T.colors.text, modifier = Modifier.padding(top = 8.dp))
        Text(status, style = TType.label, color = if (shown) Tesla.Blue else T.colors.muted, maxLines = 2)
        // The download's progress, as a thin bar.
        if (progress != null) Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(4.dp).clip(TShapes.button).background(T.colors.divider)) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(progress.coerceIn(0f, 1f)).background(Tesla.Blue))
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val b = Modifier.weight(1f)
            when {
                progress != null -> PillButton("Cancel", b, height = 36.dp) { a.cancelCarModel(m.id) }
                !installed -> PillButton(if (failed != null) "Try again" else "Download", b, kind = ButtonKind.PRIMARY, height = 36.dp) { a.downloadCarModel(m) }
                else -> {
                    if (!m.builtIn) PillButton("Delete", b, height = 36.dp) { a.deleteCarModel(m.id) }
                    if (update != null) PillButton("Update", b, kind = ButtonKind.PRIMARY, height = 36.dp) { a.downloadCarModel(update) }
                    else if (!shown) PillButton("Use", b, kind = ButtonKind.PRIMARY, height = 36.dp) { a.setCarModel(m.id) }
                    // The built-in car in use: no buttons, but the card keeps the others' height.
                    else if (m.builtIn) Spacer(Modifier.height(36.dp))
                }
            }
        }
    }
}

/**
 * The catalog where the car shows as pictures ([com.nexusui.launcher.ui.home.CarPictureLayer]): every car that has
 * pictures, without downloading its 3D model. Using one downloads its pictures in the chosen paint.
 */
@Composable
private fun PictureCarList(state: HomeUiState, a: HomeActions) {
    val cm = state.carModels
    val paint = state.settings.carPaint
    val cars = (listOf(CarCatalog.BUILT_IN) + cm.available.orEmpty()).filter { it.id in cm.pictures }.ifEmpty { listOf(CarCatalog.BUILT_IN) }
    val shownId = state.settings.carModel?.takeIf { id -> cars.any { it.id == id } } ?: CarCatalog.BUILT_IN_ID
    Column(Modifier.padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        for (row in cars.chunked(2)) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (m in row) {
                val tag = "${m.id}/${paint.name}"
                val mb = cm.pictures[m.id]?.let { set -> com.nexusui.launcher.car.CarPictures.entriesOf(set, paint).sumOf { it.bytes } / 1_048_576.0 }
                val shown = m.id == shownId
                val status = when {
                    tag in cm.picturesLoading -> "Downloading pictures…"
                    shown && tag in cm.picturesHere -> "In use"
                    shown -> "In use · pictures not downloaded yet"
                    tag in cm.picturesHere -> "Downloaded"
                    mb != null -> "%.1f MB download (${paint.label})".format(mb)
                    else -> "No pictures yet"
                }
                Column(
                    Modifier.weight(1f).clip(TShapes.surface).background(T.colors.card)
                        .then(if (shown) Modifier.border(2.dp, Tesla.Blue, TShapes.surface) else Modifier)
                        .padding(12.dp),
                ) {
                    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f), contentAlignment = Alignment.Center) {
                        val photo = carPhoto(m, cm.photos[m.id])
                        if (photo != null) Image(photo, m.name, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
                        else Text(m.name, style = TType.label, color = T.colors.muted)
                    }
                    Text(m.name, style = TType.button, color = T.colors.text, modifier = Modifier.padding(top = 8.dp))
                    Text(status, style = TType.label, color = if (shown) Tesla.Blue else T.colors.muted, maxLines = 2)
                    Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                        if (!shown) PillButton("Use", Modifier.weight(1f), kind = ButtonKind.PRIMARY, height = 36.dp) { a.setCarModel(m.id); a.fetchCarPictures(m.id, paint) }
                        else Spacer(Modifier.height(36.dp))
                    }
                }
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
    }
    when {
        cm.loading -> Text("Looking for more cars…", style = TType.label, color = T.colors.muted, modifier = Modifier.padding(top = 8.dp))
        cm.error != null -> SettingRow("More cars", cm.error) { PillButton("Try again", onClick = a::refreshCarModels) }
    }
}

/** The car's catalog photo: the built-in one from the app, a downloadable one from the file fetched with the list. */
@Composable
private fun carPhoto(m: CarModel, path: String?): ImageBitmap? {
    val ctx = LocalContext.current
    val photo by produceState<ImageBitmap?>(null, m.id, m.photo, path) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                when {
                    m.builtIn -> m.photo?.let { p -> ctx.assets.open(p).use { BitmapFactory.decodeStream(it) } }
                    path != null -> BitmapFactory.decodeFile(path)
                    else -> null
                }?.asImageBitmap()
            }.getOrNull()
        }
    }
    return photo
}
