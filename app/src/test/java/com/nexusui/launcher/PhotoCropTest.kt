package com.nexusui.launcher

import androidx.compose.ui.geometry.Offset
import com.nexusui.launcher.ui.settings.PhotoCropMath
import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoCropTest {
    @Test fun centredLandscapeCropsTheMiddleSquare() {
        // 1000 × 600 into a 300 px square: the short side fits (k = 0.5); the middle 600 × 600 is kept.
        val k = PhotoCropMath.coverScale(1000, 600, 300f)
        assertEquals(0.5f, k, 1e-4f)
        assertEquals(Triple(200, 0, 600), PhotoCropMath.sourceSquare(1000, 600, k, Offset.Zero, 300f))
    }

    @Test fun movingThePhotoRightShowsItsLeftPart() {
        val k = PhotoCropMath.coverScale(1000, 600, 300f)
        val off = PhotoCropMath.clampOffset(Offset(500f, 0f), 1000, 600, k, 300f)
        assertEquals(Offset(100f, 0f), off) // can move at most (500 - 300) / 2
        assertEquals(Triple(0, 0, 600), PhotoCropMath.sourceSquare(1000, 600, k, off, 300f))
    }

    @Test fun zoomingInKeepsASmallerSquare() {
        val k = PhotoCropMath.coverScale(800, 800, 400f) * 2f // k = 1
        assertEquals(Triple(200, 200, 400), PhotoCropMath.sourceSquare(800, 800, k, Offset.Zero, 400f))
    }
}
