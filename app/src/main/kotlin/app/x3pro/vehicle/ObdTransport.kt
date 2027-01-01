package app.x3pro.vehicle

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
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
 *   at app start; the user starts every connection manually.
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
            this.socket = socket
            Thread {
                try {
                    // Never run discovery concurrently -- it makes connection fail.
                    runCatching { adapter.cancelDiscovery() }
                    socket.connect()
                    pump(socket, listener)
                } catch (e: IOException) {
                    fail(listener, "Connect failed: ${e.message}")
                    runCatching { socket.close() }
                }
            }.apply {
                isDaemon = true
                name = "obd-connect"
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
            val input: InputStream = socket.inputStream
            writeCommand(out, "ATZ")
            writeCommand(out, "ATSP0")
            drainLines(input, listener) // consume init responses before polling

            // Read-only polling loop: one mode-01 request at a time, wait for
            // its response line before the next (ELM327s garble interleaved
            // requests). Stored DTCs (mode 03, never mode 04) and VIN (mode 09
            // PID 02) are fetched once per connection, not polled.
            writeCommand(out, "03")
            drainLines(input, listener)
            writeCommand(out, "0902")
            drainLines(input, listener)

            val pids = Obd.SUPPORTED_PIDS
            var idx = 0
            while (true) {
                val pid = pids[idx]
                if (!pollPid(out, input, listener, pid)) break
                idx = (idx + 1) % pids.size
            }
            listener.onClosed()
        } catch (e: IOException) {
            listener.onError("Disconnected: ${e.message}")
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun writeCommand(out: OutputStream, text: String) {
        out.write(command(text))
        out.flush()
    }

    /**
     * One PID poll: request, wait for the response, and on an adapter/vehicle
     * error line (`NO DATA`, `UNABLE TO CONNECT`, `ERROR`) retry that same
     * PID once after a short pause instead of spamming the adapter. Returns
     * false on EOF.
     */
    private fun pollPid(out: OutputStream, input: InputStream, listener: Listener, pid: Obd.Pid): Boolean {
        var attempt = 0
        while (true) {
            writeCommand(out, pid.requestHex())
            val lines = mutableListOf<String>()
            val collector = object : Listener {
                override fun onLine(line: String) { lines += line; listener.onLine(line) }
                override fun onClosed() {}
                override fun onError(message: String) {}
            }
            if (!drainLines(input, collector)) return false
            val failed = lines.any { it.equals("NO DATA", ignoreCase = true) || it.equals("UNABLE TO CONNECT", ignoreCase = true) || it.equals("ERROR", ignoreCase = true) }
            if (!failed || attempt >= 1) return true
            attempt++
            Thread.sleep(250)
        }
    }

    /**
     * Reads until the ELM327 prompt ">" arrives (end of one response), then
     * forwards each complete line. Returns false on EOF.
     */
    private fun drainLines(input: InputStream, listener: Listener): Boolean {
        val pending = StringBuilder()
        val buffer = ByteArray(512)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) return false
            pending.append(String(buffer, 0, read, Charsets.US_ASCII))
            while (true) {
                val newline = pending.indexOf('\n')
                if (newline < 0) break
                val line = pending.substring(0, newline).trim()
                pending.deleteRange(0, newline + 1)
                if (line.isNotBlank() && !line.startsWith(">")) listener.onLine(line)
            }
            val prompt = pending.indexOf('>')
            if (prompt >= 0) {
                // Some adapters batch the prompt and the NEXT response in
                // one chunk: keep the bytes after the prompt instead of
                // dropping them.
                val tail = pending.substring(prompt + 1)
                pending.setLength(0)
                pending.append(tail)
                return true
            }
        }
    }

    private fun command(text: String): ByteArray = (text + "\r").toByteArray(Charsets.US_ASCII)

    private fun hasConnectPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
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