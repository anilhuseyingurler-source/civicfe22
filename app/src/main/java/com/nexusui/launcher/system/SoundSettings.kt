package com.nexusui.launcher.system

import android.content.Context
import android.content.Intent
import android.media.audiofx.AudioEffect
import android.net.Uri
import com.nexusui.launcher.launcher.AppEntry

/** The music player's equaliser and search buttons: what to open on this unit. */
object SoundSettings {
    /**
     * Android's equaliser panel when the unit has one; otherwise the head unit's own sound / EQ app, found by its
     * name among the launcher apps. Null when there's neither (the button is hidden).
     */
    fun intent(ctx: Context, apps: List<AppEntry>): Intent? {
        val panel = Intent(AudioEffect.ACTION_DISPLAY_AUDIO_EFFECT_CONTROL_PANEL)
            .putExtra(AudioEffect.EXTRA_AUDIO_SESSION, 0)
            .putExtra(AudioEffect.EXTRA_PACKAGE_NAME, ctx.packageName)
            .putExtra(AudioEffect.EXTRA_CONTENT_TYPE, AudioEffect.CONTENT_TYPE_MUSIC)
        val hasPanel = runCatching { ctx.packageManager.queryIntentActivities(panel, 0).isNotEmpty() }.getOrDefault(false)
        if (hasPanel) return panel
        val app = apps.firstOrNull { isSoundApp(it.label) } ?: return null
        return Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setComponent(app.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    /** A head unit's sound app by its name: "EQ", "Equalizer", "Sound", "Sound settings", "Audio", "DSP"... */
    private val SOUND_APP = Regex("""(?i)^\s*(eq|equali[sz]er|sound|sound settings|sound effects?|audio|audio settings|audio effects?|dsp|car audio)\s*$""")

    fun isSoundApp(label: String): Boolean = SOUND_APP.matches(label) || label.contains("equaliz", true) || label.contains("equalis", true)

    /** Ways to open [pkg] at its search screen, tried in order (Spotify has its own link). */
    fun searchIntents(pkg: String): List<Intent> = buildList {
        if (pkg == "com.spotify.music") add(Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search")).setPackage(pkg))
        add(Intent(android.provider.MediaStore.INTENT_ACTION_MEDIA_SEARCH).setPackage(pkg))
        add(Intent(Intent.ACTION_SEARCH).setPackage(pkg))
    }.map { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
}
