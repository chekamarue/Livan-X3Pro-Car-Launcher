package app.x3pro.ui

import android.content.Context
import android.util.TypedValue
import androidx.preference.PreferenceManager

/** Shared dp/prefs helpers; previously 12 private `dp()` and 5 `prefs()` copies. */

fun dp(context: Context, v: Int): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), context.resources.displayMetrics).toInt()

fun dpf(context: Context, v: Float): Float =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics)

fun prefs(context: Context) = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
