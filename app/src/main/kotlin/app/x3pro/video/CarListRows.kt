package app.x3pro.video

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import app.x3pro.i18n.AppFonts
import app.x3pro.net.HttpGet
import java.util.concurrent.Executors

/** One list entry: a section header, or a tappable row. */
internal data class Row(
    val title: String,
    val subtitle: String?,
    val icon: String,
    val header: Boolean = false,
    val onTap: (() -> Unit)? = null,
)

/** RecyclerView adapter for car-screen lists: headers and icon+title rows. */
internal class RowAdapter(
    private val icons: IconLoader,
    private val dp: (Int) -> Int,
) : RecyclerView.Adapter<RowAdapter.VH>() {

    private var rows: List<Row> = emptyList()

    @SuppressLint("NotifyDataSetChanged")
    fun submit(newRows: List<Row>) { rows = newRows; notifyDataSetChanged() }

    override fun getItemViewType(position: Int) = if (rows[position].header) 1 else 0
    override fun getItemCount() = rows.size

    class VH(val root: View, val logo: ImageView?, val title: TextView, val subtitle: TextView?) : RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val ctx = parent.context
        val colors = app.x3pro.ui.theme.ThemeColors.forTheme(ctx, app.x3pro.ui.theme.AppTheme.current(ctx))
        if (viewType == 1) {
            val tv = TextView(ctx).apply {
                setTextColor(colors.textLo)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                setPadding(dp(16), dp(14), dp(16), dp(6))
                typeface = AppFonts.bold(ctx)
                textAlignment = View.TEXT_ALIGNMENT_VIEW_START
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            }
            return VH(tv, null, tv, null)
        }
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(10), dp(16), dp(10))
            isClickable = true
            // Pressed state: car lists are touch-only while driving, so rows
            // need visible feedback (mirrors the home tile pattern).
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply { setColor(colors.cardPressed) })
                addState(intArrayOf(), GradientDrawable().apply { setColor(colors.card) })
            }
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(2) }
        }
        val logo = ImageView(ctx).apply {
            setBackgroundColor(colors.cardHi)
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        row.addView(logo, LinearLayout.LayoutParams(dp(64), dp(40)).apply { marginEnd = dp(16) })
        val texts = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        // VIEW_START: Latin channel names still line up with the row's start edge in Arabic.
        val title = TextView(ctx).apply {
            setTextColor(colors.text); setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = AppFonts.regular(ctx); textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }
        val subtitle = TextView(ctx).apply {
            setTextColor(colors.textLo); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            typeface = AppFonts.regular(ctx); textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }
        texts.addView(title); texts.addView(subtitle)
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return VH(row, logo, title, subtitle)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val r = rows[position]
        holder.title.text = r.title
        holder.subtitle?.let {
            if (r.subtitle.isNullOrBlank()) { it.visibility = View.GONE } else { it.visibility = View.VISIBLE; it.text = r.subtitle }
        }
        holder.logo?.let { icons.load(r.icon, it) }
        holder.root.setOnClickListener(if (r.onTap != null) View.OnClickListener { r.onTap.invoke() } else null)
    }
}

/**
 * Tiny async logo loader: one bounded background executor (not a raw thread
 * per image -- scrolling a long list used to spawn dozens at once), an
 * in-memory LRU, no extra deps.
 */
internal class IconLoader {
    // Byte-sized cache: full-res list bitmaps are w*h*4 bytes each, so 200
    // *entries* could hold hundreds of MB on a 1-2 GB head unit (BUG-022).
    private val cache = object : LruCache<String, Bitmap>(MAX_CACHE_BYTES) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var alive = true

    fun load(url: String, target: ImageView) {
        target.setImageBitmap(null)
        if (url.isBlank()) return
        // shutdown() is a pause, not a kill: a re-attached presentation
        // (rotation/recreate) must be able to load icons again (BUG-041).
        if (!alive) alive = true
        cache.get(url)?.let { target.setImageBitmap(it); return }
        target.tag = url
        IconLoader.executor.execute {
            if (!alive) return@execute
            val bytes = runCatching {
                HttpGet.bytes(url, connectMs = 8_000, readMs = 8_000, maxBytes = 512 * 1024, accept = null)
            }.getOrNull() ?: return@execute
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@execute
            if (!alive) return@execute
            cache.put(url, bmp)
            main.post { if (alive && target.tag == url) target.setImageBitmap(bmp) }
        }
    }

    fun shutdown() {
        alive = false
        cache.evictAll()
    }

    internal companion object {
        /** 32 MB of decoded list icons, shared across all loaders. */
        private const val MAX_CACHE_BYTES = 32 * 1024 * 1024

        /** Shared by every IconLoader: bounded, so one long list can't spawn unbounded threads. */
        private val executor by lazy {
            Executors.newFixedThreadPool(4) { r -> Thread(r, "car-icon-loader").apply { isDaemon = true } }
        }
    }
}
