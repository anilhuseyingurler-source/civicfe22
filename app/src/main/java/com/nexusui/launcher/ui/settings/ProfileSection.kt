package com.nexusui.launcher.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.nexusui.launcher.ui.components.ButtonKind
import com.nexusui.launcher.ui.components.PillButton
import com.nexusui.launcher.ui.home.HomeActions
import com.nexusui.launcher.ui.home.HomeUiState
import com.nexusui.launcher.ui.home.Profile
import com.nexusui.launcher.ui.home.ProfileAvatar
import com.nexusui.launcher.ui.theme.T
import com.nexusui.launcher.ui.theme.TShapes
import com.nexusui.launcher.ui.theme.TType

/**
 * Settings → Profile: the person in the status bar. A Google account picked once (its name before the "@"), or no
 * account at all: a name and a photo set here instead (they also override the account's).
 */
@Composable
internal fun ProfileSection(state: HomeUiState, a: HomeActions) {
    val s = state.settings
    Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        ProfileAvatar(s, 64.dp)
        Spacer(Modifier.width(16.dp))
        Column {
            Text(Profile.displayName(s) ?: "No profile yet", style = TType.title, color = T.colors.text)
            Text(s.profileAccount.ifBlank { "No Google account" }, style = TType.label, color = T.colors.muted)
        }
    }
    Divider()
    SettingRow(
        "Google account",
        if (s.profileAccount.isBlank()) "Pick one of this unit's Google accounts once. Only its address is shared with NexusUI."
        else s.profileAccount,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.profileAccount.isNotBlank()) PillButton("Remove", onClick = a::clearGoogleAccount)
            PillButton(if (s.profileAccount.isBlank()) "Choose account" else "Change", kind = if (s.profileAccount.isBlank()) ButtonKind.PRIMARY else ButtonKind.SECONDARY, onClick = a::pickGoogleAccount)
        }
    }
    Divider()
    SettingRow("Name", "Shown in the status bar. Leave empty to use the account's.") {
        NameField(s.profileName, s.profileAccount.substringBefore('@'), a::setProfileName)
    }
    Divider()
    SettingRow("Photo", if (s.profilePhoto.isBlank()) "Without a photo, the first letter of the name shows" else "From this unit's pictures") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (s.profilePhoto.isNotBlank()) PillButton("Remove", onClick = a::clearProfilePhoto)
            PillButton("Choose photo", onClick = a::pickProfilePhoto)
        }
    }
}

/** The name box, saved on Done or with the Save button beside it. */
@Composable
private fun NameField(value: String, hint: String, onSave: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    val focus = LocalFocusManager.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(200.dp).height(42.dp).clip(TShapes.inner).background(T.colors.card).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
            if (text.isEmpty()) Text(hint.ifBlank { "Your name" }, style = TType.body, color = T.colors.muted)
            BasicTextField(
                text, { text = it.take(24) }, singleLine = true, textStyle = TType.body.copy(color = T.colors.text),
                cursorBrush = SolidColor(T.colors.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onSave(text); focus.clearFocus() }),
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (text != value) { Spacer(Modifier.width(8.dp)); PillButton("Save", kind = ButtonKind.PRIMARY, onClick = { onSave(text); focus.clearFocus() }) }
    }
}
