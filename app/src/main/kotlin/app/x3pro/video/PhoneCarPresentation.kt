package app.x3pro.video

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.CallLog
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Display
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import app.x3pro.R
import app.x3pro.i18n.AppFonts
import app.x3pro.phone.PhoneRepository

/**
 * The car's Phone screen (native, replaces the old phone-side contacts
 * popup): contacts + search on the left, recents on the right, a favourites
 * row and a dial pad. Queries are ported from F-Auto's PhoneScreen.kt;
 * calls use ACTION_CALL when permitted, otherwise ACTION_DIAL fallback.
 */
class PhoneCarPresentation(
    context: Context,
    display: Display,
    onExit: () -> Unit,
) : CarScreenPresentation(context, display, onExit) {

    private enum class Tab { RECENTS, CONTACTS, FAVORITES }

    private val main = Handler(Looper.getMainLooper())
    private var alive = true
    private var tab = Tab.RECENTS
    private var contacts: List<PhoneRepository.Contact> = emptyList()
    private var favorites: List<PhoneRepository.Contact> = emptyList()
    private var recents: List<PhoneRepository.RecentCall> = emptyList()
    private lateinit var listAdapter: PhoneRowAdapter
    private lateinit var emptyView: TextView
    private lateinit var searchBox: EditText
    private lateinit var numberView: TextView
    private var dialed = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val ui = app.x3pro.i18n.AppLanguage.uiContext(context)
        setContentView(app.x3pro.i18n.AppLanguage.directed(build(ui), ui))
        load()
        // A voice "call X" arrives before this screen exists, so apply it here.
        pendingSearch?.let { q -> searchBox.setText(q); tab = Tab.CONTACTS; refresh() }
        pendingSearch = null
    }

    override fun onNavBack(): Boolean {
        // In-screen back: leave the dial pad first, else act as Home.
        if (dialed.isNotEmpty()) { dialed = ""; numberView.text = ""; return true }
        return false
    }

    private fun granted(vararg perms: String) =
        perms.all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }

    private fun load() {
        if (!granted(Manifest.permission.READ_CONTACTS)) return // contactsView shows the denial notice
        Thread({
            val c = PhoneRepository.contacts(context)
            val f = PhoneRepository.contacts(context, starredOnly = true)
            val r = if (granted(Manifest.permission.READ_CALL_LOG)) PhoneRepository.recents(context) else emptyList()
            if (!alive) return@Thread
            main.post {
                if (!alive) return@post
                contacts = c
                favorites = f
                recents = r
                listAdapter.submit(rows())
                emptyView.text = emptyText()
            }
        }, "phone-load").start()
    }

    private fun emptyText(): String {
        if (!granted(Manifest.permission.READ_CONTACTS)) return ui().getString(R.string.car_phone_permission_contacts)
        if (tab == Tab.RECENTS && !granted(Manifest.permission.READ_CALL_LOG))
            return ui().getString(R.string.car_phone_permission_calls)
        return if (searchBox.text.isNotBlank()) ui().getString(R.string.car_phone_no_matches)
        else if (tab == Tab.RECENTS) ui().getString(R.string.car_phone_no_recents)
        else if (tab == Tab.FAVORITES) ui().getString(R.string.car_phone_no_favorites)
        else ui().getString(R.string.car_phone_no_contacts)
    }

    private fun ui(): Context = app.x3pro.i18n.AppLanguage.uiContext(context)

    private fun rows(): List<PhoneRow> {
        val q = searchBox.text.toString().trim()
        return when (tab) {
            Tab.CONTACTS -> contactRows(contacts, q)
            Tab.FAVORITES -> contactRows(favorites, q)
            Tab.RECENTS -> recents.map { PhoneRow(it.name, it.number, it.detail, it.missed) { call(it.number) } }
        }
    }

    private fun contactRows(items: List<PhoneRepository.Contact>, q: String) = items.filter {
        q.isEmpty() || it.name.contains(q, true) || it.number.contains(q)
    }.map { PhoneRow(it.name, it.number, it.detail) { call(it.number) } }

    private fun call(number: String) {
        PhoneRepository.dial(context, number)
    }

    private fun refresh() {
        listAdapter.submit(rows())
        emptyView.text = emptyText()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun build(ui: Context): View {
        fun dp(v: Int) = app.x3pro.ui.dp(ui, v)
        val colors = app.x3pro.ui.theme.ThemeColors.forTheme(ui, app.x3pro.ui.theme.AppTheme.current(ui))
        fun label(sizeSp: Float, color: Int, bold: Boolean = false) = TextView(ui).apply {
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            typeface = if (bold) AppFonts.bold(ui) else AppFonts.regular(ui)
            includeFontPadding = false
        }
        fun pill(color: Int, radius: Int) = GradientDrawable().apply { cornerRadius = dp(radius).toFloat(); setColor(color) }
        fun card() = pill(colors.card, 24).apply { setStroke(dp(1), colors.outline) }
        fun pressedBg(base: Int) = StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_pressed), pill(colors.cardPressed, 24))
            addState(intArrayOf(), pill(base, 24))
        }

        val root = LinearLayout(ui).apply { setBackgroundColor(colors.bg) }

        // ---------------- left panel: tabs, search, list
        val left = LinearLayout(ui).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(16), dp(10), dp(12)) }

        val tabs = LinearLayout(ui).apply { orientation = LinearLayout.HORIZONTAL }
        val tabViews = mutableMapOf<Tab, TextView>()
        Tab.entries.forEach { t ->
            val tv = label(16f, colors.text, bold = true).apply {
                gravity = Gravity.CENTER
                setPadding(dp(18), dp(8), dp(18), dp(8))
                background = pressedBg(colors.card)
                setOnClickListener {
                    tab = t
                    tabViews.forEach { (k, v) -> v.setTextColor(if (k == t) colors.accent else colors.textLo) }
                    refresh()
                }
            }
            tabViews[t] = tv
            tabs.addView(tv, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(8)
            })
        }
        tabViews[Tab.CONTACTS]?.text = ui.getString(R.string.car_phone_tab_contacts)
        tabViews[Tab.RECENTS]?.text = ui.getString(R.string.car_phone_tab_recents)
        tabViews[Tab.FAVORITES]?.text = ui.getString(R.string.car_phone_tab_favorites)
        tabViews[tab]?.setTextColor(colors.accent)
        left.addView(tabs)

        searchBox = EditText(ui).apply {
            setTextColor(colors.text)
            setHintTextColor(colors.textLo)
            hint = ui.getString(R.string.car_phone_search_hint)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            typeface = AppFonts.regular(ui)
            background = card().apply { setStroke(dp(1), colors.outline) }
            setPadding(dp(14), dp(8), dp(14), dp(8))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { if (alive) refresh() }
            })
        }
        left.addView(searchBox, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(10); bottomMargin = dp(10)
        })

        val listFrame = FrameLayout(ui)
        listAdapter = PhoneRowAdapter { dp(it) }
        val recycler = RecyclerView(ui).apply {
            layoutManager = LinearLayoutManager(ui)
            adapter = listAdapter
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        listFrame.addView(recycler, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        emptyView = label(16f, colors.textLo).apply {
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(24), dp(16), dp(24))
        }
        listFrame.addView(emptyView, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        left.addView(listFrame, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(left, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1.4f))

        // ---------------- right panel: dial pad
        val right = LinearLayout(ui).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10), dp(16), dp(20), dp(12))
            gravity = Gravity.CENTER_HORIZONTAL
        }
        numberView = label(26f, colors.text, bold = true).apply {
            gravity = Gravity.CENTER
            minLines = 1
            layoutDirection = View.LAYOUT_DIRECTION_LTR
        }
        right.addView(numberView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = dp(10)
        })

        val keys = listOf(
            listOf("1", "2", "3"),
            listOf("4", "5", "6"),
            listOf("7", "8", "9"),
            listOf("*", "0", "#"),
        )
        keys.forEach { rowKeys ->
            val row = LinearLayout(ui).apply { orientation = LinearLayout.HORIZONTAL }
            rowKeys.forEach { k ->
                row.addView(TextView(ui).apply {
                    text = k
                    gravity = Gravity.CENTER
                    setTextColor(colors.text)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
                    typeface = AppFonts.regular(ui)
                    isClickable = true
                    background = pressedBg(colors.card)
                    layoutDirection = View.LAYOUT_DIRECTION_LTR
                    setOnClickListener { if (dialed.length < 20) { dialed += k; numberView.text = dialed } }
                }, LinearLayout.LayoutParams(0, dp(58), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
            }
            right.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        val actions = LinearLayout(ui).apply { orientation = LinearLayout.HORIZONTAL }
        val callBtn = TextView(ui).apply {
            text = ui.getString(R.string.car_phone_call)
            gravity = Gravity.CENTER
            setTextColor(colors.onAccent)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = AppFonts.bold(ui)
            isClickable = true
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), pill(colors.positive, 28))
                addState(intArrayOf(), pill(colors.accent, 28))
            }
            setOnClickListener { call(dialed) }
        }
        actions.addView(callBtn, LinearLayout.LayoutParams(0, dp(56), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        val delBtn = TextView(ui).apply {
            text = "⌫"
            gravity = Gravity.CENTER
            setTextColor(colors.text)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            typeface = AppFonts.bold(ui)
            isClickable = true
            background = pressedBg(colors.card)
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            setOnClickListener { dialed = dialed.dropLast(1); numberView.text = dialed }
        }
        actions.addView(delBtn, LinearLayout.LayoutParams(0, dp(56), 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
        right.addView(actions, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(8)
        })
        root.addView(right, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))

        // Show the denial state immediately (queries fill it in later).
        emptyView.text = emptyText()
        return root
    }

    override fun dismiss() {
        alive = false
        super.dismiss()
    }

    companion object {
        /** Next Phone screen opens with this search filter (set by voice "call X"). */
        private var pendingSearch: String? = null

        fun requestSearch(query: String) {
            pendingSearch = query.trim().ifBlank { null }
        }
    }
}

