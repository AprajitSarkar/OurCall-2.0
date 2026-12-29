package com.example.ui.components

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Patterns
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration

private const val LINK_ANNOTATION_TAG = "chat_safe_link"
private val ALLOWED_WEB_SCHEMES = setOf("http", "https")
private val SCHEME_PREFIX_REGEX = Regex("""([a-zA-Z][a-zA-Z0-9+.-]*):$""")
private val RAW_SCHEME_REGEX = Regex("""^([a-zA-Z][a-zA-Z0-9+.-]*):""")
private val TRAILING_PUNCT_CHARS = setOf('.', ',', ';', ':', '!', '?', '\'', '"')

data class DetectedChatLink(
    val start: Int,
    val end: Int,
    val displayText: String,
    val safeUri: String
)

/**
 * Returns a high-contrast, classic blue link color tuned for readability across
 * every OurCall light and dark theme preset.
 */
@Composable
fun rememberChatLinkColor(onTranslucentDarkBubble: Boolean = false): Color {
    if (onTranslucentDarkBubble) return Color(0xFF7DD3FC)
    val isDarkSurface = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return if (isDarkSurface) Color(0xFF58B4FF) else Color(0xFF0369A1)
}

/**
 * Detects clickable web URLs and email addresses inside chat text while blocking
 * unsafe URI schemes (e.g. javascript:, data:, file:, content:, intent:, vbscript:).
 */
fun detectSafeChatLinks(text: String): List<DetectedChatLink> {
    if (text.length < 4 || (!text.contains('.') && !text.contains('@') && !text.contains("://"))) {
        return emptyList()
    }

    val results = mutableListOf<DetectedChatLink>()

    // 1. Match email addresses first so WEB_URL doesn't match the domain portion after '@'
    val emailMatcher = Patterns.EMAIL_ADDRESS.matcher(text)
    while (emailMatcher.find()) {
        val rawStart = emailMatcher.start()
        val rawEnd = emailMatcher.end()
        if (rawStart < 0 || rawEnd <= rawStart) continue
        val email = text.substring(rawStart, rawEnd)
        val safeUri = normalizeAndValidateSafeLink("mailto:$email") ?: continue
        results.add(DetectedChatLink(rawStart, rawEnd, email, safeUri))
    }

    // 2. Match web URLs (full http/https, www.*, and bare domains like google.com/path)
    val urlMatcher = Patterns.WEB_URL.matcher(text)
    while (urlMatcher.find()) {
        val rawStart = urlMatcher.start()
        var rawEnd = urlMatcher.end()
        if (rawStart < 0 || rawEnd <= rawStart) continue

        // Skip overlaps with already matched email addresses or domains directly after '@'
        if (rawStart > 0 && text[rawStart - 1] == '@') continue
        if (results.any { rawStart < it.end && rawEnd > it.start }) continue

        // Reject if immediately preceded by a non-http(s) URI scheme such as "javascript:",
        // "data:", "file:", "content:", "intent:", or "vbscript:".
        if (rawStart > 0 && text[rawStart - 1] == ':') {
            val prefixWindowStart = (rawStart - 24).coerceAtLeast(0)
            val prefixSlice = text.substring(prefixWindowStart, rawStart)
            val schemeMatch = SCHEME_PREFIX_REGEX.find(prefixSlice)
            if (schemeMatch != null) {
                val scheme = schemeMatch.groupValues[1].lowercase()
                if (scheme !in ALLOWED_WEB_SCHEMES) continue
            }
        }

        // Trim trailing sentence punctuation while keeping balanced Wikipedia-style parentheses
        while (rawEnd > rawStart) {
            val last = text[rawEnd - 1]
            val shouldTrim = when (last) {
                in TRAILING_PUNCT_CHARS -> true
                ')' -> {
                    val slice = text.substring(rawStart, rawEnd)
                    slice.count { it == ')' } > slice.count { it == '(' }
                }
                ']' -> {
                    val slice = text.substring(rawStart, rawEnd)
                    slice.count { it == ']' } > slice.count { it == '[' }
                }
                '}' -> {
                    val slice = text.substring(rawStart, rawEnd)
                    slice.count { it == '}' } > slice.count { it == '{' }
                }
                else -> false
            }
            if (shouldTrim) rawEnd-- else break
        }
        if (rawEnd <= rawStart) continue

        val candidate = text.substring(rawStart, rawEnd)
        val safeUri = normalizeAndValidateSafeLink(candidate) ?: continue
        results.add(DetectedChatLink(rawStart, rawEnd, candidate, safeUri))
    }

    return if (results.size <= 1) results else results.sortedBy { it.start }
}

/**
 * Normalizes bare domains (e.g. "google.com") to https:// and strictly enforces
 * an allowlist of safe schemes: http, https, and mailto.
 */
