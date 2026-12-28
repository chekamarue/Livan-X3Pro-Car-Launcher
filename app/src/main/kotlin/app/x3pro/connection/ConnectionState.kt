package app.x3pro.connection

/**
 * Lifecycle state of the USB link to the head unit. Shared between the
 * foreground service, the connection-diagnostics screen, and the USB
 * sniffer — all three read/update this instead of keeping their own copy.
 */
enum class ConnectionPhase {
    DISCONNECTED,
    ATTACHED,
    SNIFFING,
    STREAMING,
    ERROR,
}

/** How the car is (or would be) linked: cable or Wi-Fi Direct. */
enum class CarLink { NONE, CABLE, WIRELESS }

/** Stage of a wireless (Wi-Fi Direct) attempt. */
enum class WirelessPhase { IDLE, SEARCHING, CONNECTING, NOT_FOUND, FAILED, RECONNECTING, WIFI_OFF }

data class ConnectionSnapshot(
    val phase: ConnectionPhase = ConnectionPhase.DISCONNECTED,
    val accessoryManufacturer: String? = null,
    val accessoryModel: String? = null,
    val bytesRead: Long = 0,
    val bytesWritten: Long = 0,
    val lastError: String? = null,
    // USB transport retries are counted as a private field in
    // UsbLinkForegroundService and never mirrored into this snapshot.
    val link: CarLink = CarLink.NONE,
    val wireless: WirelessPhase = WirelessPhase.IDLE,
    val carName: String? = null,
    /** Resolution reported by the head unit in CONFIG_CAPTURE; zero means unknown. */
    val carScreenWidth: Int = 0,
    val carScreenHeight: Int = 0,
)

/**
 * Process-wide holder for [ConnectionSnapshot]. No persistence, no
 * cross-process IPC — just a shared in-memory spot so the service and the UI
 * agree on current state without wiring a bound-service interface for what's
 * still an early scaffold.
 */
object ConnectionStateHolder {
    @Volatile
    var snapshot: ConnectionSnapshot = ConnectionSnapshot()
        private set

    private val listeners = mutableListOf<(ConnectionSnapshot) -> Unit>()

    fun update(transform: (ConnectionSnapshot) -> ConnectionSnapshot) {
        val (newSnapshot, targets) = synchronized(this) {
            snapshot = transform(snapshot)
            snapshot to listeners.toList()
        }
        // Notify outside the lock: listeners may call update() again (deadlock)
        // or block, which must not stall every state update.
        targets.forEach { it(newSnapshot) }
    }

    @Synchronized
    fun addListener(listener: (ConnectionSnapshot) -> Unit) {
        listeners.add(listener)
    }

    @Synchronized
    fun removeListener(listener: (ConnectionSnapshot) -> Unit) {
        listeners.remove(listener)
    }
}
