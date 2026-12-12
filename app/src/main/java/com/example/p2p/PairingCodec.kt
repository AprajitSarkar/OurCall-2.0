package com.example.p2p

import android.util.Base64
import com.example.crypto.CryptoManager
import org.json.JSONObject
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import kotlin.math.abs

data class PairingPayload(
    val pairCode: String,
    val deviceId: String,
    val username: String,
    val publicKeyBase64: String,
    val hostAddress: String,
    val port: Int,
    val timestamp: Long,
    val signature: String
)

data class RoomQrPayload(
    val roomCode: String,
    val hostDeviceId: String,
    val hostUsername: String,
    val hostPublicKeyBase64: String,
    val hostAddress: String,
    val hostPort: Int,
    val timestamp: Long,
    val signature: String
)

/**
 * Encodes and verifies cryptographically signed payloads into:
 * 1) 5-digit pairing codes
 * 2) Base64Url Pair QR URIs ("ourcall://pair?d=...")
 * 3) Base64Url Room QR URIs ("ourcall://room?d=...") for instant room join
 */
object PairingCodec {

    const val PAIR_URI_PREFIX = "ourcall://pair?d="
    const val ROOM_URI_PREFIX = "ourcall://room?d="
    const val COMPACT_PAIR_PREFIX = "ourcall://p/"
    const val COMPACT_ROOM_PREFIX = "ourcall://r/"
    const val COMPACT_CALL_PREFIX = "ourcall://c/"

    fun encodeCompactPairUri(pairCode: String, username: String): String {
        val cleanCode = pairCode.trim()
        val cleanUser = username.trim().removePrefix("@")
        return if (cleanUser.isNotBlank()) {
            "$COMPACT_PAIR_PREFIX$cleanCode/$cleanUser"
        } else {
            "$COMPACT_PAIR_PREFIX$cleanCode"
        }
    }