/** One list entry for the phone screen: avatar initial, name, number, tap to call. */
internal data class PhoneRow(
    val title: String,
    val number: String,
    val detail: String,
    val missed: Boolean = false,
    val onTap: () -> Unit,
)

internal class PhoneRowAdapter(private val dp: (Int) -> Int) : RecyclerView.Adapter<PhoneRowAdapter.VH>() {

    private var rows: List<PhoneRow> = emptyList()

    @SuppressLint("NotifyDataSetChanged")
    fun submit(newRows: List<PhoneRow>) { rows = newRows; notifyDataSetChanged() }

    override fun getItemCount() = rows.size

    class VH(val root: LinearLayout, val avatar: TextView, val title: TextView, val detail: TextView) :
        RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val ui = parent.context
        val colors = app.x3pro.ui.theme.ThemeColors.forTheme(ui, app.x3pro.ui.theme.AppTheme.current(ui))
        val row = LinearLayout(ui).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(6), dp(10), dp(6))
            isClickable = true
            background = StateListDrawable().apply {
                addState(intArrayOf(android.R.attr.state_pressed), GradientDrawable().apply {
                    cornerRadius = dp(20).toFloat(); setColor(colors.cardPressed)
                })
                addState(intArrayOf(), GradientDrawable().apply {
                    cornerRadius = dp(20).toFloat(); setColor(Color.TRANSPARENT)
                })
            }
            layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        }
        fun label(sizeSp: Float, color: Int, bold: Boolean = false) = TextView(ui).apply {
            setTextColor(color)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp)
            typeface = if (bold) AppFonts.bold(ui) else AppFonts.regular(ui)
            includeFontPadding = false
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        }
        val avatar = label(20f, colors.onAccent, bold = true).apply {
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(colors.cardHi)
            }
        }
        row.addView(avatar, LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(12) })
        val texts = LinearLayout(ui).apply { orientation = LinearLayout.VERTICAL }
        val title = label(19f, colors.text)
        val detail = label(13f, colors.textLo)
        texts.addView(title); texts.addView(detail)
        row.addView(texts, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        return VH(row, avatar, title, detail)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val r = rows[position]
        val colors = app.x3pro.ui.theme.ThemeColors.forTheme(
            holder.root.context, app.x3pro.ui.theme.AppTheme.current(holder.root.context),
        )
        holder.avatar.text = (r.title.ifBlank { r.number }).take(1).uppercase()
        holder.title.text = r.title.ifBlank { r.number }
        holder.title.setTextColor(if (r.missed) colors.danger else colors.text)
        holder.detail.text = r.detail
        holder.root.setOnClickListener { r.onTap.invoke() }
    }
}
