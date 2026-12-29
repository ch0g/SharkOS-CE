package com.sharkhome.launcher.ui.screens

import com.sharkhome.launcher.car.ClusterMargins
import com.sharkhome.launcher.dashcam.DashCamEngine
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class HomeGridTest {

    @Test
    fun rescaleGrid_preservesAllDefaultWidgetsWithoutOverlap() {
        val defaultWidgets = parseGrid(DEFAULT_GRID)
        assertEquals(5, defaultWidgets.size)

        for (target in GridPreset.entries) {
            val rescaled = rescaleGrid(defaultWidgets, GRID_COLS, GRID_ROWS, target.cols, target.rows)
            assertEquals(defaultWidgets.size, rescaled.size, "Expected all widgets preserved for ${target.id}")
            for (i in rescaled.indices) {
                val a = rescaled[i]
                assertTrue(a.fits(target.cols, target.rows), "Widget ${a.type} out of bounds on ${target.id}: $a")
                for (j in i + 1 until rescaled.size) {
                    assertFalse(a.overlaps(rescaled[j]), "Overlap on ${target.id}: $a vs ${rescaled[j]}")
                }
            }
        }
    }

    @Test
    fun rescaleGrid_compactToLargeMaintainsValidNonOverlappingLayout() {
        val compact = listOf(
            WidgetSpec("vehicle", 0, 0, 4, 10),
            WidgetSpec("climate", 4, 0, 6, 5),
            WidgetSpec("shortcuts", 4, 5, 6, 5),
            WidgetSpec("media", 10, 0, 6, 5),
            WidgetSpec("windows", 10, 5, 6, 5),
        )
        val large = rescaleGrid(compact, 16, 10, 8, 6)
        assertEquals(5, large.size)
        for (i in large.indices) {
            assertTrue(large[i].fits(8, 6))
            for (j in i + 1 until large.size) {
                assertFalse(large[i].overlaps(large[j]))
            }
        }
    }

    @Test
    fun switchGridLayout_roundTripThroughEverySizeGivesBackTheOriginal() {
        val original = parseGrid(DEFAULT_GRID)
        var cur = GridPreset.STANDARD
        var widgets = original
        var base: String? = null
        var baseSize: String? = null
        // 12x8 -> 16x10 -> 24x12 -> 8x6 -> 12x8, without editing in between.
        for (next in listOf(GridPreset.COMPACT, GridPreset.FINE, GridPreset.LARGE, GridPreset.STANDARD)) {
            val sw = switchGridLayout(widgets, cur, next, base, baseSize)
            widgets = sw.widgets; base = sw.base; baseSize = sw.baseSize; cur = next
        }
        assertEquals(layoutKey(original), layoutKey(widgets))
    }

    @Test
    fun switchGridLayout_ignoresAStaleMasterCopy() {
        val edited = listOf(WidgetSpec("clock", 0, 0, 4, 4))
        // The master copy says something else (e.g. the layout was changed without updating it).
        val sw = switchGridLayout(edited, GridPreset.STANDARD, GridPreset.STANDARD, DEFAULT_GRID, "12x8")
        assertEquals(layoutKey(edited), layoutKey(sw.widgets))
        assertEquals("12x8", sw.baseSize)
    }

    @Test
    fun gridPreset_cyclesAndFallsBackToStandard() {
        assertEquals(GridPreset.STANDARD, GridPreset.fromId(null))
        assertEquals(GridPreset.STANDARD, GridPreset.fromId("invalid"))
        assertEquals(GridPreset.LARGE, GridPreset.fromId("8x6"))
        assertEquals(GridPreset.COMPACT, GridPreset.next(GridPreset.STANDARD))
        assertEquals(GridPreset.LARGE, GridPreset.next(GridPreset.FINE))
    }

    @Test
    fun dashCam_normalizeStoragePath_sanitizesAndFallsBack() {
        assertEquals(DashCamEngine.DEFAULT_STORAGE_PATH, DashCamEngine.normalizeStoragePath(""))
        assertEquals(DashCamEngine.DEFAULT_STORAGE_PATH, DashCamEngine.normalizeStoragePath("/"))
        assertEquals(DashCamEngine.DEFAULT_STORAGE_PATH, DashCamEngine.normalizeStoragePath("/sdcard/../etc"))
        assertEquals("/sdcard/MyClips", DashCamEngine.normalizeStoragePath("/sdcard/MyClips///"))
        assertEquals("/sdcard/MyClips", DashCamEngine.normalizeStoragePath("MyClips"))
        assertEquals("/storage/USB123/SharkDashCam", DashCamEngine.normalizeStoragePath("/storage/USB123/SharkDashCam/"))
    }

    @Test
    fun clusterMargins_computesUsableAreaAndAspectRatio() {
        val full = ClusterMargins(0, 0, 0, 0)
        assertEquals(1920, full.usableWidth(1920))
        assertEquals(720, full.usableHeight(720))
        assertEquals(1920f / 720f, full.aspectRatio(1920, 720), 0.001f)

        val cropped = ClusterMargins(left = 360, right = 360, top = 40, bottom = 40)
        assertEquals(1200, cropped.usableWidth(1920))
        assertEquals(640, cropped.usableHeight(720))
        assertEquals(1200f / 640f, cropped.aspectRatio(1920, 720), 0.001f)
    }
}
