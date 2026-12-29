package com.sharkhome.launcher.companion

import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.service.wallpaper.WallpaperService
import android.util.Log
import android.view.SurfaceHolder
import java.io.File
import java.util.Collections
import java.util.WeakHashMap

/**
 * Draws the picture sent from a phone as the system wallpaper. A live wallpaper, because BYD's security policy refuses a
 * normal app that hands Android a wallpaper file. Drawn once per change, so it costs nothing while it shows.
 */
class PictureWallpaper : WallpaperService() {
    override fun onCreateEngine(): Engine = PictureEngine()

    private inner class PictureEngine : Engine() {
        override fun onCreate(holder: SurfaceHolder) { super.onCreate(holder); engines[this] = true }
        override fun onDestroy() { engines.remove(this); super.onDestroy() }
        override fun onSurfaceRedrawNeeded(holder: SurfaceHolder) = draw()
        override fun onSurfaceChanged(holder: SurfaceHolder, format: Int, w: Int, h: Int) = draw()

        fun draw() {
            val b = BitmapFactory.decodeFile(File(filesDir, FILE).path)
            val c = try { surfaceHolder.lockCanvas() } catch (e: RuntimeException) { null }
            if (c != null) try {
                c.drawColor(Color.BLACK)
                if (b != null) {
                    val s = maxOf(c.width.toFloat() / b.width, c.height.toFloat() / b.height)
                    c.drawBitmap(b, Matrix().apply { setScale(s, s); postTranslate((c.width - b.width * s) / 2, (c.height - b.height * s) / 2) }, Paint(Paint.FILTER_BITMAP_FLAG))
                }
            } finally { surfaceHolder.unlockCanvasAndPost(c) } else Log.e("SharkPhone", "wallpaper surface not ready")
            b?.recycle()
        }
    }

    companion object {
        const val FILE = "wallpaper.jpg"
        private val engines: MutableMap<Engine, Boolean> = Collections.synchronizedMap(WeakHashMap())
        /** Call on the main thread after the picture changed. */
        fun redraw() = synchronized(engines) { engines.keys.toList() }.forEach { (it as? PictureEngine)?.draw() }
    }
}
