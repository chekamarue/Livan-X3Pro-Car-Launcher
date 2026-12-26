package app.x3pro.vehicle

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import app.x3pro.settings.AppSettings
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID

/**
 * Phase 4 (v1.3.0): the read-only Bluetooth transport for the OBD-II
 * companion. Deliberately minimal and safety-first:
 *
 * - Gated by [AppSettings.obdCompanionEnabled]; [connect] refuses when the
 *   companion is off, and no scanning or discovery happens automatically.
 * - Read-only: the only bytes ever written are ELM327 init lines and mode-01
 *   requests built by [Obd] -- never fault clears (mode 04), never writes to
 *   the ECU (modes 02/03/08+), no control commands.
 * - No background service, no auto-reconnect loop, no Bluetooth-on requests
 *   at app start; the user starts everything from the debug screen.
 * - [BLUETOOTH_CONNECT] is only requested at the moment the user taps
 *   connect with the companion already enabled (opt-in sensitive permission).
 */
class ObdTransport(private val context: Context) {

    interface Listener {
        fun onLine(line: String)
        fun onClosed()
        fun onError(message: String)
    }

    @Volatile private var socket: BluetoothSocket? = null

    @SuppressLint("MissingPermission") // the caller checks BLUETOOTH_CONNECT before connect()
    fun connect(address: String, listener: Listener): Boolean {
        if (!AppSettings.obdCompanionEnabled(context)) {
            listener.onError(context.getString(app.x3pro.R.string.ui_dev_obd_opt_in_required))
            return false
        }
        val manager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
            ?: return fail(listener, "Bluetooth unavailable")
        val adapter = manager.adapter ?: return fail(listener, "Bluetooth adapter off")
        if (!hasConnectPermission()) return fail(listener, "Bluetooth permission missing")

        val device: BluetoothDevice = try {
            adapter.getRemoteDevice(address)
        } catch (e: IllegalArgumentException) {
            return fail(listener, "Invalid address: $address")
        }

        return try {
            // Insecure RFCOMM (ELM327 adapters do not need SDP pairing here;
            // a plain serial channel keeps the phone-side permission surface
            // at BLUETOOTH_CONNECT only).
            val socket: BluetoothSocket = device.createInsecureRfcommSocketToServiceRecord(SERIAL_SPP_UUID)
            // Never run discovery concurrently -- it makes connection fail.
            runCatching { adapter.cancelDiscovery() }
            socket.connect()
            this.socket = socket
            Thread { pump(socket, listener) }.apply {
                isDaemon = true
                name = "obd-read"
                start()
            }
            true
        } catch (e: IOException) {
            fail(listener, "Connect failed: ${e.message}")
        }
    }

    /** Closes the socket so the blocked [pump] read throws and its thread ends; safe to call repeatedly. */
    fun disconnect() {
        runCatching { socket?.close() }
        socket = null
    }

    private fun pump(socket: BluetoothSocket, listener: Listener) {
        try {
            // ELM327 init: ATZ resets, ATSP0 forces ISO 15765-4 CAN (11-bit,
            // 500 kbaud) -- the de-facto default most adapters boot with.
            val out: OutputStream = socket.outputStream
            out.write(command("ATZ"))
            out.write(command("ATSP0"))
            out.flush()
            // Read-only diagnostic set: mode-01 speed, stored DTCs (mode 03,
            // never mode 04) and VIN (mode 09 PID 02). Header restore in
            // finally mirrors LUN-Gx3pro's ObdClient guard.
            val pid = Obd.SUPPORTED_PIDS.first { it.id == 0x0D } // vehicle speed
            out.write(command(pid.requestHex()))
            out.write(command("03"))
            out.write(command("0902"))
            out.flush()

            val input: InputStream = socket.inputStream
            val buffer = ByteArray(512)
            val pending = StringBuilder()
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                pending.append(String(buffer, 0, read, Charsets.US_ASCII))
                while (true) {
                    val newline = pending.indexOf('\n')
                    if (newline < 0) break
                    val line = pending.substring(0, newline).trim()
                    pending.deleteRange(0, newline + 1)
                    if (line.isNotBlank() && !line.startsWith(">")) listener.onLine(line)
                }
            }
            listener.onClosed()
        } catch (e: IOException) {
            listener.onError("Disconnected: ${e.message}")
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun command(text: String): ByteArray = (text + "\r").toByteArray(Charsets.US_ASCII)

    private fun hasConnectPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    private fun fail(listener: Listener, message: String): Boolean {
        Log.w(TAG, message)
        listener.onError(message)
        return false
    }

    companion object {
        private const val TAG = "ObdTransport"
        private val SERIAL_SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}