package com.esper.android.data.sync

import android.content.Context
import android.os.Build
import com.esper.android.data.vault.VaultManager
import com.google.gson.Gson
import kotlinx.coroutines.runBlocking
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class SyncDeviceInfo(
    val id: String = "",
    val name: String = "",
    val platform: String = "",
    val rootName: String = "",
    val address: String = "",
    val port: Int = 53319,
    val version: String = "1.0"
)

data class SyncTransferResult(
    val success: Boolean = false,
    val message: String = "",
    val targetName: String = "",
    val targetRootName: String = "",
    val files: Int = 0,
    val bytes: Long = 0L
)

data class SyncProgress(
    val phase: String,
    val percent: Int,
    val message: String
)

/**
 * LocalSend-style LAN state transfer for Android.
 *
 * Uses the same wire protocol as the desktop `LocalSyncService`:
 *  - UDP discovery on port 53318 (`KEPLER_DISCOVER_V1`)
 *  - HTTP on port 53319 (`GET /kepler/info`, `POST /kepler/transfer`)
 *
 * The receiver verifies that both devices use the same root directory name,
 * extracts the uploaded archive to a sibling staging directory (with Zip Slip
 * protection), then atomically swaps it into place. The receiver's previous
 * state is erased once the swap succeeds.
 */
