package com.necula.lumenstrip.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Manages Bluetooth LE connections to one or more LED controllers.
 *
 * Each controller gets its own [Link] with its own write queue: "commands" (power, effect…)
 * are never dropped, while "latest" values (color frames, sliders) only keep the newest
 * value per key, so a fast animation never floods a controller.
 */
@SuppressLint("MissingPermission")
class BleLedManager(private val context: Context, private val scope: CoroutineScope) {

    enum class Status { DISCONNECTED, CONNECTING, CONNECTED }

    data class FoundDevice(val name: String, val address: String, val rssi: Int) {
        val looksLikeLed: Boolean
            get() = LED_NAME_HINTS.any { name.uppercase().contains(it) }
    }

    /** A strip the user added. [name] can be renamed by the user. */
    data class SavedDevice(val address: String, val name: String, val btName: String)

    data class LinkInfo(val address: String, val status: Status, val rssi: Int?)

    private val prefs = context.getSharedPreferences("ble", Context.MODE_PRIVATE)
    private val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager
    private val adapter: BluetoothAdapter? get() = btManager.adapter

    // ------------------------------------------------------------- public state

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val _devices = MutableStateFlow<List<FoundDevice>>(emptyList())
    val devices: StateFlow<List<FoundDevice>> = _devices.asStateFlow()

    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _saved = MutableStateFlow(loadSaved())
    val saved: StateFlow<List<SavedDevice>> = _saved.asStateFlow()

    private val _links = MutableStateFlow<Map<String, LinkInfo>>(emptyMap())
    val links: StateFlow<Map<String, LinkInfo>> = _links.asStateFlow()

    /** Overall status: connected if any strip is connected. */
    private val _status = MutableStateFlow(Status.DISCONNECTED)
    val status: StateFlow<Status> = _status.asStateFlow()

    /** Label for the top bar: the strip's name, or "2 strips". */
    private val _deviceName = MutableStateFlow<String?>(null)
    val deviceName: StateFlow<String?> = _deviceName.asStateFlow()

    /** Strongest signal among connected strips (you're "home" while any of them is close). */
    private val _rssi = MutableStateFlow<Int?>(null)
    val rssi: StateFlow<Int?> = _rssi.asStateFlow()

    private val _connected = MutableSharedFlow<String>(extraBufferCapacity = 16)
    /** Emits a strip's address each time it finishes connecting. */
    val connectedEvents: SharedFlow<String> = _connected.asSharedFlow()

    private val _disconnected = MutableSharedFlow<String>(extraBufferCapacity = 16)
    /** Emits a strip's address each time it drops. */
    val disconnectedEvents: SharedFlow<String> = _disconnected.asSharedFlow()

    private val links_ = ConcurrentHashMap<String, Link>()
    private var scanStopJob: Job? = null
    private var scanPublishJob: Job? = null
    /** raw scan hits: address -> (device, last seen time) */
    private val scanBuffer = ConcurrentHashMap<String, Pair<FoundDevice, Long>>()

    val isBluetoothOn: Boolean get() = adapter?.isEnabled == true

    fun hasPermissions(): Boolean = requiredPermissions().all {
        ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
    }

    fun clearMessage() { _message.value = null }

    fun connectedAddresses(): List<String> =
        _saved.value.map { it.address }.filter { links_[it]?.status == Status.CONNECTED }

    fun savedDevice(address: String): SavedDevice? = _saved.value.firstOrNull { it.address == address }

    fun displayName(address: String): String = savedDevice(address)?.name ?: address

    // ------------------------------------------------------------ saved strips

    private fun loadSaved(): List<SavedDevice> {
        val raw = prefs.getString("saved", null)
        if (raw == null) {
            // migrate from the single-strip version
            val a = prefs.getString("last_address", null) ?: return emptyList()
            val n = prefs.getString("last_name", null) ?: a
            return listOf(SavedDevice(a, n, n)).also { saveSaved(it) }
        }
        return runCatching {
            val arr = JSONArray(raw)
            List(arr.length()) {
                val o = arr.getJSONObject(it)
                SavedDevice(o.getString("a"), o.getString("n"), o.optString("b", o.getString("n")))
            }
        }.getOrElse { emptyList() }
    }

