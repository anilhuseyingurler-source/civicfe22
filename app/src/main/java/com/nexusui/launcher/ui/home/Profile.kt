package com.nexusui.launcher.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.nexusui.launcher.data.Settings
import com.nexusui.launcher.ui.components.TIcons
import com.nexusui.launcher.ui.theme.T

/** The profile shown in the status bar: a name set in Settings, else the Google account's (before the "@"). Pure, unit tested. */
object Profile {
    fun displayName(name: String, account: String): String? =
        name.trim().ifBlank { null } ?: account.substringBefore('@').trim().ifBlank { null }

    /** The letter in the round avatar when there's no photo. */
    fun initial(name: String, account: String): String? = displayName(name, account)?.firstOrNull { it.isLetterOrDigit() }?.uppercase()

    fun displayName(s: Settings): String? = displayName(s.profileName, s.profileAccount)
}

/** Round avatar: the profile photo, else the initial on blue, else a person outline. */
@Composable
fun ProfileAvatar(s: Settings, size: Dp, modifier: Modifier = Modifier) {
    val initial = Profile.initial(s.profileName, s.profileAccount)
    Box(
        modifier.size(size).clip(CircleShape).background(if (initial != null) com.nexusui.launcher.ui.theme.Tesla.Blue else Color.Transparent),
        contentAlignment = Alignment.Center,
    ) {
        when {
            s.profilePhoto.isNotBlank() && !LocalInspectionMode.current ->
                AsyncImage(s.profilePhoto, "Profile photo", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            initial != null -> Text(initial, color = Color.White, fontSize = (size.value * 0.48f).sp, fontWeight = FontWeight.SemiBold)
            else -> Icon(TIcons.Person, "Profile", tint = T.colors.text, modifier = Modifier.size(size * 0.9f))
        }
    }
}