class LocalSyncManager(
    context: Context,
    private val vaultManager: VaultManager,
    private val onStateReplaced: () -> Unit = {}
) {
    companion object {
        const val DISCOVERY_PORT = 53318
        const val HTTP_PORT = 53319
        private const val DISCOVER_PROBE = "KEPLER_DISCOVER_V1"
        private const val VERSION = "1.0"
    }

    private val appContext = context.applicationContext
    private val gson = Gson()
    private val prefs = appContext.getSharedPreferences("kepler_local_sync", Context.MODE_PRIVATE)

    private val deviceId: String = prefs.getString("device_id", null)
        ?: "android-${UUID.randomUUID()}".also { prefs.edit().putString("device_id", it).apply() }

    @Volatile
    private var running = false
    private var udpSocket: DatagramSocket? = null
    private var serverSocket: ServerSocket? = null
    private var responderThread: Thread? = null
    private var httpThread: Thread? = null

    fun start() {
        if (running) return
        running = true
        responderThread = Thread({ runDiscoveryResponder() }, "KeplerDiscovery").apply {
            isDaemon = true
            start()
        }
        httpThread = Thread({ runHttpServer() }, "KeplerTransferServer").apply {
            isDaemon = true
            start()
        }
    }

    fun stop() {
        running = false
        try { udpSocket?.close() } catch (_: Exception) {}
        try { serverSocket?.close() } catch (_: Exception) {}
        udpSocket = null
        serverSocket = null
    }

    fun localInfo(): SyncDeviceInfo {
        val name = listOfNotNull(Build.MANUFACTURER?.takeIf { it.isNotBlank() }, Build.MODEL?.takeIf { it.isNotBlank() })
            .joinToString(" ")
            .trim()
            .ifBlank { "Android Device" }
        return SyncDeviceInfo(
            id = deviceId,
            name = name,
            platform = "android/${Build.VERSION.RELEASE}",
            rootName = vaultManager.getRootName(),
            address = localIpAddress(),
            port = HTTP_PORT,
            version = VERSION
        )
    }

    // ------------------------------------------------------------- discovery

    private fun runDiscoveryResponder() {
        try {
            val socket = DatagramSocket(null).apply {
                reuseAddress = true
                broadcast = true
                bind(InetSocketAddress(DISCOVERY_PORT))
            }
            udpSocket = socket
            val buffer = ByteArray(2048)
            while (running) {
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: Exception) {
                    if (!running) break
                    continue
                }
                val message = String(packet.data, packet.offset, packet.length, Charsets.UTF_8).trim()
                if (message != DISCOVER_PROBE) continue
                val info = localInfo().copy(address = localAddressToward(packet.address, packet.port))
                val payload = gson.toJson(info).toByteArray(Charsets.UTF_8)
                try {
                    socket.send(DatagramPacket(payload, payload.size, packet.address, packet.port))
                } catch (_: Exception) {}
            }
        } catch (_: Exception) {
        }
    }

    private fun localAddressToward(remote: InetAddress, remotePort: Int): String {
        return try {
            DatagramSocket().use { probe ->
                probe.connect(remote, if (remotePort > 0) remotePort else DISCOVERY_PORT)
                val local = probe.localAddress
                if (local != null && !local.isAnyLocalAddress) local.hostAddress ?: "" else ""
            }
        } catch (_: Exception) {
            ""
        }
    }

    private fun localIpAddress(): String {
        return try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return ""
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback) continue
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return addr.hostAddress ?: ""
                    }
                }
            }
            ""
        } catch (_: Exception) {
            ""
        }
    }

    private fun broadcastTargets(): List<String> {
        val targets = linkedSetOf("255.255.255.255", "127.0.0.1")
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp) continue
                for (addr in iface.interfaceAddresses) {
                    val b = addr.broadcast
                    if (b != null && b is Inet4Address && !b.isLoopbackAddress) {
                        targets += b.hostAddress ?: continue
                    }
                }
            }
        } catch (_: Exception) {}
        return targets.toList()
    }

    /** Broadcasts a discovery probe and collects replies for ~1.6 seconds. */
    fun discoverDevices(): List<SyncDeviceInfo> {
        val socket = DatagramSocket()
        val results = mutableListOf<SyncDeviceInfo>()
        val seen = mutableSetOf<String>()
        try {
            socket.broadcast = true
            socket.soTimeout = 200
            val payload = DISCOVER_PROBE.toByteArray(Charsets.UTF_8)
            for (target in broadcastTargets()) {
                try {
                    val address = InetAddress.getByName(target)
                    socket.send(DatagramPacket(payload, payload.size, address, DISCOVERY_PORT))
                } catch (_: Exception) {}
            }
            val deadline = System.currentTimeMillis() + 1600L
            val buffer = ByteArray(4096)
            while (System.currentTimeMillis() < deadline) {
                val remaining = (deadline - System.currentTimeMillis()).coerceAtLeast(1L).toInt()
                socket.soTimeout = remaining.coerceAtMost(400)
                val packet = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(packet)
                } catch (_: Exception) {
                    continue
                }
                val raw = String(packet.data, packet.offset, packet.length, Charsets.UTF_8)
                val info = try {
                    gson.fromJson(raw, SyncDeviceInfo::class.java)
                } catch (_: Exception) {
                    null
                } ?: continue
                if (info.id == deviceId) continue
                if (info.name.isBlank() && info.rootName.isBlank()) continue
                val normalized = info.copy(
                    address = info.address.ifBlank { packet.address.hostAddress ?: "" },
                    port = if (info.port > 0) info.port else HTTP_PORT
                )
                val key = normalized.id.ifBlank { "${normalized.address}:${normalized.port}" }
                if (seen.add(key)) results += normalized
            }
        } catch (_: Exception) {
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
        return results
    }

    // ----------------------------------------------------------- HTTP server

    private fun runHttpServer() {
        try {
            val server = ServerSocket()
            server.reuseAddress = true
            server.bind(InetSocketAddress(HTTP_PORT))
            serverSocket = server
            while (running) {
                val client = try {
                    server.accept()
                } catch (_: Exception) {
                    if (!running) break
                    continue
                }
                Thread({ handleClient(client) }, "KeplerTransferClient").apply {
                    isDaemon = true
                    start()
                }
            }
        } catch (_: Exception) {
        }
    }

    private fun handleClient(client: Socket) {
        try {
            client.use { socket ->
                socket.soTimeout = 60_000
                val input = BufferedInputStream(socket.getInputStream())
                val output = BufferedOutputStream(socket.getOutputStream())

                val requestLine = readHttpLine(input) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val path = parts[1].substringBefore('?')

                val headers = mutableMapOf<String, String>()
                while (true) {
                    val line = readHttpLine(input) ?: break
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        headers[line.substring(0, idx).trim().lowercase()] =
                            line.substring(idx + 1).trim()
                    }
                }

                if (method == "GET" && path == "/kepler/info") {
                    val info = localInfo().copy(address = socket.localAddress?.hostAddress ?: "")
                    respondJson(output, 200, gson.toJson(info))
                    return
                }
                if (method == "POST" && path == "/kepler/transfer") {
                    handleTransfer(socket, input, output, headers)
                    return
                }
                respondJson(output, 404, gson.toJson(mapOf("success" to false, "message" to "Not found")))
            }
        } catch (_: Exception) {
        }
    }

    private fun handleTransfer(
        socket: Socket,
        input: InputStream,
        output: OutputStream,
        headers: Map<String, String>
    ) {
        val rootPath = vaultManager.getRootDisplayPath().trim()
        val localRootName = vaultManager.getRootName().trim()
        if (rootPath.isBlank() || localRootName.isBlank()) {
            drainBody(input, headers)
            respondJson(
                output, HttpURLConnection.HTTP_CONFLICT,
                gson.toJson(
                    mapOf(
                        "success" to false,
                        "message" to "Receiver has no root directory configured. Select the same root directory name on both devices first."
                    )
                )
            )
            return
        }

        val rawSenderRoot = headers["x-kepler-root-name"].orEmpty()
        val senderRootName = try {
            URLDecoder.decode(rawSenderRoot, "UTF-8")
        } catch (_: Exception) {
            rawSenderRoot
        }.trim()
        if (senderRootName.isEmpty() || senderRootName != localRootName) {
            drainBody(input, headers)
            val message = "Root directory names do not match. Sender: \"$senderRootName\", Receiver: \"$localRootName\". Both devices must use the same root directory name."
            respondJson(
                output, HttpURLConnection.HTTP_CONFLICT,
                gson.toJson(mapOf("success" to false, "message" to message))
            )
            return
        }

        val rootDir = File(rootPath)
        val parentDir = rootDir.parentFile
        if (parentDir == null || !parentDir.exists() || !parentDir.canWrite()) {
            drainBody(input, headers)
            respondJson(
                output, HttpURLConnection.HTTP_INTERNAL_ERROR,
                gson.toJson(mapOf("success" to false, "message" to "Cannot prepare receiver directory: $rootPath"))
            )
            return
        }

        val tempZip = File.createTempFile(".kepler-transfer-", ".zip", parentDir)
        var receivedBytes = 0L
        try {
            receivedBytes = receiveBody(input, headers, tempZip)
            val (files, installed) = extractZipAtomically(tempZip, rootDir)
            if (!installed) {
                respondJson(
                    output, HttpURLConnection.HTTP_INTERNAL_ERROR,
                    gson.toJson(mapOf("success" to false, "message" to "Failed to install received state."))
                )
                return
            }
            try {
                runBlocking { vaultManager.syncWorkspaceToLocalDatabase() }
            } catch (_: Exception) {}
            try { onStateReplaced() } catch (_: Exception) {}
            respondJson(
                output, 200,
                gson.toJson(
                    SyncTransferResult(
                        success = true,
                        message = "State received and replaced atomically.",
                        files = files,
                        bytes = receivedBytes,
                        targetRootName = localRootName
                    )
                )
            )
        } catch (e: Exception) {
            respondJson(
                output, HttpURLConnection.HTTP_INTERNAL_ERROR,
                gson.toJson(mapOf("success" to false, "message" to (e.message ?: "Transfer failed")))
            )
        } finally {
            try { tempZip.delete() } catch (_: Exception) {}
        }
    }

    private fun receiveBody(input: InputStream, headers: Map<String, String>, destination: File): Long {
        var total = 0L
        FileOutputStream(destination).use { out ->
            val chunked = headers["transfer-encoding"]?.contains("chunked", ignoreCase = true) == true
            if (chunked) {
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val sizeLine = readHttpLine(input)?.trim() ?: break
                    val size = sizeLine.substringBefore(';').trim().toLongOrNull(16) ?: break
                    if (size == 0L) {
                        while (true) {
                            val trailer = readHttpLine(input) ?: break
                            if (trailer.isEmpty()) break
                        }
                        break
                    }
                    var remaining = size
                    while (remaining > 0) {
                        val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        total += read
                        remaining -= read
                    }
                    readHttpLine(input) // trailing CRLF after chunk
                }
            } else {
                val contentLength = headers["content-length"]?.toLongOrNull()
                val buffer = ByteArray(64 * 1024)
                if (contentLength != null) {
                    var remaining = contentLength
                    while (remaining > 0) {
                        val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        total += read
                        remaining -= read
                    }
                } else {
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        total += read
                    }
                }
            }
            out.flush()
        }
        return total
    }

    private fun drainBody(input: InputStream, headers: Map<String, String>) {
        try {
            val length = headers["content-length"]?.toLongOrNull() ?: return
            var remaining = length
            val buffer = ByteArray(32 * 1024)
            while (remaining > 0) {
                val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read <= 0) break
                remaining -= read
            }
        } catch (_: Exception) {}
    }

    private fun readHttpLine(input: InputStream): String? {
        val bytes = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (bytes.size() == 0) null else bytes.toString(Charsets.UTF_8.name())
            }
            if (b == '\n'.code) break
            if (b != '\r'.code) bytes.write(b)
        }
        return bytes.toString(Charsets.UTF_8.name())
    }

    private fun respondJson(output: OutputStream, status: Int, json: String) {
        try {
            val body = json.toByteArray(Charsets.UTF_8)
            val reason = when (status) {
                200 -> "OK"
                404 -> "Not Found"
                409 -> "Conflict"
                else -> "Error"
            }
            val header = "HTTP/1.1 $status $reason\r\n" +
                "Content-Type: application/json\r\n" +
                "Content-Length: ${body.size}\r\n" +
                "Connection: close\r\n\r\n"
            output.write(header.toByteArray(Charsets.US_ASCII))
            output.write(body)
            output.flush()
        } catch (_: Exception) {}
    }

    // ------------------------------------------------------ zip swap helpers

    private fun extractZipAtomically(zipFile: File, rootDir: File): Pair<Int, Boolean> {
        val parent = rootDir.parentFile ?: return 0 to false
        if (!parent.exists() && !parent.mkdirs()) return 0 to false
        val stageDir = File(parent, ".kepler-sync-stage-${System.nanoTime()}")
        if (!stageDir.mkdirs()) return 0 to false
        var cleanupStage = true

        try {
            val stageCanonical = stageDir.canonicalPath + File.separator
            var count = 0
            ZipInputStream(BufferedInputStream(FileInputStream(zipFile))).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    val name = entry.name.replace('\\', '/')
                    val dest = File(stageDir, name)
                    val canonical = dest.canonicalPath
                    if (canonical != stageDir.canonicalPath && !canonical.startsWith(stageCanonical)) {
                        throw IllegalStateException("Unsafe path in archive: ${entry.name}")
                    }
                    if (entry.isDirectory) {
                        if (!dest.exists() && !dest.mkdirs()) {
                            throw IllegalStateException("Could not create directory: $name")
                        }
                    } else {
                        dest.parentFile?.let { if (!it.exists()) it.mkdirs() }
                        FileOutputStream(dest).use { out ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = zis.read(buffer)
                                if (read <= 0) break
                                out.write(buffer, 0, read)
                            }
                        }
                        count++
                    }
                    zis.closeEntry()
                }
            }

            val backupDir = File(parent, "${rootDir.name}.kepler-backup-${System.nanoTime()}")
            var hadRoot = false
            if (rootDir.exists()) {
                if (!rootDir.renameTo(backupDir)) {
                    throw IllegalStateException("Failed to move old state aside")
                }
                hadRoot = true
            }
            if (!stageDir.renameTo(rootDir)) {
                if (hadRoot) {
                    try { backupDir.renameTo(rootDir) } catch (_: Exception) {}
                }
                throw IllegalStateException("Failed to activate received state")
            }
            cleanupStage = false
            if (hadRoot) {
                try { backupDir.deleteRecursively() } catch (_: Exception) {}
            }
            return count to true
        } catch (_: Exception) {
            return 0 to false
        } finally {
            if (cleanupStage) {
                try { stageDir.deleteRecursively() } catch (_: Exception) {}
            }
        }
    }

    // --------------------------------------------------------------- sending

    fun transferToDevice(
        host: String,
        port: Int,
        onProgress: (SyncProgress) -> Unit = {}
    ): SyncTransferResult {
        val cleanHost = host.trim().removePrefix("http://").trimEnd('/')
        if (cleanHost.isEmpty()) {
            val message = "Target device address is required."
            onProgress(SyncProgress("error", 0, message))
            return SyncTransferResult(success = false, message = message)
        }
        val targetPort = if (port > 0) port else HTTP_PORT
        val rootPath = vaultManager.getRootDisplayPath().trim()
        if (rootPath.isBlank() || !File(rootPath).isDirectory) {
            val message = "Select a root directory on this device before transferring."
            onProgress(SyncProgress("error", 0, message))
            return SyncTransferResult(success = false, message = message)
        }
        val localRootName = vaultManager.getRootName().trim().ifBlank { File(rootPath).name }

        try {
            onProgress(SyncProgress("verifying", 5, "Checking target device..."))
            val targetInfo = fetchTargetInfo(cleanHost, targetPort)
            if (targetInfo.rootName.isBlank()) {
                val message = "Target device has no root directory configured. Both devices must select a root directory with the same name."
                onProgress(SyncProgress("error", 0, message))
                return SyncTransferResult(success = false, message = message)
            }
            if (targetInfo.rootName.trim() != localRootName) {
                val message = "Root directory names do not match. This device: \"$localRootName\", Target device: \"${targetInfo.rootName}\". Both devices must use the same root directory name."
                onProgress(SyncProgress("error", 0, message))
                return SyncTransferResult(success = false, message = message)
            }

            onProgress(SyncProgress("compressing", 15, "Packaging state..."))
            val zipFile = File(appContext.cacheDir, "kepler-transfer-${System.nanoTime()}.zip")
            val fileCount = try {
                createZip(rootPath, zipFile) { pct ->
                    onProgress(SyncProgress("compressing", 15 + pct * 35 / 100, "Packaging state..."))
                }
            } catch (e: Exception) {
                zipFile.delete()
                val message = "Packaging failed: ${e.message ?: "error"}"
                onProgress(SyncProgress("error", 0, message))
                return SyncTransferResult(success = false, message = message)
            }

            try {
                val totalBytes = zipFile.length()
                val url = URL("http://$cleanHost:$targetPort/kepler/transfer")
                val connection = (url.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 10_000
                    readTimeout = 30 * 60 * 1000
                    setRequestProperty("Content-Type", "application/zip")
                    setRequestProperty("X-Kepler-Root-Name", URLEncoder.encode(localRootName, "UTF-8"))
                    setFixedLengthStreamingMode(totalBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                }
                var uploadSent = 0L
                val out = BufferedOutputStream(connection.outputStream)
                FileInputStream(zipFile).use { input ->
                    val buffer = ByteArray(64 * 1024)
                    onProgress(SyncProgress("sending", 50, "Sending state to target device..."))
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        out.write(buffer, 0, read)
                        uploadSent += read
                        if (totalBytes > 0) {
                            val pct = (uploadSent * 100 / totalBytes).toInt().coerceIn(0, 100)
                            onProgress(SyncProgress("sending", 50 + pct * 45 / 100, "Sending state to target device..."))
                        }
                    }
                }
                out.flush()
                out.close()

                val status = connection.responseCode
                val stream = if (status in 200..299) connection.inputStream else connection.errorStream
                val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
                val parsed = try {
                    gson.fromJson(body, SyncTransferResult::class.java)
                } catch (_: Exception) {
                    null
                }
                connection.disconnect()

                if (status != 200 || parsed == null || !parsed.success) {
                    val message = parsed?.message?.takeIf { it.isNotBlank() }
                        ?: "Target rejected transfer (HTTP $status)"
                    onProgress(SyncProgress("error", 0, message))
                    return SyncTransferResult(success = false, message = message)
                }
                val doneMessage = "State transferred to ${targetInfo.name.ifBlank { cleanHost }}. Receiver data was replaced with this device's data."
                onProgress(SyncProgress("done", 100, doneMessage))
                return parsed.copy(
                    targetName = targetInfo.name,
                    targetRootName = targetInfo.rootName,
                    files = fileCount,
                    bytes = totalBytes,
                    message = doneMessage
                )
            } finally {
                try { zipFile.delete() } catch (_: Exception) {}
            }
        } catch (e: Exception) {
            val message = e.message ?: "Transfer failed"
            onProgress(SyncProgress("error", 0, message))
            return SyncTransferResult(success = false, message = message)
        }
    }

    private fun fetchTargetInfo(host: String, port: Int): SyncDeviceInfo {
        val connection = (URL("http://$host:$port/kepler/info").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 6_000
            readTimeout = 8_000
        }
        return try {
            val status = connection.responseCode
            if (status != 200) throw IllegalStateException("Target returned HTTP $status")
            val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            gson.fromJson(body, SyncDeviceInfo::class.java) ?: throw IllegalStateException("Invalid response from target device")
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Exception) {
            throw IllegalStateException("Could not reach target device: ${e.message ?: "connection failed"}")
        } finally {
            connection.disconnect()
        }
    }

    private fun createZip(rootPath: String, destination: File, onProgress: (Int) -> Unit): Int {
        val root = File(rootPath)
        val files = mutableListOf<File>()
        var totalBytes = 0L
        root.walkTopDown().forEach { f ->
            if (f.isFile) {
                files += f
                totalBytes += f.length()
            }
        }
        if (files.isEmpty()) {
            onProgress(100)
            ZipOutputStream(BufferedOutputStream(FileOutputStream(destination))).use { zos ->
                zos.putNextEntry(ZipEntry(".nomedia"))
                zos.closeEntry()
            }
            return 1
        }
        var written = 0L
        var lastPct = -1
        ZipOutputStream(BufferedOutputStream(FileOutputStream(destination))).use { zos ->
            val buffer = ByteArray(64 * 1024)
            for (file in files) {
                val rel = file.relativeTo(root).path.replace(File.separatorChar, '/')
                val entry = ZipEntry(rel)
                zos.putNextEntry(entry)
                FileInputStream(file).use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        zos.write(buffer, 0, read)
                        written += read
                        if (totalBytes > 0) {
                            val pct = (written * 100 / totalBytes).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
                zos.closeEntry()
            }
        }
        onProgress(100)
        return files.size
    }
}
