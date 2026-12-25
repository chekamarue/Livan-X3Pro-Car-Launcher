package app.x3pro.video

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.x3pro.R
import app.x3pro.i18n.AppFonts
import app.x3pro.ui.theme.AppTheme
import app.x3pro.ui.theme.ThemeColors

/**
 * App drawer on the car screen (v1.6.1): every installed, launchable app in
 * a scrollable grid with its real icon and name. Tapping an app launches it;
 * the long-press (or the +/✓ corner) adds/removes it as a home shortcut.
 * Launched through Android's launch intent only -- this is a launcher, not
 * an embedding surface.
 */
class AppDrawerPresentation(
    context: Context,
    display: Display,
    private val onExit: () -> Unit,
) : CarScreenPresentation(context, display, onExit) {

    override fun onNavBack(): Boolean = false // root of the drawer: Back = Home

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Car windows get the system language otherwise -- see AppLanguage.uiContext.
        val ctx = app.x3pro.i18n.AppLanguage.uiContext(this.context)
        setContentView(app.x3pro.i18n.AppLanguage.directed(buildAppDrawerContent(ctx), ctx))
    }
}

@SuppressLint("ClickableViewAccessibility")
fun buildAppDrawerContent(context: Context): View {
    fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()
    val colors = ThemeColors.forTheme(context, AppTheme.current(context))
    val wrap = ViewGroup.LayoutParams.WRAP_CONTENT
    val match = ViewGroup.LayoutParams.MATCH_PARENT

    val root = FrameLayout(context).apply { setBackgroundColor(colors.bg) }

    val apps = AppShortcuts.launchableApps(context)
    val selected = AppShortcuts.storedPackages(context).toMutableSet()

    // --- grid of app icons ---
    // 6 columns on tablets/large screens (phone preview), 5 on the car's
    // 720p panel -- bigger touch cells where the screen is smaller.
    val smallestDp = minOf(
        context.resources.configuration.screenWidthDp,
        context.resources.configuration.screenHeightDp,
    )
    val columns = if (smallestDp >= 600) 6 else 5
    val grid = RecyclerView(context).apply {
        layoutManager = GridLayoutManager(context, columns)
        clipToPadding = false
        setPadding(dp(16), dp(16), dp(16), dp(16))
    }
    val empty = TextView(context).apply {
        text = context.getString(R.string.car_drawer_empty)
        setTextColor(colors.textLo)
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        gravity = Gravity.CENTER
        visibility = if (apps.isEmpty()) View.VISIBLE else View.GONE
    }

    class AppVH(val root: LinearLayout, val icon: ImageView, val name: TextView, val corner: TextView) :
        RecyclerView.ViewHolder(root)

    fun renderApp(vh: AppVH, index: Int) {
        val (pkg, label) = apps[index]
        vh.name.text = label
        AppShortcuts.loadIcon(context, pkg)?.let { vh.icon.setImageDrawable(it) }
        val isShortcut = pkg in selected
        vh.corner.text = context.getString(if (isShortcut) R.string.car_drawer_added else R.string.car_drawer_add)
        vh.corner.setTextColor(if (isShortcut) colors.positive else colors.textLo)
        vh.root.setOnClickListener {
            val intent = AppShortcuts.launchIntent(context, pkg)
            if (intent != null) runCatching { context.startActivity(intent) }
        }
        // Corner tap toggles the home shortcut; the whole cell long-press
        // does the same for people who miss the small target.
        fun toggle() {
            if (isShortcut) selected.remove(pkg)
            else if (selected.size < AppShortcuts.MAX_SHORTCUTS) selected.add(pkg)
            AppShortcuts.savePackages(context, selected.toList())
            CarHomePresentation.notifyTilesChanged()
            grid.adapter?.notifyDataSetChanged()
        }
        vh.corner.setOnClickListener { toggle() }
        vh.root.setOnLongClickListener { toggle(); true }
    }

    grid.adapter = object : RecyclerView.Adapter<AppVH>() {
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): AppVH {
            val cell = LinearLayout(parent.context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setPadding(dp(8), dp(10), dp(8), dp(10))
                isClickable = true
                isFocusable = true
                background = StateListDrawable().apply {
                    addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                        cornerRadius = dp(14).toFloat(); setColor(colors.cardPressed)
                    })
                    addState(intArrayOf(android.R.attr.state_focused), GradientDrawable().apply {
                        cornerRadius = dp(14).toFloat(); setColor(colors.cardHi)
                        setStroke(dp(1), colors.cardEdge)
                    })
                    addState(intArrayOf(), GradientDrawable().apply { setColor(Color.TRANSPARENT) })
                }
            }
            val iconBox = FrameLayout(parent.context)
            val icon = ImageView(parent.context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
            }
            val corner = TextView(parent.context).apply {
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
                setPadding(dp(6), dp(1), dp(6), dp(1))
                typeface = AppFonts.semibold(parent.context)
                background = GradientDrawable().apply {
                    cornerRadius = dp(7).toFloat()
                    setColor(colors.cardHi)
                    setStroke(dp(1), colors.cardEdge)
                }
            }
            iconBox.addView(icon, FrameLayout.LayoutParams(dp(44), dp(44), Gravity.CENTER))
            iconBox.addView(
                corner,
                FrameLayout.LayoutParams(wrap, wrap, Gravity.TOP or Gravity.END).apply {
                    marginEnd = dp(4)
                },
            )
            val name = TextView(parent.context).apply {
                maxLines = 2
                ellipsize = android.text.TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                setTextColor(colors.text)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                typeface = AppFonts.regular(parent.context)
            }
            cell.addView(iconBox, LinearLayout.LayoutParams(dp(56), dp(56)))
            cell.addView(name, LinearLayout.LayoutParams(match, wrap).apply { topMargin = dp(6) })
            return AppVH(cell, icon, name, corner)
        }

        override fun onBindViewHolder(holder: AppVH, position: Int) = renderApp(holder, position)
        override fun getItemCount() = apps.size
    }

    root.addView(grid, FrameLayout.LayoutParams(match, match))
    root.addView(empty, FrameLayout.LayoutParams(match, match))

    return root
}