    private fun saveSaved(list: List<SavedDevice>) {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("a", it.address).put("n", it.name).put("b", it.btName)) }
        prefs.edit().putString("saved", arr.toString()).apply()
    }

    private fun addSaved(address: String, btName: String) {
        if (_saved.value.any { it.address == address }) return
        // two identical "ELK-BLEDOB" names are confusing, so number them
        val sameName = _saved.value.count { it.btName == btName }
        val label = if (sameName == 0) btName else "$btName ${sameName + 1}"
        val list = _saved.value + SavedDevice(address, label, btName)
        _saved.value = list
        saveSaved(list)
        refreshAggregate()
    }

    fun rename(address: String, name: String) {
        val list = _saved.value.map { if (it.address == address) it.copy(name = name.ifBlank { it.btName }) else it }
        _saved.value = list
        saveSaved(list)
        refreshAggregate()
    }

    /** Disconnect and remove a strip from the app. */
    fun forget(address: String) {
        disconnect(address)
        links_.remove(address)
        val list = _saved.value.filterNot { it.address == address }
        _saved.value = list
        saveSaved(list)
        _links.update { it - address }
        refreshAggregate()
    }

    // ---------------------------------------------------------------- scanning

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val name = result.scanRecord?.deviceName ?: safeName(result.device) ?: return
            val found = FoundDevice(name, result.device.address, result.rssi)
            scanBuffer[found.address] = found to android.os.SystemClock.uptimeMillis()
        }

        override fun onScanFailed(errorCode: Int) {
            _message.value = "Scan failed (code $errorCode). Try toggling Bluetooth."
            _scanning.value = false
        }
    }

    private fun safeName(d: BluetoothDevice): String? = try { d.name } catch (e: SecurityException) { null }

    fun startScan() {
        if (!hasPermissions()) { _message.value = "Bluetooth permission is needed to find your strip"; return }
        if (!isBluetoothOn) { _message.value = "Turn Bluetooth on first"; return }
        val scanner = adapter?.bluetoothLeScanner ?: return
        stopScan()
        _devices.value = emptyList()
        scanBuffer.clear()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        try {
            scanner.startScan(null, settings, scanCallback)
            _scanning.value = true
        } catch (e: Exception) {
            _message.value = "Couldn't start scan: ${e.message}"
            return
        }
        // the list on screen refreshes once per second (steadier than every packet)
        scanPublishJob = scope.launch {
            while (isActive) {
                delay(SCAN_REFRESH_MS)
                publishScan()
            }
        }
        // keep scanning while the menu is open, but never forever
        scanStopJob = scope.launch {
            delay(60_000)
            stopScan()
        }
    }

    private fun publishScan() {
        val now = android.os.SystemClock.uptimeMillis()
        scanBuffer.entries.removeIf { now - it.value.second > SCAN_STALE_MS }
        _devices.value = scanBuffer.values.map { it.first }
            .sortedWith(compareByDescending<FoundDevice> { it.looksLikeLed }.thenBy { it.name }.thenBy { it.address })
    }

    fun stopScan() {
        scanStopJob?.cancel()
        scanStopJob = null
        scanPublishJob?.cancel()
        scanPublishJob = null
        if (_scanning.value) {
            try { adapter?.bluetoothLeScanner?.stopScan(scanCallback) } catch (_: Exception) { }
            _scanning.value = false
        }
    }

    // -------------------------------------------------------------- connection

    /**
     * Connect to a strip (and remember it).
     * @param background silent reconnect that waits for the strip to come back in range
     * (Android's autoConnect), with no timeout and no error toasts.
     */
    fun connect(address: String, btName: String? = null, background: Boolean = false) {
        if (!hasPermissions() || !isBluetoothOn) return
        if (btName != null) addSaved(address, btName)
        stopScan()
        val link = links_.getOrPut(address) { Link(address) }
        link.connect(background)
    }

    /** Connect every saved strip that isn't connected yet. Returns false if none are saved. */
    fun connectSaved(background: Boolean = false): Boolean {
        val saved = _saved.value
        if (saved.isEmpty()) return false
        saved.forEach { d ->
            val st = links_[d.address]?.status ?: Status.DISCONNECTED
            if (st == Status.DISCONNECTED) connect(d.address, background = background)
        }
        return true
    }

    fun disconnect(address: String) {
        links_[address]?.close(userInitiated = true)
    }

    fun disconnectAll() {
        links_.values.forEach { it.close(userInitiated = true) }
    }

    private fun updateLink(address: String, status: Status, rssi: Int?) {
        _links.update { it + (address to LinkInfo(address, status, rssi)) }
        refreshAggregate()
    }

    private fun refreshAggregate() {
        val infos = _links.value.values.filter { info -> _saved.value.any { it.address == info.address } }
        _status.value = when {
            infos.any { it.status == Status.CONNECTED } -> Status.CONNECTED
            infos.any { it.status == Status.CONNECTING } -> Status.CONNECTING
            else -> Status.DISCONNECTED
        }
        val connected = infos.filter { it.status == Status.CONNECTED }
        _deviceName.value = when {
            connected.size >= 2 -> "${connected.size} strips"
            connected.size == 1 -> displayName(connected[0].address)
            _saved.value.isNotEmpty() -> displayName(_saved.value[0].address)
            else -> null
        }
        _rssi.value = connected.mapNotNull { it.rssi }.maxOrNull()
    }

    // ------------------------------------------------------------------ writes

    /** Queued command – always delivered, in order. */
    fun send(address: String, data: ByteArray) {
        links_[address]?.let { it.commandQueue.add(data); it.wake.trySend(Unit) }
    }

    /** Only the newest value per [key] is delivered (animations, sliders). */
    fun sendLatest(address: String, key: String, data: ByteArray) {
        links_[address]?.let { it.latest[key] = data; it.wake.trySend(Unit) }
    }

    /**
     * Fast mode = shortest Bluetooth connection interval, so every strip gets each frame
     * with minimal and equal delay. Used while effects run; off otherwise to save battery.
     */
    @Volatile private var fastMode = false

    fun setFastMode(on: Boolean) {
        if (fastMode == on) return
        fastMode = on
        links_.values.forEach { it.applyPriority() }
    }

    fun clearLatest(address: String, key: String) {
        links_[address]?.latest?.remove(key)
    }

    /** Write right now, skipping the queue (used when Bluetooth is about to shut down). */
    fun sendNow(address: String, data: ByteArray): Boolean = links_[address]?.writeRaw(data) == true

    /** While true, the normal writers send nothing (Bluetooth is shutting down, see [sendUrgent]). */
    @Volatile var frozen = false

    /**
     * Blocking write for the last moments before Bluetooth dies: keeps retrying while the
     * radio is busy and waits for the controller's confirmation, so writes don't collide.
     */
    fun sendUrgent(address: String, data: ByteArray, timeoutMs: Long = 300): Boolean =
        links_[address]?.writeUrgent(data, timeoutMs) == true

    /**
     * Last-chance write while Bluetooth is shutting down: tries every way of writing once
     * (no waiting for acks) and returns a short report of what Android answered.
     */
    fun sendLastChance(address: String, data: ByteArray): String =
        links_[address]?.writeAllWays(data) ?: "not connected"

    /** Fast write that retries "busy" (201) answers every few ms until [deadline] (uptime ms). */
    fun sendFast(address: String, data: ByteArray, deadline: Long): String =
        links_[address]?.writeFast(data, deadline) ?: "not connected"

    // -------------------------------------------------------------------- link

    private inner class Link(val address: String) {
        @Volatile var gatt: BluetoothGatt? = null
        @Volatile var writeChar: BluetoothGattCharacteristic? = null
        @Volatile var status: Status = Status.DISCONNECTED
        @Volatile var rssi: Int? = null
        val commandQueue = ConcurrentLinkedQueue<ByteArray>()
        val latest = ConcurrentHashMap<String, ByteArray>()
        private var writerJob: Job? = null
        private var rssiJob: Job? = null
        private var timeoutJob: Job? = null
        private var reconnectJob: Job? = null
        /** set when the user disconnects on purpose, so we don't auto-reconnect */
        @Volatile private var manualClose = false
        @Volatile private var attempts = 0
        @Volatile private var lastWriteNeedsAck = false
        private val writeDone = Channel<Unit>(Channel.CONFLATED)
        /** poked whenever something is queued, so the writer sends immediately */
        val wake = Channel<Unit>(Channel.CONFLATED)

        fun applyPriority() {
            val g = gatt ?: return
            if (status != Status.CONNECTED) return
            try {
                g.requestConnectionPriority(
                    if (fastMode) BluetoothGatt.CONNECTION_PRIORITY_HIGH else BluetoothGatt.CONNECTION_PRIORITY_BALANCED
                )
            } catch (_: Exception) { }
        }

        private fun changeStatus(s: Status) {
            val old = status
            status = s
            if (old != s) com.necula.lumenstrip.DebugLog.log("${displayName(address)}: $old -> $s")
            if (s != Status.CONNECTED) rssi = null
            updateLink(address, s, rssi)
            if (old == Status.CONNECTED && s == Status.DISCONNECTED) _disconnected.tryEmit(address)
            if (old == Status.CONNECTING && s == Status.DISCONNECTED) _disconnected.tryEmit(address)
            if (s == Status.CONNECTED) _connected.tryEmit(address)
        }

        fun connect(background: Boolean) {
            val a = adapter ?: return
            manualClose = false
            reconnectJob?.cancel()
            closeGatt()
            val device = try { a.getRemoteDevice(address) } catch (e: IllegalArgumentException) { return }
            changeStatus(Status.CONNECTING)
            gatt = try {
                device.connectGatt(context, background, callback, BluetoothDevice.TRANSPORT_LE)
            } catch (e: SecurityException) {
                changeStatus(Status.DISCONNECTED)
                null
            }
            timeoutJob?.cancel()
            if (background) return
            timeoutJob = scope.launch {
                delay(15_000)
                if (status == Status.CONNECTING) {
                    if (attempts == 0) {
                        _message.value = "Couldn't reach ${displayName(address)}. Is the duoCo app still connected to it?"
                    }
                    close(userInitiated = false)
                }
            }
        }

        fun close(userInitiated: Boolean) {
            if (userInitiated) {
                manualClose = true
                reconnectJob?.cancel()
                attempts = 0
            }
            timeoutJob?.cancel()
            writerJob?.cancel()
            rssiJob?.cancel()
            closeGatt()
            if (status != Status.DISCONNECTED) changeStatus(Status.DISCONNECTED)
            if (!userInitiated) scheduleReconnect()
        }

        /** Unexpected drop: retry fast a few times, then let Android wait for the strip. */
        private fun scheduleReconnect() {
            if (manualClose || savedDevice(address) == null) return
            reconnectJob?.cancel()
            attempts++
            val wait = RECONNECT_DELAY_MS
            reconnectJob = scope.launch {
                delay(wait)
                if (status == Status.DISCONNECTED && !manualClose && isBluetoothOn && hasPermissions()) {
                    connect(background = attempts > 3)
                }
            }
        }

        private fun closeGatt() {
            val g = gatt ?: return
            gatt = null
            writeChar = null
            try { g.disconnect() } catch (_: Exception) { }
            try { g.close() } catch (_: Exception) { }
        }

        val callback = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, st: Int, newState: Int) {
                if (st == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                    try { g.discoverServices() } catch (_: SecurityException) { }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED || st != BluetoothGatt.GATT_SUCCESS) {
                    val ours = gatt == g || gatt == null
                    if (ours) {
                        writeChar = null
                        writerJob?.cancel()
                        rssiJob?.cancel()
                        timeoutJob?.cancel()
                        changeStatus(Status.DISCONNECTED)
                    }
                    try { g.close() } catch (_: Exception) { }
                    if (gatt == g) gatt = null
                    if (ours) scheduleReconnect()
                }
            }

            override fun onServicesDiscovered(g: BluetoothGatt, st: Int) {
                val ch = findWritable(g)
                if (ch == null) {
                    _message.value = "That device doesn't look like an LED controller"
                    close(userInitiated = false)
                    return
                }
                writeChar = ch
                attempts = 0
                timeoutJob?.cancel()
                startWriter()
                startRssiPolling()
                changeStatus(Status.CONNECTED)
                if (fastMode) applyPriority()
            }

            override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, st: Int) {
                writeDone.trySend(Unit)
            }

            override fun onReadRemoteRssi(g: BluetoothGatt, value: Int, st: Int) {
                if (st == BluetoothGatt.GATT_SUCCESS) {
                    rssi = value
                    updateLink(address, status, value)
                }
            }
        }

        private fun startWriter() {
            writerJob?.cancel()
            writerJob = scope.launch(Dispatchers.IO) {
                while (isActive) {
                    if (frozen) { delay(50); continue }
                    val next = commandQueue.poll() ?: pollLatest()
                    if (next != null) {
                        writeDone.tryReceive() // drop a stale ack
                        var ok = writeRaw(next)
                        if (!ok) {
                            delay(30)
                            ok = writeRaw(next)
                            if (!ok) com.necula.lumenstrip.DebugLog.log("${displayName(address)}: write failed twice (busy?)")
                        }
                        // controllers that confirm writes: wait for the ack before the next one
                        if (ok && lastWriteNeedsAck) withTimeoutOrNull(150) { writeDone.receive() }
                        delay(WRITE_GAP_MS)
                    } else {
                        // sleep until something is queued (no polling delay)
                        withTimeoutOrNull(250) { wake.receive() }
                    }
                }
            }
        }

        private fun pollLatest(): ByteArray? {
            for (k in latest.keys) {
                val v = latest.remove(k)
                if (v != null) return v
            }
            return null
        }

        private fun startRssiPolling() {
            rssiJob?.cancel()
            rssiJob = scope.launch {
                while (isActive) {
                    delay(2_000)
                    try { gatt?.readRemoteRssi() } catch (_: Exception) { }
                }
            }
        }

        fun writeUrgent(data: ByteArray, timeoutMs: Long): Boolean {
            val end = android.os.SystemClock.uptimeMillis() + timeoutMs
            writeDone.tryReceive()
            while (android.os.SystemClock.uptimeMillis() < end) {
                if (writeRaw(data)) {
                    if (lastWriteNeedsAck) runBlocking { withTimeoutOrNull(120) { writeDone.receive() } }
                    return true
                }
                Thread.sleep(15)
            }
            return false
        }

        @Suppress("DEPRECATION")
        fun writeFast(data: ByteArray, deadline: Long): String {
            val g = gatt ?: return "no gatt"
            val c = writeChar ?: return "no characteristic"
            var tries = 0
            while (true) {
                tries++
                val r = try {
                    if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(c, data, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
                    else { c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE; c.value = data; if (g.writeCharacteristic(c)) 0 else 201 }
                } catch (e: Exception) { return e.javaClass.simpleName }
                if (r == 0) return if (tries == 1) "ok" else "ok (try $tries)"
                if (r != 201 || android.os.SystemClock.uptimeMillis() >= deadline) return "code $r after $tries tries"
                Thread.sleep(3)
            }
        }

        @Suppress("DEPRECATION")
        fun writeAllWays(data: ByteArray): String {
            val g = gatt ?: return "no gatt"
            val c = writeChar ?: return "no characteristic"
            val props = "props=0x" + Integer.toHexString(c.properties)
            val out = mutableListOf(props)
            val types = listOf(
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE to "noResp",
                BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT to "withResp",
            )
            for ((type, name) in types) {
                val r = try {
                    if (Build.VERSION.SDK_INT >= 33) g.writeCharacteristic(c, data, type).toString()
                    else { c.writeType = type; c.value = data; g.writeCharacteristic(c).toString() }
                } catch (e: Exception) { e.javaClass.simpleName }
                out += "$name=$r"
                if (r == "0" || r == "true") return out.joinToString(" ")
            }
            // the old (pre-Android 13) way, still available
            val legacy = try {
                c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                c.value = data
                g.writeCharacteristic(c).toString()
            } catch (e: Exception) { e.javaClass.simpleName }
            out += "legacy=$legacy"
            return out.joinToString(" ")
        }

        @Suppress("DEPRECATION")
        fun writeRaw(data: ByteArray): Boolean {
            val g = gatt ?: return false
            val c = writeChar ?: return false
            val type = if ((c.properties and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0)
                BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
            else BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            lastWriteNeedsAck = type == BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            return try {
                if (Build.VERSION.SDK_INT >= 33) {
                    g.writeCharacteristic(c, data, type) == BluetoothStatusCodes.SUCCESS
                } else {
                    c.writeType = type
                    c.value = data
                    g.writeCharacteristic(c)
                }
            } catch (e: Exception) {
                false
            }
        }
    }

    private fun findWritable(g: BluetoothGatt): BluetoothGattCharacteristic? {
        g.getService(SERVICE_UUID)?.getCharacteristic(CHAR_UUID)?.let { return it }
        for (uuid in FALLBACK_CHARS) for (s in g.services) s.getCharacteristic(uuid)?.let { return it }
        val writable = BluetoothGattCharacteristic.PROPERTY_WRITE or BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE
        return g.services
            .filterNot { it.uuid.toString().startsWith("00001800") || it.uuid.toString().startsWith("00001801") }
            .flatMap { it.characteristics }
            .firstOrNull { (it.properties and writable) != 0 }
    }

    companion object {
        /** ~25 packets/s per strip: cheap controllers drop the link if pushed harder */
        private const val WRITE_GAP_MS = 40L
        /** how often the nearby-devices list refreshes */
        private const val SCAN_REFRESH_MS = 1_000L
        /** a device not heard from for this long disappears from the list */
        private const val SCAN_STALE_MS = 8_000L
        /** how long to wait before retrying a strip that dropped */
        private const val RECONNECT_DELAY_MS = 1_000L
        val SERVICE_UUID: UUID = UUID.fromString("0000fff0-0000-1000-8000-00805f9b34fb")
        val CHAR_UUID: UUID = UUID.fromString("0000fff3-0000-1000-8000-00805f9b34fb")
        private val FALLBACK_CHARS = listOf(
            "0000fff3-0000-1000-8000-00805f9b34fb",
            "0000ffe1-0000-1000-8000-00805f9b34fb",
            "0000ffd9-0000-1000-8000-00805f9b34fb",
        ).map(UUID::fromString)
        val LED_NAME_HINTS = listOf("ELK", "BLEDOM", "BLEDOB", "BLEDDM", "MELK", "DUOCO", "LEDBLE", "TRIONES", "QHM")

        fun requiredPermissions(): Array<String> =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S)
                arrayOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
            else arrayOf(Manifest.permission.ACCESS_FINE_LOCATION)
    }
}
