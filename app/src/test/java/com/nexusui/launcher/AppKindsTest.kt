package com.nexusui.launcher

import com.nexusui.launcher.launcher.AppKind
import com.nexusui.launcher.launcher.AppKinds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AppKindsTest {
    @Test fun headUnitAppsByName() {
        assertEquals(AppKind.MUSIC, AppKinds.kind("com.syu.music", "Music", userInstalled = false))
        assertEquals(AppKind.VIDEO, AppKinds.kind("com.syu.video", "Video", false))
        assertEquals(AppKind.PHONE, AppKinds.kind("com.syu.bt", "BT Phone", false))
        assertEquals(AppKind.SETTINGS, AppKinds.kind("com.syu.settings", "Car Settings", false))
        assertEquals(AppKind.FILES, AppKinds.kind("com.android.documentsui", "Files", false))
        assertEquals(AppKind.CAMERA, AppKinds.kind("com.syu.dvr", "DVR", false))
        assertEquals(AppKind.CALENDAR, AppKinds.kind("com.android.calendar", "Calendar", false))
        assertEquals(AppKind.MESSAGES, AppKinds.kind("com.android.mms", "Messaging", false))
    }

    @Test fun byPackageWhenTheNameSaysNothing() {
        assertEquals(AppKind.SETTINGS, AppKinds.kind("com.android.settings", "System", false))
        assertEquals(AppKind.CAMERA, AppKinds.kind("com.android.camera2", "Snap", false))
        assertEquals(AppKind.FILES, AppKinds.kind("com.google.android.documentsui", "Docs", false))
    }

    @Test fun brandedAndInstalledAppsKeepTheirLogos() {
        assertNull(AppKinds.kind("com.spotify.music", "Music", false))
        assertNull(AppKinds.kind("com.google.android.apps.youtube.music", "YouTube Music", false))
        assertNull(AppKinds.kind("com.google.android.calendar", "Calendar", false))
        assertNull(AppKinds.kind("com.example.player", "Music", userInstalled = true))
        assertNull(AppKinds.kind("com.syu.radio", "Radio", false))
    }
}
