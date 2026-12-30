package app.x3pro.phone

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CallLog
import android.provider.ContactsContract
import android.text.format.DateUtils

/**
 * Phone data + calling for the car Phone screen, ported from F-Auto's
 * PhoneScreen.kt queries (references/F-Auto): contacts, starred
 * favourites and call log with per-number dedupe. Calls go through
 * ACTION_CALL when allowed, with ACTION_DIAL as the safe fallback.
 */
object PhoneRepository {

    data class Contact(val name: String, val number: String, val detail: String = number)

    data class RecentCall(val name: String, val number: String, val detail: String, val type: Int) {
        val missed: Boolean get() = type == CallLog.Calls.MISSED_TYPE
    }

    fun has(ctx: Context, permission: String): Boolean =
        ctx.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

    /** Alphabetical; keeps every number of a multi-number contact as its own row. */
    fun contacts(ctx: Context, starredOnly: Boolean = false): List<Contact> = runCatching {
        val out = ArrayList<Contact>()
        val seen = HashSet<String>()
        ctx.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.STARRED,
            ),
            if (starredOnly) "${ContactsContract.CommonDataKinds.Phone.STARRED} = 1" else null,
            null,
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE ASC",
        )?.use { c ->
            while (c.moveToNext() && out.size < 500) {
                val name = c.getString(0).orEmpty()
                val number = c.getString(1)?.takeIf { it.isNotBlank() } ?: continue
                // Dedupe same name+number; different numbers of one contact stay.
                if (!seen.add(name + number.filter(Char::isDigit))) continue
                out += Contact(name, number)
            }
        }
        out
    }.getOrDefault(emptyList())

    /** Call log, newest first, one entry per number. */
    fun recents(ctx: Context): List<RecentCall> = runCatching {
        val out = ArrayList<RecentCall>()
        val seen = HashSet<String>()
        ctx.contentResolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.CACHED_NAME, CallLog.Calls.TYPE, CallLog.Calls.DATE),
            null, null,
            "${CallLog.Calls.DATE} DESC",
        )?.use { c ->
            while (c.moveToNext() && out.size < 100) {
                // Withheld/unknown callers have an empty number: nothing to call back.
                val number = c.getString(0)?.takeIf { it.isNotBlank() } ?: continue
                if (!seen.add(number)) continue
                val ago = DateUtils.getRelativeTimeSpanString(
                    c.getLong(3), System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
                ).toString()
                out += RecentCall(c.getString(1).orEmpty(), number, ago, c.getInt(2))
            }
        }
        out
    }.getOrDefault(emptyList())

    /** Places the call when permitted; otherwise opens the dialer pre-filled with [number]. */
    fun dial(ctx: Context, number: String) {
        if (number.isBlank()) return
        val uri = Uri.parse("tel:${Uri.encode(number)}")
        val action = if (has(ctx, Manifest.permission.CALL_PHONE)) Intent.ACTION_CALL else Intent.ACTION_DIAL
        runCatching {
            ctx.startActivity(Intent(action, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure {
            if (action == Intent.ACTION_CALL) {
                runCatching { ctx.startActivity(Intent(Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
        }
    }
}
