package sk.streamdeck.app.net

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerialName
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import sk.streamdeck.app.data.AppJson
import sk.streamdeck.app.data.DeckAction
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/** Obálka paketu – pozri docs/PROTOCOL.md. `body` je JSON zakódovaný ako reťazec. */
@Serializable
data class Packet(
    val v: Int,
    val t: String,
    val id: String,
    val ts: Long,
    val dev: String,
    val host: String = "",
    val body: String = "{}",
    val sig: String? = null,
)

@Serializable
private data class ExecBody(
    @SerialName("button_id") val buttonId: String?,
    @SerialName("button_label") val buttonLabel: String?,
    val actions: List<DeckAction>,
)

data class DiscoveredHost(
    val hostUid: String,
    val name: String,
    val address: InetAddress,
    val port: Int,
    val maxV: Int,
    val appVersion: String?,
    val userId: Int,
)

sealed class SendResult {
    data class Ok(val rttMs: Long) : SendResult()
    data class Error(val code: String, val message: String) : SendResult()
}

class DeckUdp(private val context: Context, private val deviceUid: String) {
    companion object {
        const val VERSION = 1
        const val COMMAND_PORT = 51234
        const val DISCOVERY_PORT = 51235
        private val TIMEOUTS = longArrayOf(400, 800, 1200)
        private val rnd = SecureRandom()

        fun newId(): String = ByteArray(8).also { rnd.nextBytes(it) }.joinToString("") { "%02x".format(it) }

        fun signingString(p: Packet) = "${p.v}|${p.t}|${p.id}|${p.ts}|${p.dev}|${p.host}|${p.body}"

        fun sign(p: Packet, secretB64: String): String {
            val mac = Mac.getInstance("HmacSHA256")
            mac.init(SecretKeySpec(Base64.decode(secretB64, Base64.DEFAULT), "HmacSHA256"))
            return Base64.encodeToString(mac.doFinal(signingString(p).toByteArray(Charsets.UTF_8)), Base64.NO_WRAP)
        }

        fun verify(p: Packet, secretB64: String): Boolean {
            val s = p.sig ?: return false
            val given = try { Base64.decode(s, Base64.DEFAULT) } catch (e: Exception) { return false }
            val expected = Base64.decode(sign(p.copy(sig = null), secretB64), Base64.DEFAULT)
            return MessageDigest.isEqual(given, expected)
        }
    }

    private fun now() = System.currentTimeMillis() / 1000

    /** Broadcast DISCOVER a zber odpovedí. */
    suspend fun discover(timeoutMs: Int = 1500, extraTargets: List<InetAddress> = emptyList()): List<DiscoveredHost> = withContext(Dispatchers.IO) {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifi.createMulticastLock("streamdeck-discovery").apply { setReferenceCounted(false) }
        val found = linkedMapOf<String, DiscoveredHost>()
        try {
            lock.acquire()
            DatagramSocket().use { sock ->
                sock.broadcast = true
                sock.soTimeout = 250
                val p = Packet(VERSION, "DISCOVER", newId(), now(), deviceUid, "", "{}")
                val bytes = AppJson.encodeToString(Packet.serializer(), p).toByteArray()
                val targets = (listOf(InetAddress.getByName("255.255.255.255")) + broadcastAddresses() + extraTargets).distinct()
                for (t in targets) {
                    runCatching { sock.send(DatagramPacket(bytes, bytes.size, t, DISCOVERY_PORT)) }
                    if (!t.isAnyBroadcast()) runCatching { sock.send(DatagramPacket(bytes, bytes.size, t, COMMAND_PORT)) }
                }
                val end = System.currentTimeMillis() + timeoutMs
                val buf = ByteArray(65535)
                while (System.currentTimeMillis() < end) {
                    val dp = DatagramPacket(buf, buf.size)
                    try { sock.receive(dp) } catch (e: SocketTimeoutException) { continue }
                    val reply = parse(dp.data, dp.length) ?: continue
                    if (reply.t != "DISCOVER_REPLY") continue
                    val b = runCatching { AppJson.parseToJsonElement(reply.body).jsonObject }.getOrNull() ?: continue
                    val uid = b.str("host_uid") ?: reply.dev
                    found[uid] = DiscoveredHost(
                        hostUid = uid,
                        name = b.str("name") ?: "PC",
                        address = dp.address,
                        port = b["port"]?.jsonPrimitive?.intOrNull ?: COMMAND_PORT,
                        maxV = b["max_v"]?.jsonPrimitive?.intOrNull ?: 1,
                        appVersion = b.str("app_version"),
                        userId = b["user_id"]?.jsonPrimitive?.intOrNull ?: 0,
                    )
                }
            }
        } finally {
            runCatching { lock.release() }
        }
        found.values.toList()
    }

