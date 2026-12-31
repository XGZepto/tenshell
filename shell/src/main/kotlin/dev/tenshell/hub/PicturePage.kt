package dev.tenshell.hub

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import dev.tenshell.kit.Act
import dev.tenshell.kit.Foot
import dev.tenshell.kit.Page
import dev.tenshell.kit.Desk
import dev.tenshell.system.Go

/** One picture on a black background. */
class PicturePage(context: Context, private val uri: Uri) : Page(context) {
    private var picture: Bitmap? = null
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG); private val m = Matrix()
    private var zoom = 1f; private var dx = 0f; private var dy = 0f; private var lx = 0f; private var ly = 0f
    private val pinch = ScaleGestureDetector(context, object : ScaleGestureDetector.SimpleOnScaleGestureListener() { override fun onScale(d: ScaleGestureDetector): Boolean { zoom = (zoom * d.scaleFactor).coerceIn(1f, 6f); invalidate(); return true } })
    init {
        foot.set { dark = true; start = Foot.Start.BACK; onStart = { pages.back() }; middle = Act("Share", "share-network") { share() } }
        Desk.work.execute { try { ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, i, _ -> val s = maxOf(1, maxOf(i.size.width, i.size.height) / 2048); d.setTargetSampleSize(s) }.let { b -> post { picture = b; invalidate() } } } catch (e: Exception) {} }
    }
    private fun share() = context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("image/*").putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION), null), Go.plain())
    override fun onDraw(c: Canvas) {
        fill.color = Color.BLACK; c.drawRect(0f, 0f, W, H, fill); val b = picture ?: return
        val s = minOf(W / b.width, (FOOT - BAR) / b.height) * zoom
        m.setScale(s, s); m.postTranslate((W - b.width * s) / 2 + dx, (BAR + FOOT - b.height * s) / 2 + dy); c.drawBitmap(b, m, paint)
    }
    override fun lets(x: Float, y: Float) = zoom == 1f
    override fun onTouchEvent(e: MotionEvent): Boolean {
        pinch.onTouchEvent(e)
        if (e.actionMasked == MotionEvent.ACTION_MOVE && zoom > 1f && !pinch.isInProgress) { dx += e.x - lx; dy += e.y - ly; invalidate() }
        lx = e.x; ly = e.y; if (zoom == 1f) { dx = 0f; dy = 0f }
        return true
    }
}
