package app.x3pro.contacts

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.widget.Toast
import app.x3pro.R

/**
 * Optional contacts entry point for the car home tile (Phase 3.3).
 * Requests READ_CONTACTS only when the user taps the tile, then dials through
 * ACTION_DIAL so call audio stays on the phone/car Bluetooth path.
 */
class ContactsDialActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), REQUEST_CONTACTS)
        } else {
            showFavorites()
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CONTACTS && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            showFavorites()
        } else {
            Toast.makeText(this, R.string.car_dial_permission_needed, Toast.LENGTH_LONG).show()
            finish()
        }
    }

    private fun showFavorites() {
        val contacts = favoriteNumbers()
        if (contacts.isEmpty()) {
            Toast.makeText(this, R.string.car_dial_empty, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        android.app.AlertDialog.Builder(this)
            .setTitle(R.string.car_dial_favorites)
            .setItems(contacts.map { it.name }.toTypedArray()) { _, which ->
                startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(contacts[which].number)}")))
                finish()
            }
            .setNegativeButton(android.R.string.cancel) { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
    }

    private fun favoriteNumbers(): List<Contact> {
        val contacts = mutableListOf<Contact>()
        val projection = arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        )
        val selection = "${ContactsContract.CommonDataKinds.Phone.STARRED}=? AND ${ContactsContract.CommonDataKinds.Phone.NUMBER} IS NOT NULL"
        contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            projection,
            selection,
            arrayOf("1"),
            "${ContactsContract.CommonDataKinds.Phone.TIMES_CONTACTED} DESC, ${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY} ASC",
        )?.use { cursor ->
            val nameCol = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME_PRIMARY)
            val numberCol = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
            while (cursor.moveToNext() && contacts.size < MAX_CONTACTS) {
                val number = cursor.getString(numberCol)?.trim().orEmpty()
                if (number.isBlank()) continue
                contacts += Contact(
                    name = cursor.getString(nameCol)?.takeIf { it.isNotBlank() } ?: number,
                    number = number,
                )
            }
        }
        return contacts
    }

    private data class Contact(val name: String, val number: String)

    companion object {
        private const val REQUEST_CONTACTS = 33
        private const val MAX_CONTACTS = 8
    }
}