    private fun InetAddress.isAnyBroadcast() = hostAddress?.endsWith(".255") == true

    @Suppress("DEPRECATION")
    private fun broadcastAddresses(): List<InetAddress> = runCatching {
        val wifi = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val dhcp = wifi.dhcpInfo ?: return emptyList()
        if (dhcp.ipAddress == 0) return emptyList()
        val bc = (dhcp.ipAddress and dhcp.netmask) or dhcp.netmask.inv()
        val bytes = ByteArray(4) { i -> (bc shr (i * 8) and 0xFF).toByte() }
        listOf(InetAddress.getByAddress(bytes))
    }.getOrDefault(emptyList())

    /** Odošle EXEC s ACK/retry. */
    suspend fun exec(
        address: InetAddress, port: Int, hostUid: String, secret: String,
        buttonId: String?, label: String?, actions: List<DeckAction>, version: Int = VERSION,
    ): SendResult {
        val body = AppJson.encodeToString(ExecBody.serializer(), ExecBody(buttonId, label, actions))
        return request(address, port, hostUid, secret, "EXEC", body, "ACK", version)
    }

    suspend fun ping(address: InetAddress, port: Int, hostUid: String, secret: String): SendResult =
        request(address, port, hostUid, secret, "PING", "{}", "PONG", VERSION)

    private suspend fun request(
        address: InetAddress, port: Int, hostUid: String, secret: String,
        type: String, body: String, expect: String, version: Int,
    ): SendResult = withContext(Dispatchers.IO) {
        val unsigned = Packet(minOf(version, VERSION), type, newId(), now(), deviceUid, hostUid, body)
        val packet = unsigned.copy(sig = sign(unsigned, secret))
        val bytes = AppJson.encodeToString(Packet.serializer(), packet).toByteArray()
        if (bytes.size > 60000) return@withContext SendResult.Error("TOO_LARGE", "Príkaz je príliš veľký")
        val started = System.currentTimeMillis()
        DatagramSocket().use { sock ->
            val target = InetSocketAddress(address, port)
            val buf = ByteArray(65535)
            for (timeout in TIMEOUTS) {
                sock.send(DatagramPacket(bytes, bytes.size, target))
                sock.soTimeout = timeout.toInt()
                val deadline = System.currentTimeMillis() + timeout
                while (System.currentTimeMillis() < deadline) {
                    val dp = DatagramPacket(buf, buf.size)
                    try { sock.receive(dp) } catch (e: SocketTimeoutException) { break }
                    val r = parse(dp.data, dp.length) ?: continue
                    val rb = runCatching { AppJson.parseToJsonElement(r.body).jsonObject }.getOrNull() ?: continue
                    if (rb.str("ref") != packet.id) continue
                    if (r.t == "ERROR") {
                        return@withContext SendResult.Error(rb.str("code") ?: "ERROR", rb.str("message") ?: "Chyba")
                    }
                    if (!verify(r, secret)) return@withContext SendResult.Error("BAD_SIGNATURE", "Odpoveď hosta má neplatný podpis")
                    if (r.t == expect) {
                        val ok = rb["ok"]?.jsonPrimitive?.booleanOrNull ?: true
                        return@withContext if (ok) SendResult.Ok(System.currentTimeMillis() - started)
                        else SendResult.Error(rb.str("error") ?: "FAILED", rb.str("error") ?: "Zlyhalo")
                    }
                }
            }
        }
        SendResult.Error("TIMEOUT", "PC neodpovedá – je spustená Windows aplikácia a ste v rovnakej sieti?")
    }

    private fun parse(data: ByteArray, len: Int): Packet? =
        runCatching { AppJson.decodeFromString(Packet.serializer(), String(data, 0, len, Charsets.UTF_8)) }.getOrNull()

    private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.content?.takeIf { it != "null" }
}