    fun parseCompactPairUri(raw: String): Pair<String, String?>? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith(COMPACT_PAIR_PREFIX, ignoreCase = true)) return null
        val body = trimmed.substring(COMPACT_PAIR_PREFIX.length).trim('/')
        if (body.isBlank()) return null
        val parts = body.split('/')
        val code = parts.getOrNull(0)?.trim().orEmpty()
        val user = parts.getOrNull(1)?.trim()?.removePrefix("@")?.takeIf { it.isNotBlank() }
        if (!code.matches(Regex("^\\d{5}$")) && user.isNullOrBlank()) return null
        return code to user
    }

    fun encodeCompactRoomUri(roomCode: String): String = "$COMPACT_ROOM_PREFIX${roomCode.trim()}"

    fun parseCompactRoomUri(raw: String): String? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith(COMPACT_ROOM_PREFIX, ignoreCase = true)) return null
        val code = trimmed.substring(COMPACT_ROOM_PREFIX.length).trim().trim('/')
        return code.takeIf { it.length >= 4 && it.all { ch -> ch.isDigit() } }
    }

    fun encodeCompactCallUri(shortCallCode: String): String = "$COMPACT_CALL_PREFIX${shortCallCode.trim()}"

    fun parseCompactCallUri(raw: String): String? {
        val trimmed = raw.trim()
        if (!trimmed.startsWith(COMPACT_CALL_PREFIX, ignoreCase = true)) return null
        val code = trimmed.substring(COMPACT_CALL_PREFIX.length).trim().trim('/')
        return code.takeIf { it.matches(Regex("^\\d{6}$")) }
    }

    fun generateFiveDigitCode(seed: String = "${System.nanoTime()}"): String {
        val num = abs(seed.hashCode()) % 90000 + 10000
        return num.toString()
    }

    fun getLocalIpv4Address(): String {
        return try {
            var fallback: String? = null
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val name = iface.name.lowercase()
                val isWifiOrHotspot = name.contains("wlan") || name.contains("ap") || name.contains("swlan") || name.contains("eth")
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (!addr.isLoopbackAddress && addr is Inet4Address) {
                        val ip = addr.hostAddress ?: continue
                        if (isWifiOrHotspot) return ip
                        if (fallback == null) fallback = ip
                    }
                }
            }
            fallback ?: "127.0.0.1"
        } catch (_: Exception) {
            "127.0.0.1"
        }
    }

    /**
     * Returns all active IPv4 subnet broadcast addresses (plus 255.255.255.255)
     * so offline Wi-Fi routers and mobile hotspots work reliably without internet!
     */
    fun getAllBroadcastAddresses(): List<InetAddress> {
        val results = LinkedHashSet<InetAddress>()
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces()
            while (interfaces != null && interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                iface.interfaceAddresses.forEach { ia ->
                    ia.broadcast?.let { if (it is Inet4Address) results.add(it) }
                }
            }
        } catch (_: Exception) {
        }
        try {
            results.add(InetAddress.getByName("255.255.255.255"))
        } catch (_: Exception) {
        }
        return results.toList()
    }

    fun encodeSignedPairUri(
        pairCode: String,
        deviceId: String,
        username: String,
        publicKeyBase64: String,
        privateKeyBase64: String,
        hostAddress: String,
        port: Int
    ): String {
        val ts = System.currentTimeMillis()
        val canonical = "$pairCode|$deviceId|$username|$hostAddress|$port|$ts"
        val sig = CryptoManager.signPayload(privateKeyBase64, canonical)
        val json = JSONObject().apply {
            put("c", pairCode)
            put("d", deviceId)
            put("u", username)
            put("k", publicKeyBase64)
            put("h", hostAddress)
            put("p", port)
            put("t", ts)
            put("s", sig)
        }.toString()
        val encoded = Base64.encodeToString(
            json.toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        return "$PAIR_URI_PREFIX$encoded"
    }

    fun decodeAndVerifyPairUri(raw: String): PairingPayload? {
        return try {
            val trimmed = raw.trim()
            if (!trimmed.startsWith(PAIR_URI_PREFIX)) return null
            val encoded = trimmed.removePrefix(PAIR_URI_PREFIX)
            val jsonStr = String(
                Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP),
                Charsets.UTF_8
            )
            val obj = JSONObject(jsonStr)
            val pairCode = obj.getString("c")
            val deviceId = obj.getString("d")
            val username = obj.getString("u")
            val publicKey = obj.getString("k")
            val host = obj.getString("h")
            val port = obj.getInt("p")
            val ts = obj.getLong("t")
            val sig = obj.getString("s")

            val canonical = "$pairCode|$deviceId|$username|$host|$port|$ts"
            if (!CryptoManager.verifySignature(publicKey, canonical, sig)) return null

            PairingPayload(
                pairCode = pairCode,
                deviceId = deviceId,
                username = username,
                publicKeyBase64 = publicKey,
                hostAddress = host,
                port = port,
                timestamp = ts,
                signature = sig
            )
        } catch (_: Exception) {
            null
        }
    }

    fun encodeSignedRoomUri(
        roomCode: String,
        hostDeviceId: String,
        hostUsername: String,
        hostPublicKeyBase64: String,
        privateKeyBase64: String,
        hostAddress: String,
        hostPort: Int
    ): String {
        val ts = System.currentTimeMillis()
        val canonical = "ROOM|$roomCode|$hostDeviceId|$hostUsername|$hostAddress|$hostPort|$ts"
        val sig = CryptoManager.signPayload(privateKeyBase64, canonical)
        val json = JSONObject().apply {
            put("r", roomCode)
            put("d", hostDeviceId)
            put("u", hostUsername)
            put("k", hostPublicKeyBase64)
            put("h", hostAddress)
            put("p", hostPort)
            put("t", ts)
            put("s", sig)
        }.toString()
        val encoded = Base64.encodeToString(
            json.toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        return "$ROOM_URI_PREFIX$encoded"
    }

    fun decodeAndVerifyRoomUri(raw: String): RoomQrPayload? {
        return try {
            val trimmed = raw.trim()
            if (!trimmed.startsWith(ROOM_URI_PREFIX)) return null
            val encoded = trimmed.removePrefix(ROOM_URI_PREFIX)
            val jsonStr = String(
                Base64.decode(encoded, Base64.URL_SAFE or Base64.NO_WRAP),
                Charsets.UTF_8
            )
            val obj = JSONObject(jsonStr)
            val roomCode = obj.getString("r")
            val hostDeviceId = obj.getString("d")
            val hostUsername = obj.getString("u")
            val hostPublicKey = obj.getString("k")
            val hostAddress = obj.getString("h")
            val hostPort = obj.getInt("p")
            val ts = obj.getLong("t")
            val sig = obj.getString("s")

            val canonical = "ROOM|$roomCode|$hostDeviceId|$hostUsername|$hostAddress|$hostPort|$ts"
            if (!CryptoManager.verifySignature(hostPublicKey, canonical, sig)) return null

            RoomQrPayload(
                roomCode = roomCode,
                hostDeviceId = hostDeviceId,
                hostUsername = hostUsername,
                hostPublicKeyBase64 = hostPublicKey,
                hostAddress = hostAddress,
                hostPort = hostPort,
                timestamp = ts,
                signature = sig
            )
        } catch (_: Exception) {
            null
        }
    }
}
