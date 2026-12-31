package com.khumam.gbaduo.transfer

import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import kotlin.concurrent.thread

/**
 * Moves one game's saves between two devices on the same network, straight from one to the other. The device with its
 * Transfer page open waits ([TransferHost]); the other finds it and asks ([TransferClient]), for either direction.
 *
 * The waiting one is always a phone or tablet: Windows lets a program ask out but not be asked without the player
 * changing its firewall. A device that asks for the first time has to be allowed on the waiting one's screen, and is
 * known from then on by a key it made up for itself.
 *
 * A connection carries one request: a line of JSON, an answer the same way, then for GET and PUT the files ([SaveFiles.write]).
 */
internal object TransferWire {
    const val PORT = 47823
    /** Both devices need the same; a change to what is sent makes it one higher. */
    const val VERSION = 1
    const val FIND = "vintage-duo-plus transfer: who is there?"
    const val HERE = "vintage-duo-plus transfer: "

    const val INFO = "info"
    const val GET = "get"
    const val PUT = "put"

    const val CONNECT_MS = 4_000
    const val READ_MS = 20_000
    /** For someone to pick up the other device and allow it, or for its game to be closed. */
    const val PATIENT_MS = 90_000

    /** How far this device's clock is ahead of the one that said [now]. A few seconds are only the way here. */
    fun clockAhead(now: Long): Long = (System.currentTimeMillis() - now).let { if (kotlin.math.abs(it) < 5_000) 0 else it }

    fun hash(key: String): String = MessageDigest.getInstance("SHA-256").digest(key.toByteArray()).joinToString("") { "%02x".format(it) }

    /** This device's addresses on its networks, with each network's own address for everyone. */
    fun networks(): List<Pair<InetAddress, InetAddress?>> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList().filter { it.isUp && !it.isLoopback }
            .flatMap { it.interfaceAddresses }.filter { it.address is Inet4Address }.map { it.address to it.broadcast }
    }.getOrDefault(emptyList())
}

/** Which game a transfer is about: the same on every device, whatever its file is called. */
data class TransferGame(val platform: String, val crc32: Long, val title: String, val code: String) {
    fun toJson(): JSONObject = JSONObject().put("platform", platform).put("crc32", crc32).put("title", title).put("code", code)

    companion object {
        fun of(json: JSONObject) = TransferGame(json.getString("platform"), json.getLong("crc32"), json.optString("title"), json.optString("code"))
    }
}

/** Something to tell the player, in words for them. */
class TransferProblem(message: String) : IOException(message)

/** The device that waits, while its page is open. [start] once, then [close]. */
class TransferHost(private val name: String, private val saves: Saves) {

    /** The device's saves. Called on the connection's own thread; all may take their time. */
    interface Saves {
        /** Whether this device was allowed before: by the hash of its key. */
        fun knows(keyHash: String): Boolean
        /** Asks the player, and remembers a yes. */
        fun allow(deviceName: String, keyHash: String): Boolean
        /** Gets what is on the disk up to date: a game that is open in the background writes its save. */
        fun prepare(game: TransferGame): SaveFiles
        /** Replaces the game's saves, and closes it first if it is open. */
        fun replace(game: TransferGame, files: SaveFiles, received: SaveFiles.Incoming)
        /** For the page to show. */
        fun says(text: String)
    }

    private var server: ServerSocket? = null
    private var finder: DatagramSocket? = null
    @Volatile private var closed = false
    /** One transfer at a time. */
    private val turn = Any()

    /** Throws when the network can't be used. */
    fun start() {
        // Another copy of the app may have the usual port: the answer to a search tells which one this is.
        val server = runCatching { ServerSocket(TransferWire.PORT) }.getOrElse { ServerSocket(0) }.also { this.server = it }
        thread(name = "transfer-host", isDaemon = true) {
            while (!closed) {
                val socket = try { server.accept() } catch (e: IOException) { break }
                thread(name = "transfer", isDaemon = true) { runCatching { socket.use(::serve) } }
            }
        }
        val finder = runCatching {
            DatagramSocket(null).apply { reuseAddress = true; broadcast = true; bind(InetSocketAddress(TransferWire.PORT)) }
        }.getOrNull() ?: return   // found by its address then
        this.finder = finder
        thread(name = "transfer-found", isDaemon = true) {
            val packet = DatagramPacket(ByteArray(256), 256)
            val answer = (TransferWire.HERE + JSONObject().put("name", name).put("port", server.localPort)).toByteArray()
            while (!closed) {
                try {
                    packet.length = 256
                    finder.receive(packet)
                    if (String(packet.data, 0, packet.length) == TransferWire.FIND) finder.send(DatagramPacket(answer, answer.size, packet.socketAddress))
                } catch (e: IOException) { if (finder.isClosed) break }
            }
        }
    }