fun normalizeAndValidateSafeLink(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    if (trimmed.any { it.isWhitespace() || it.code <= 0x1F || it.code == 0x7F }) return null

    val lower = trimmed.lowercase()
    if (lower.startsWith("mailto:")) {
        val address = trimmed.substringAfter(':').trim()
        if (address.isEmpty() || !Patterns.EMAIL_ADDRESS.matcher(address).matches()) return null
        return "mailto:$address"
    }

    val normalized = if (lower.contains("://")) {
        val scheme = lower.substringBefore("://")
        if (scheme !in ALLOWED_WEB_SCHEMES) return null
        trimmed
    } else {
        val rawScheme = RAW_SCHEME_REGEX.find(lower)?.groupValues?.getOrNull(1)
        if (rawScheme != null && !rawScheme.contains('.')) {
            return null
        }
        "https://$trimmed"
    }

    val parsed = runCatching { Uri.parse(normalized) }.getOrNull() ?: return null
    val scheme = parsed.scheme?.lowercase() ?: return null
    if (scheme !in ALLOWED_WEB_SCHEMES) return null

    val host = parsed.host?.trim().orEmpty()
    if (host.isEmpty() || !host.contains('.')) return null
    if (host.any { it.isWhitespace() || it == '\\' }) return null

    return parsed.toString()
}

/**
 * Opens a validated chat link in the user's browser or email app using safe intent
 * categories and defensive error handling.
 */
fun openSafeChatLink(
    context: Context,
    rawOrSafeUrl: String,
    onError: ((String) -> Unit)? = null
): Boolean {
    val safeUrl = normalizeAndValidateSafeLink(rawOrSafeUrl) ?: run {
        onError?.invoke("This link cannot be opened safely")
        return false
    }
    val uri = runCatching { Uri.parse(safeUrl) }.getOrNull() ?: run {
        onError?.invoke("Invalid link")
        return false
    }
    val scheme = uri.scheme?.lowercase() ?: return false
    val intent = when (scheme) {
        "http", "https" -> Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
        }
        "mailto" -> Intent(Intent.ACTION_SENDTO, uri)
        else -> return false
    }.apply {
        if (context !is Activity) {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    return runCatching {
        context.startActivity(intent)
        true
    }.getOrElse {
        onError?.invoke("No app available to open this link")
        false
    }
}

private fun buildLinkifiedAnnotatedString(
    text: String,
    links: List<DetectedChatLink>,
    linkColor: Color
): AnnotatedString = buildAnnotatedString {
    append(text)
    links.forEach { link ->
        addStyle(
            style = SpanStyle(
                color = linkColor,
                textDecoration = TextDecoration.Underline
            ),
            start = link.start,
            end = link.end
        )
        addStringAnnotation(
            tag = LINK_ANNOTATION_TAG,
            annotation = link.safeUri,
            start = link.start,
            end = link.end
        )
    }
}

/**
 * Renders chat message text with highlighted, tappable links while preserving
 * bubble tap/long-press gestures (e.g. reaction bar and multi-select mode).
 * Messages without links render as a plain [Text] with zero extra allocation.
 */
@Composable
fun LinkifiedChatText(
    text: String,
    style: TextStyle,
    color: Color,
    linkColor: Color = rememberChatLinkColor(),
    linksEnabled: Boolean = true,
    modifier: Modifier = Modifier,
    onPlainTextClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    onLinkError: ((String) -> Unit)? = null
) {
    val context = LocalContext.current
    val detectedLinks = remember(text) { detectSafeChatLinks(text) }

    if (detectedLinks.isEmpty()) {
        Text(
            text = text,
            style = style,
            color = color,
            modifier = modifier
        )
        return
    }

    val annotatedText = remember(text, detectedLinks, linkColor) {
        buildLinkifiedAnnotatedString(text, detectedLinks, linkColor)
    }
    var layoutResult by remember(annotatedText) { mutableStateOf<TextLayoutResult?>(null) }

    Text(
        text = annotatedText,
        style = style,
        color = color,
        onTextLayout = { layoutResult = it },
        modifier = modifier.pointerInput(annotatedText, linksEnabled, onPlainTextClick, onLongClick) {
            detectTapGestures(
                onTap = { tapOffset ->
                    if (!linksEnabled) {
                        onPlainTextClick?.invoke()
                        return@detectTapGestures
                    }
                    val layout = layoutResult
                    val hitUrl = if (layout != null) {
                        val charIndex = layout.getOffsetForPosition(tapOffset)
                        annotatedText
                            .getStringAnnotations(LINK_ANNOTATION_TAG, charIndex, charIndex)
                            .firstOrNull()
                            ?.item
                    } else null

                    if (hitUrl != null) {
                        openSafeChatLink(context, hitUrl, onError = onLinkError)
                    } else {
                        onPlainTextClick?.invoke()
                    }
                },
                onLongPress = {
                    onLongClick?.invoke()
                }
            )
        }
    )
}
