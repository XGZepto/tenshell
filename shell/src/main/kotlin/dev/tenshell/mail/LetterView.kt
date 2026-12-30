package dev.tenshell.mail

import android.content.Context
import android.content.MutableContextWrapper
import android.graphics.Color
import android.util.Log
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import dev.tenshell.ui.Look
import dev.tenshell.system.TAG
import java.io.ByteArrayInputStream
import java.io.File
import kotlin.math.max

/**
 * What a letter looks like. Nothing in it runs: its own scripts are taken out and forbidden besides.
 * Nothing is brought from elsewhere until it is asked for.
 */
class LetterView(context: Context) : WebView(context) {
    private var pictures = mapOf<String, () -> File?>()
    var outside = false; private set
    var link: (String) -> Unit = {}
    var ready: () -> Unit = {}
    /** Its height or width is another now. */
    var grown: () -> Unit = {}
    private var turn = 0

    init {
        overScrollMode = OVER_SCROLL_NEVER; isVerticalScrollBarEnabled = false; isHorizontalScrollBarEnabled = false; defaultFocusHighlightEnabled = false; isFocusable = false
        settings.apply {
            javaScriptEnabled = true; allowFileAccess = false; allowContentAccess = false; domStorageEnabled = false; setGeolocationEnabled(false); cacheMode = WebSettings.LOAD_NO_CACHE; setSupportMultipleWindows(false); safeBrowsingEnabled = false
            setSupportZoom(true); builtInZoomControls = true; displayZoomControls = false; mediaPlaybackRequiresUserGesture = true; textZoom = 100
        }
        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean { if (r.hasGesture()) link("${r.url}"); return true }
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                val u = r.url
                if (u.host == HOME) return u.lastPathSegment.takeIf { it in FONTS }?.let(::font) ?: none()
                if (u.scheme == "cid") { val f = pictures[u.schemeSpecificPart.lowercase()]?.invoke(); return if (f != null) WebResourceResponse(null, null, f.inputStream()) else none() }
                return if (u.scheme == "data" || outside && !r.isForMainFrame) null else none()
            }
            override fun onPageFinished(v: WebView, u: String) { val n = turn; fit { if (n == turn) postVisualStateCallback(0, object : VisualStateCallback() { override fun onComplete(id: Long) { if (n == turn) ready() } }) } }
        }
    }
    private fun none() = WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
    private fun font(name: String): WebResourceResponse {
        val f = File("${Look.ORIGINALS}/fonts/$name.ttf"); val s = if (f.canRead()) f.inputStream() else context.resources.openRawResource(resources.getIdentifier("source_$name", "font", "dev.tenshell"))
        return WebResourceResponse("font/ttf", null, 200, "OK", mapOf("Access-Control-Allow-Origin" to "*"), s)
    }

    override fun onMeasure(w: Int, h: Int) = super.onMeasure(w, MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
    override fun onSizeChanged(w: Int, h: Int, a: Int, b: Int) { super.onSizeChanged(w, h, a, b); if (w > 0) due?.let { due = null; it() }; grown() }

    fun load(html: String?, text: String, shown: Map<String, () -> File?>, outside: Boolean, bright: Boolean) {
        turn++; due = null; pictures = shown.mapKeys { it.key.lowercase() }; this.outside = outside
        settings.blockNetworkLoads = !outside; settings.mixedContentMode = if (outside) WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE else WebSettings.MIXED_CONTENT_NEVER_ALLOW
        val inner = html?.let(Mime::inner) ?: Mime.html(text)
        // One that brings its own colours was made for white paper.
        val own = html != null && Regex("(?i)(bgcolor|background|[^-]color)\\s*[:=]").containsMatchIn(inner); val dark = !bright && !own
        setBackgroundColor(if (dark) Color.BLACK else Color.WHITE)
        val net = if (outside) "https: http:" else ""; val k = resources.displayMetrics.density
        val size = 26.5f * Look.scale / k
        loadDataWithBaseURL("https://$HOME/", """<!DOCTYPE html><html><head><meta http-equiv="Content-Security-Policy" content="default-src 'none'; script-src 'none'; style-src 'unsafe-inline' $net; img-src data: cid: $net; font-src https://$HOME $net; media-src $net; form-action 'none'; frame-src 'none'">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=5"><meta name="referrer" content="no-referrer"><style>
@font-face{font-family:Page;src:url(https://$HOME/regular)}@font-face{font-family:Page;font-weight:600;src:url(https://$HOME/semibold)}@font-face{font-family:Page;font-style:italic;src:url(https://$HOME/italic)}
html{-webkit-text-size-adjust:none}body{margin:0;padding:${18 / k}px ${13 / k}px ${20 / k}px;font:${size}px/1.17 Page,sans-serif;color:${if (dark) "#fafafa" else "#262626"};overflow-wrap:anywhere}
a{color:#0092cc}pre{white-space:pre-wrap;font:inherit}blockquote{margin:${8 / k}px;padding-left:${8 / k}px;border-left:${2 / k}px solid #0092cc}img{max-width:100%;height:auto}table{max-width:none}p.MsoNormal{margin:0}hr{border:0;border-top:1px solid #999}
</style></head><body>$inner</body></html>""", "text/html", "utf-8", null)
    }
    /** As wide as the screen before it is ever on it. */
    private fun sized() { val w = resources.displayMetrics.widthPixels; measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), 0); layout(0, 0, w, max(measuredHeight, 100)) }
    /** One wider than the screen is made smaller until it fits; not before the page knows how wide the screen is. */
    private fun fit(tries: Int = 40, then: () -> Unit) {
        val n = turn; val i = width / resources.displayMetrics.density
        if (i < 1f) { due = { fit(40, then) }; return }
        evaluateJavascript("(function(){var b=document.body,d=document.documentElement;if(d.clientWidth<$i-2)return 'no '+d.clientWidth;b.style.zoom=1;var w=Math.max(b.scrollWidth,d.scrollWidth);if(w>$i+1)b.style.zoom=Math.max(.35,$i/w);return w+' '+b.style.zoom})()") { s ->
            if (n != turn) return@evaluateJavascript
            if (s.startsWith("\"no") && tries > 0) postDelayed({ if (n == turn) fit(tries - 1, then) }, 16) else then()
        }
    }
    private var due: (() -> Unit)? = null

    class Link(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val at: String)
    fun links(got: (List<Link>) -> Unit) = evaluateJavascript("(function(){var o=[];document.querySelectorAll('a[href]').forEach(function(a){var r=a.getClientRects();if(r.length){var q=r[0];if(q.width>2&&q.height>2)o.push([q.left+scrollX,q.top+scrollY,q.right+scrollX,q.bottom+scrollY,a.href])}});return o.slice(0,400)})()") { s ->
        @Suppress("DEPRECATION") val k = scale
        got(try { org.json.JSONArray(s).let { a -> (0 until a.length()).map { n -> a.getJSONArray(n).let { Link(it.getDouble(0).toFloat() * k, it.getDouble(1).toFloat() * k, it.getDouble(2).toFloat() * k, it.getDouble(3).toFloat() * k, it.getString(4)) } } } } catch (e: Exception) { emptyList() })
    }

    companion object {
        const val HOME = "tenshell.invalid"
        private val FONTS = setOf("regular", "semibold", "italic")
        private var spare: LetterView? = null
        /** One is kept ready: the first takes a moment to make, which would be seen while a page slides. */
        fun warm(c: Context) { if (spare == null) spare = LetterView(MutableContextWrapper(c.applicationContext)).also { it.sized(); it.load(null, "", emptyMap(), false, true) } }
        fun take(c: Context): LetterView { val v = spare ?: LetterView(MutableContextWrapper(c)); spare = null; (v.context as MutableContextWrapper).baseContext = c; return v }
        fun give(v: LetterView) { v.turn++; v.link = {}; v.ready = {}; v.grown = {}; (v.parent as? android.view.ViewGroup)?.removeView(v); val app = v.context.applicationContext; (v.context as MutableContextWrapper).baseContext = app; if (spare == null) { spare = v; v.sized(); v.load(null, "", emptyMap(), false, true) } else v.destroy() }
    }
}
