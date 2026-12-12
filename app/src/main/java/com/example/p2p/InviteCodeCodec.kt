package com.example.p2p

import android.graphics.Bitmap
import android.graphics.Color
import android.util.Base64
import com.example.crypto.CryptoManager
import com.example.data.local.CallType
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Compresses, cryptographically signs, and encodes WebRTC SDP + Identity handshakes into
 * compact serverless PulseCall Invite Codes ("PC1:...") and scannable QR codes.
 *
 * Zero server required: two phones on completely different networks can exchange this code
 * (in person via QR or over any messaging channel) and establish a verified 1-to-1 DTLS-SRTP
 * WebRTC tunnel directly between them.
 */
object InviteCodeCodec {

    private const val PREFIX = "PC1:"

    fun encodeSignedInvite(
        kind: InviteKind,
        callId: String,
        callType: CallType,
        deviceId: String,
        username: String,
        publicKeyBase64: String,
        privateKeyBase64: String,
        sdp: String
    ): String {
        val dtlsFp = CryptoManager.extractDtlsFingerprint(sdp)
        val canonicalToSign = "$kind|$callId|$callType|$deviceId|$username|$dtlsFp|${sdp.hashCode()}"
        val signature = CryptoManager.signPayload(privateKeyBase64, canonicalToSign)

        val json = JSONObject().apply {
            put("k", kind.name)
            put("c", callId)
            put("t", callType.name)
            put("d", deviceId)
            put("u", username)
            put("p", publicKeyBase64)
            put("f", dtlsFp)
            put("s", sdp)
            put("g", signature)
        }.toString()

        val compressed = ByteArrayOutputStream().use { bos ->
            GZIPOutputStream(bos).use { gzip ->
                gzip.write(json.toByteArray(Charsets.UTF_8))
            }
            bos.toByteArray()
        }
        val encoded = Base64.encodeToString(
            compressed,
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        return "$PREFIX$encoded"
    }

    /**
     * Decodes and cryptographically verifies a PulseCall Invite Code.
     * Returns null if malformed or if the ECDSA signature / DTLS fingerprint does not verify.
     */
    fun decodeAndVerifyInvite(rawCode: String): ServerlessInvitePayload? {
        return try {
            val cleaned = rawCode.trim()
            if (!cleaned.startsWith(PREFIX)) return null
            val body = cleaned.removePrefix(PREFIX)
            val compressed = Base64.decode(body, Base64.URL_SAFE or Base64.NO_WRAP)
            val jsonStr = GZIPInputStream(ByteArrayInputStream(compressed)).bufferedReader(Charsets.UTF_8).use {
                it.readText()
            }
            val obj = JSONObject(jsonStr)
            val kind = InviteKind.entries.firstOrNull { it.name == obj.getString("k") } ?: return null
            val callId = obj.getString("c")
            val callType = CallType.entries.firstOrNull { it.name == obj.getString("t") } ?: CallType.VIDEO
            val deviceId = obj.getString("d")
            val username = obj.getString("u")
            val publicKey = obj.getString("p")
            val dtlsFp = obj.optString("f", "")
            val sdp = obj.getString("s")
            val signature = obj.getString("g")

            // Verify embedded DTLS fingerprint matches the SDP verbatim
            val actualFp = CryptoManager.extractDtlsFingerprint(sdp)
            if (dtlsFp.isNotBlank() && actualFp.isNotBlank() && !dtlsFp.equals(actualFp, ignoreCase = true)) {
                return null
            }

            val canonicalToVerify = "$kind|$callId|$callType|$deviceId|$username|$dtlsFp|${sdp.hashCode()}"
            val validSig = CryptoManager.verifySignature(publicKey, canonicalToVerify, signature)
            if (!validSig) return null

            ServerlessInvitePayload(
                kind = kind,
                callId = callId,
                callType = callType,
                deviceId = deviceId,
                username = username,
                publicKeyBase64 = publicKey,
                sdp = sdp,
                dtlsFingerprint = actualFp.ifBlank { dtlsFp },
                signature = signature
            )
        } catch (_: Exception) {
            null
        }
    }

    fun generateQrBitmap(content: String, sizePx: Int = 768): Bitmap? {
        return try {
            val ecLevel = if (content.length <= 120) ErrorCorrectionLevel.M else ErrorCorrectionLevel.L
            val hints = mapOf(
                EncodeHintType.ERROR_CORRECTION to ecLevel,
                EncodeHintType.MARGIN to 1,
                EncodeHintType.CHARACTER_SET to "UTF-8"
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val pixels = IntArray(sizePx * sizePx)
            for (y in 0 until sizePx) {
                val offset = y * sizePx
                for (x in 0 until sizePx) {
                    pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
            }
        } catch (_: Exception) {
            null
        }
    }
}