    /** What to type on the other device when it doesn't find this one. */
    fun address(): String? {
        val port = server?.localPort ?: return null
        val own = TransferWire.networks().map { it.first }.sortedByDescending { it.isSiteLocalAddress }.firstOrNull()?.hostAddress ?: return null
        return if (port == TransferWire.PORT) own else "$own:$port"
    }

    fun close() {
        closed = true
        runCatching { server?.close() }
        runCatching { finder?.close() }
    }

    private fun serve(socket: Socket) {
        socket.soTimeout = TransferWire.READ_MS
        val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
        val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
        fun answer(json: JSONObject) { output.writeUTF(json.put("version", TransferWire.VERSION).toString()); output.flush() }
        try {
            val asked = JSONObject(input.readUTF())
            if (asked.optInt("version") != TransferWire.VERSION) throw TransferProblem("Update Vintage Duo Plus on both devices first.")
            val device = asked.getString("name").filter { !it.isISOControl() }.take(40).ifBlank { "A device" }
            val key = TransferWire.hash(asked.getString("key"))
            synchronized(turn) {
                if (closed) throw TransferProblem("$name isn't waiting any more.")
                if (!saves.knows(key) && !saves.allow(device, key)) throw TransferProblem("$name didn't allow it.")
                val game = TransferGame.of(asked.getJSONObject("game"))
                when (asked.getString("ask")) {
                    TransferWire.INFO -> {
                        val files = saves.prepare(game)
                        answer(JSONObject().put("ok", true).put("name", name).put("has", files.summary().toJson()).put("now", System.currentTimeMillis()))
                    }
                    TransferWire.GET -> {
                        val files = saves.prepare(game)
                        if (files.summary().isEmpty) throw TransferProblem("$name has no saves for this game.")
                        saves.says("Sending ${game.title} to $device…")
                        answer(JSONObject().put("ok", true).put("now", System.currentTimeMillis()))
                        files.write(output)
                        saves.says("${game.title}: sent to $device.")
                    }
                    TransferWire.PUT -> {
                        val ahead = TransferWire.clockAhead(asked.getLong("now"))
                        val files = saves.prepare(game)
                        saves.says("Getting ${game.title} from $device…")
                        answer(JSONObject().put("ok", true))
                        val received = files.receive(input, ahead)
                        try { saves.replace(game, files, received) } finally { files.discard() }
                        // First what counts: if this doesn't reach the other device, the saves are here all the same.
                        saves.says("${game.title}: now has the saves of $device.")
                        answer(JSONObject().put("ok", true))
                    }
                    else -> throw TransferProblem("Update Vintage Duo Plus on both devices first.")
                }
            }
        } catch (e: Exception) {
            val why = (e as? TransferProblem)?.message ?: "Something went wrong on $name, and its saves are as they were (${e.message ?: e.javaClass.simpleName})."
            if (e !is TransferProblem) saves.says("The transfer didn't work, and the saves here are as they were.")
            answer(JSONObject().put("ok", false).put("why", why))
        }
    }
}

/** The device that asks. Every call blocks; a [TransferProblem] says what to tell the player. */
class TransferClient(private val name: String, private val key: String) {

    data class Found(val name: String, val address: InetSocketAddress)

    /** What the waiting device has, by this device's clock. */
    data class Info(val name: String, val has: SaveSummary)

