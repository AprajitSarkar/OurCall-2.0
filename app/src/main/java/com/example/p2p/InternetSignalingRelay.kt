package com.example.p2p

import android.util.Base64
import android.util.Log
import com.example.diagnostics.AppDiagnosticsLogger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.BufferedReader
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Zero-config, end-to-end encrypted HTTPS Signaling Relay fallback (`https://ntfy.sh`).
 *
 * - Same Wi-Fi / hotspot WITHOUT internet continues to use direct LAN TCP + UDP (< 10ms).
 * - Whenever devices are on different networks (e.g., Emulator ↔ Real Phone, Wi-Fi ↔ 5G) or
 *   when LAN TCP cannot reach the peer's IP, this relay delivers already ECDSA-signed and
 *   ECDH/AES-256-GCM encrypted OurCall signaling envelopes in < 300ms over HTTPS SSE.
 * - Topics are unguessable 128-bit SHA-256 hashes of the target deviceId or roomCode.
 * - Completely silent and low-power when offline (exponential backoff without spamming logs).
 */
class InternetSignalingRelay(
    private val scope: CoroutineScope,
    private val onEnvelopeReceived: suspend (rawEnvelopeJson: String) -> Unit
) {
    companion object {
        private const val TAG = "InternetRelay"
        private const val BASE_URL = "https://ntfy.sh"
        private const val COMPRESSED_PREFIX = "OCZ1:"
        private const val CONNECT_TIMEOUT_MS = 6000
        private const val POST_READ_TIMEOUT_MS = 6000
        private const val STREAM_READ_TIMEOUT_MS = 75_000

        fun topicForDevice(deviceId: String): String {
            return "oc_v1_" + sha256Hex("ourcall:inbox:v1:$deviceId").take(32)
        }

        fun topicForRoom(roomCode: String): String {
            return "oc_r1_" + sha256Hex("ourcall:room:v1:${roomCode.trim()}").take(28)
        }

        private fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            val sb = StringBuilder(digest.size * 2)
            for (b in digest) {
                sb.append(String.format("%02x", b))
            }
            return sb.toString()
        }

        fun encodeWirePayload(rawJson: String): String {
            if (rawJson.length <= 3200) return rawJson
            return try {
                val baos = ByteArrayOutputStream()
                GZIPOutputStream(baos).use { it.write(rawJson.toByteArray(Charsets.UTF_8)) }
                COMPRESSED_PREFIX + Base64.encodeToString(baos.toByteArray(), Base64.NO_WRAP)
            } catch (_: Exception) {
                rawJson
            }
        }

        fun decodeWirePayload(wire: String): String {
            if (!wire.startsWith(COMPRESSED_PREFIX)) return wire
            return try {
                val compressed = Base64.decode(wire.removePrefix(COMPRESSED_PREFIX), Base64.NO_WRAP)
                GZIPInputStream(ByteArrayInputStream(compressed)).bufferedReader(Charsets.UTF_8).use {
                    it.readText()
                }
            } catch (_: Exception) {
                wire
            }
        }
    }

    private var inboxJob: Job? = null
    private var roomJob: Job? = null
    private var activeDeviceId: String? = null
    private var activeRoomCode: String? = null
    @Volatile
    private var activeInboxConn: HttpURLConnection? = null
    @Volatile
    private var activeRoomConn: HttpURLConnection? = null

    fun startInbox(myDeviceId: String) {
        if (myDeviceId.isBlank()) return
        if (activeDeviceId == myDeviceId && inboxJob?.isActive == true) return
        stopInbox()
        activeDeviceId = myDeviceId
        val topic = topicForDevice(myDeviceId)
        inboxJob = scope.launch(Dispatchers.IO) {
            runSubscriptionLoop(topic = topic, isRoom = false)
        }
    }

    fun subscribeRoom(roomCode: String) {
        val clean = roomCode.trim()
        if (clean.isBlank()) return
        if (activeRoomCode == clean && roomJob?.isActive == true) return
        unsubscribeRoom()
        activeRoomCode = clean
        val topic = topicForRoom(clean)
        roomJob = scope.launch(Dispatchers.IO) {
            runSubscriptionLoop(topic = topic, isRoom = true)
        }
    }

    fun unsubscribeRoom() {
        activeRoomCode = null
        roomJob?.cancel()
        roomJob = null
        try {
            activeRoomConn?.disconnect()
        } catch (_: Exception) {
        }
        activeRoomConn = null
    }

    fun stopAll() {
        stopInbox()
        unsubscribeRoom()
    }

    private fun stopInbox() {
        activeDeviceId = null
        inboxJob?.cancel()
        inboxJob = null
        try {
            activeInboxConn?.disconnect()
        } catch (_: Exception) {
        }
        activeInboxConn = null
    }

    fun publishToDevice(targetDeviceId: String, rawEnvelopeJson: String): Boolean {
        if (targetDeviceId.isBlank()) return false
        return publishToTopic(topicForDevice(targetDeviceId), rawEnvelopeJson)
    }

    fun publishToRoom(roomCode: String, rawEnvelopeJson: String): Boolean {
        if (roomCode.isBlank()) return false
        return publishToTopic(topicForRoom(roomCode), rawEnvelopeJson)
    }

    private fun publishToTopic(topic: String, rawEnvelopeJson: String): Boolean {
        val body = encodeWirePayload(rawEnvelopeJson)
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL("$BASE_URL/$topic").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                doOutput = true
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = POST_READ_TIMEOUT_MS
                setRequestProperty("Content-Type", "text/plain; charset=utf-8")
                setRequestProperty("Cache", "yes")
                setRequestProperty("User-Agent", "OurCall-Relay/1.3")
            }
            conn.outputStream.use { out ->
                out.write(body.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                Log.w(TAG, "Relay publish to $topic returned HTTP $code (wireLen=${body.length})")
            }
            code in 200..299
        } catch (e: Exception) {
            Log.d(TAG, "Relay publish to $topic skipped/failed: ${e.message}")
            false
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun runSubscriptionLoop(topic: String, isRoom: Boolean) {
        var backoffMs = 2_000L
        var lastEventId: String? = null
        while (scope.isActive) {
            var conn: HttpURLConnection? = null
            try {
                val sinceParam = if (lastEventId != null) lastEventId else "90s"
                val urlStr = "$BASE_URL/$topic/json?since=$sinceParam"
                conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = STREAM_READ_TIMEOUT_MS
                    setRequestProperty("Accept", "application/x-ndjson")
                    setRequestProperty("User-Agent", "OurCall-Relay/1.3")
                }
                if (isRoom) activeRoomConn = conn else activeInboxConn = conn

                val code = conn.responseCode
                if (code in 200..299) {
                    backoffMs = 2_000L
                    BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8)).use { reader ->
                        while (scope.isActive) {
                            val line = reader.readLine() ?: break
                            if (line.isBlank()) continue
                            val evt = runCatching { JSONObject(line) }.getOrNull() ?: continue
                            val evtId = evt.optString("id", "")
                            if (evtId.isNotBlank()) lastEventId = evtId
                            if (evt.optString("event", "") == "message") {
                                val rawMsg = evt.optString("message", "")
                                if (rawMsg.isNotBlank()) {
                                    val decoded = decodeWirePayload(rawMsg)
                                    scope.launch(Dispatchers.IO) {
                                        runCatching { onEnvelopeReceived(decoded) }
                                    }
                                }
                            }
                        }
                    }
                } else {
                    delay(backoffMs)
                    backoffMs = (backoffMs * 2).coerceAtMost(20_000L)
                }
            } catch (e: Exception) {
                if (!scope.isActive) break
                delay(backoffMs)
                backoffMs = (backoffMs * 2).coerceAtMost(20_000L)
            } finally {
                try {
                    conn?.disconnect()
                } catch (_: Exception) {
                }
                if (isRoom && activeRoomConn === conn) activeRoomConn = null
                if (!isRoom && activeInboxConn === conn) activeInboxConn = null
            }
        }
    }
}
