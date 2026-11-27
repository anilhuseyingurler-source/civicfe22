package com.nexusui.launcher.launcher

/** Generic app types drawn with Tesla-style icons (the kit's phone, messages, calendar, dashcam, music, theater...). */
enum class AppKind { PHONE, MESSAGES, CALENDAR, CAMERA, MUSIC, VIDEO, SETTINGS, FILES }

/**
 * Which apps get a Tesla-style icon: the unit's own (firmware) apps of a generic type, found by name. Branded apps
 * keep their real logos: anything the user installed, and Google's, Spotify's, YouTube's and the like even when
 * they come with the firmware. Pure, unit tested.
 */
object AppKinds {
    private val BRANDED_PREFIXES = listOf("com.google.", "com.spotify.", "com.facebook.", "com.whatsapp", "com.waze", "com.netflix.", "com.amazon.", "com.microsoft.", "org.telegram.", "com.viber.", "com.zhiliaoapp.", "com.android.chrome", "com.android.vending")
    /** Google's file manager is the plain system one on many units: still generic. */
    private val GENERIC_EXCEPTIONS = setOf("com.google.android.documentsui")

    private fun rx(p: String) = Regex(p, RegexOption.IGNORE_CASE)
    private val RULES: List<Pair<AppKind, Regex>> = listOf(
        AppKind.SETTINGS to rx("""^(settings|car settings|system settings|vehicle settings|setting)$"""),
        AppKind.FILES to rx("""^(files?|file manager|file explorer|explorer|documents|my files)$"""),
        AppKind.MESSAGES to rx("""^(messages?|messaging|sms|mms|text messages)$"""),
        AppKind.PHONE to rx("""^(phone|dialer|dial|calls?|bt ?phone|bluetooth ?phone|bluetooth ?call|hands-?free|contacts? ?& ?phone)$"""),
        AppKind.CALENDAR to rx("""^(calendar|agenda)$"""),
        AppKind.CAMERA to rx("""^(camera|dvr|dash ?cam|dashcam|car ?dvr|driving recorder|recorder)$"""),
        AppKind.MUSIC to rx("""^(music|music player|local music|usb music|audio|audio player|media|media player|player)$"""),
        AppKind.VIDEO to rx("""^(video|videos|video player|movie|movies|theater|theatre|usb video|local video)$"""),
    )
    /** Package names that say the type when the name doesn't. */
    private val PACKAGE_HINTS: List<Pair<AppKind, Regex>> = listOf(
        AppKind.SETTINGS to rx("""^com\.android\.settings$"""),
        AppKind.FILES to rx("""(documentsui|filemanager|fileexplorer)"""),
        AppKind.MESSAGES to rx("""(\.mms$|\.messaging$)"""),
        AppKind.PHONE to rx("""(\.dialer$|\.bt\.phone|\.btphone)"""),
        AppKind.CALENDAR to rx("""\.calendar$"""),
        AppKind.CAMERA to rx("""(\.camera2?$|\.dvr$)"""),
    )

    fun kind(packageName: String, label: String, userInstalled: Boolean): AppKind? {
        if (userInstalled) return null
        if (packageName !in GENERIC_EXCEPTIONS && BRANDED_PREFIXES.any { packageName.startsWith(it) }) return null
        val name = label.trim()
        RULES.firstOrNull { it.second.matches(name) }?.let { return it.first }
        return PACKAGE_HINTS.firstOrNull { it.second.containsMatchIn(packageName) }?.first
    }

    fun of(app: AppEntry): AppKind? = kind(app.packageName, app.label, app.removable)
}