    /** Looks once, for [ms]: the devices that wait on this network. [also]: one that was found or typed before. */
    fun find(ms: Int = 1_000, also: InetSocketAddress? = null): List<Found> {
        val found = LinkedHashMap<InetSocketAddress, Found>()
        DatagramSocket().use { socket ->
            socket.broadcast = true
            val ask = TransferWire.FIND.toByteArray()
            val everyone = TransferWire.networks().mapNotNull { it.second } + InetAddress.getByName("255.255.255.255") + listOfNotNull(also?.address)
            for (to in everyone.distinct()) runCatching { socket.send(DatagramPacket(ask, ask.size, to, TransferWire.PORT)) }
            val until = System.nanoTime() + ms * 1_000_000L
            val own = TransferWire.networks().map { it.first }
            while (true) {
                val left = ((until - System.nanoTime()) / 1_000_000).toInt()
                if (left <= 0) break
                socket.soTimeout = left
                val packet = DatagramPacket(ByteArray(512), 512)
                try { socket.receive(packet) } catch (e: SocketTimeoutException) { break }
                val text = String(packet.data, 0, packet.length)
                if (!text.startsWith(TransferWire.HERE) || packet.address in own) continue
                runCatching {
                    val json = JSONObject(text.removePrefix(TransferWire.HERE))
                    val address = InetSocketAddress(packet.address, json.getInt("port"))
                    found[address] = Found(json.getString("name").filter { !it.isISOControl() }.take(40), address)
                }
            }
        }
        return found.values.toList()
    }

    fun info(to: InetSocketAddress, game: TransferGame): Info = ask(to, game, TransferWire.INFO) { answer, _, _ ->
        Info(answer.getString("name"), SaveSummary.of(answer.getJSONObject("has")).shifted(TransferWire.clockAhead(answer.getLong("now"))))
    }

    /** Fetches the other device's saves; [into] keeps its own until [SaveFiles.replace]. */
    fun get(to: InetSocketAddress, game: TransferGame, into: SaveFiles, progress: (Long) -> Unit = {}): SaveFiles.Incoming =
        ask(to, game, TransferWire.GET) { answer, input, _ -> into.receive(input, TransferWire.clockAhead(answer.getLong("now")), progress) }

    /** Sends [from], which replaces the other device's. */
    fun put(to: InetSocketAddress, game: TransferGame, from: SaveFiles, progress: (Long) -> Unit = {}) = ask(to, game, TransferWire.PUT) { _, input, output ->
        from.write(output, progress)
        output.flush()
        check(JSONObject(input.readUTF()))
    }

    private fun check(answer: JSONObject) {
        if (!answer.optBoolean("ok")) throw TransferProblem(answer.optString("why").ifEmpty { "The other device couldn't do it." })
    }

    private fun <T> ask(to: InetSocketAddress, game: TransferGame, what: String, then: (JSONObject, DataInputStream, DataOutputStream) -> T): T {
        try {
            Socket().use { socket ->
                socket.connect(to, TransferWire.CONNECT_MS)
                socket.soTimeout = TransferWire.PATIENT_MS
                val input = DataInputStream(BufferedInputStream(socket.getInputStream()))
                val output = DataOutputStream(BufferedOutputStream(socket.getOutputStream()))
                output.writeUTF(JSONObject().put("version", TransferWire.VERSION).put("ask", what).put("name", name).put("key", key)
                    .put("game", game.toJson()).put("now", System.currentTimeMillis()).toString())
                output.flush()
                val answer = JSONObject(input.readUTF())
                check(answer)
                return then(answer, input, output)
            }
        } catch (e: TransferProblem) {
            throw e
        } catch (e: Exception) {
            throw TransferProblem(when (e) {
                is java.net.ConnectException, is java.net.NoRouteToHostException -> "The other device can't be reached. Its Transfer saves page has to stay open."
                is SocketTimeoutException -> "The other device doesn't answer. Check that its Transfer saves page is open and both are on the same Wi-Fi."
                else -> "The transfer was cut off (${e.message ?: e.javaClass.simpleName})."
            })
        }
    }

    companion object {
        /** "192.168.1.20", with ":port" when it isn't the usual one; null for anything else. */
        fun address(typed: String): InetSocketAddress? {
            val match = Regex("""(\d{1,3}(?:\.\d{1,3}){3})(?::(\d{1,5}))?""").matchEntire(typed.trim()) ?: return null
            val (host, port) = match.destructured
            if (host.split('.').any { it.toInt() > 255 }) return null
            return InetSocketAddress(InetAddress.getByName(host), port.toIntOrNull()?.takeIf { it in 1..65535 } ?: if (port.isEmpty()) TransferWire.PORT else return null)
        }
    }
}
