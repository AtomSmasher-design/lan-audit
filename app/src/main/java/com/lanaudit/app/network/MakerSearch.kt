package com.lanaudit.app.network

import com.lanaudit.app.data.OuiDatabase
import com.lanaudit.app.model.OnlineMaker
import java.net.URL
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Online manufacturer search. Only the maker part of a MAC address (its first 6 characters, or 9 for
 * ranges that several makers share) is sent. The full address, IP, Wi-Fi name and device name never are.
 */
object MakerSearch {
    const val SERVICE = "maclookup.app"
    private const val ENDPOINT = "https://api.maclookup.app/v2/macs/"
    private const val MAX_REPLY = 8 * 1024
    private const val DAY_MS = 86_400_000L
    private const val KEEP_FOUND_DAYS = 180
    private const val KEEP_MISSING_DAYS = 7
    const val MAX_CACHE = 2000
    const val REQUEST_DELAY_MS = 250L
    const val DEFAULT_RETRY_AFTER_MS = 2_000L
    const val MAX_RETRY_AFTER_MS = 60_000L

    sealed interface Reply {
        data class Answer(val maker: String?) : Reply
        /** HTTP 429 rate-limit response; caller should wait [retryAfterMs] and retry the prefix. */
        data class RateLimited(val retryAfterMs: Long) : Reply
        /** Single rejected/malformed prefix (e.g. HTTP 400/404); skip it without blocking the rest. */
        data object BadPrefix : Reply
        /** Offline, blocked, server error, or an unreadable reply. Kept in queue to retry later. */
        data object Unavailable : Reply
    }

    /** The part of [mac] worth searching, or null for private, broadcast and invalid addresses. */
    fun prefix(mac: String?): String? {
        val hex = mac?.let(OuiDatabase::normalizeMac)?.replace(":", "") ?: return null
        if ((hex.take(2).toInt(16) and 3) != 0 || hex == "000000000000") return null
        return if (OuiDatabase.isSharedRange(hex.take(6))) hex.take(9) else hex.take(6)
    }

    /** Returns the 9-character shared-range prefix for [mac], or null if invalid/private/multicast. */
    fun extendedPrefix(mac: String?): String? {
        val hex = mac?.let(OuiDatabase::normalizeMac)?.replace(":", "") ?: return null
        if ((hex.take(2).toInt(16) and 3) != 0 || hex == "000000000000") return null
        return hex.take(9)
    }

    fun due(prefix: String, cache: Map<String, OnlineMaker>, now: Long): Boolean {
        val old = cache[prefix] ?: return true
        val age = now - old.checkedAtEpochMs
        return age < 0 || age > (if (old.maker == null) KEEP_MISSING_DAYS else KEEP_FOUND_DAYS) * DAY_MS
    }

    /** Parses an HTTP Retry-After header (seconds or RFC-1123 HTTP-date) into bounded milliseconds. */
    fun parseRetryAfterMs(header: String?, nowMs: Long = System.currentTimeMillis()): Long {
        val raw = header?.trim()?.takeIf { it.isNotEmpty() } ?: return DEFAULT_RETRY_AFTER_MS
        raw.toLongOrNull()?.let { seconds ->
            return (seconds * 1000L).coerceIn(REQUEST_DELAY_MS, MAX_RETRY_AFTER_MS)
        }
        return runCatching {
            val targetMs = ZonedDateTime.parse(raw, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli()
            (targetMs - nowMs).coerceIn(REQUEST_DELAY_MS, MAX_RETRY_AFTER_MS)
        }.getOrDefault(DEFAULT_RETRY_AFTER_MS)
    }

    fun parse(body: String): Reply = try {
        val json = Json.parseToJsonElement(body).jsonObject
        val ok = json["success"]?.jsonPrimitive?.booleanOrNull
        val found = json["found"]?.jsonPrimitive?.booleanOrNull
        val name = json["company"]?.jsonPrimitive?.contentOrNull
            ?.filterNot { it.isISOControl() || it in '\u202a'..'\u202e' || it in '\u2066'..'\u2069' }
            ?.trim()?.take(80)?.takeIf { it.any(Char::isLetterOrDigit) }
        when {
            ok != true || found == null -> Reply.Unavailable
            !found || name == null || name.equals("*NO COMPANY*", true) || name.equals("*PRIVATE*", true) -> Reply.Answer(null)
            else -> Reply.Answer(name)
        }
    } catch (_: Exception) { Reply.Unavailable }

    suspend fun search(prefix: String): Reply = withContext(Dispatchers.IO) {
        require(prefix.length in 6..9 && prefix.all { it in '0'..'9' || it in 'A'..'F' })
        var connection: HttpsURLConnection? = null
        try {
            connection = (URL(ENDPOINT + prefix).openConnection() as HttpsURLConnection).apply {
                connectTimeout = 6000
                readTimeout = 6000
                instanceFollowRedirects = false
                useCaches = false
                setRequestProperty("Accept", "application/json")
                setRequestProperty("User-Agent", "LAN-Audit")
            }
            when (val code = connection.responseCode) {
                200 -> {
                    val bytes = connection.inputStream.use { input ->
                        val buffer = java.io.ByteArrayOutputStream()
                        val chunk = ByteArray(2048)
                        while (buffer.size() <= MAX_REPLY) {
                            val read = input.read(chunk)
                            if (read < 0) break
                            buffer.write(chunk, 0, read)
                        }
                        buffer.toByteArray()
                    }
                    if (bytes.size > MAX_REPLY) Reply.Unavailable else parse(bytes.toString(Charsets.UTF_8))
                }
                429 -> Reply.RateLimited(parseRetryAfterMs(connection.getHeaderField("Retry-After")))
                400, 404, 422 -> Reply.BadPrefix
                else -> Reply.Unavailable
            }
        } catch (_: java.io.IOException) {
            Reply.Unavailable
        } catch (_: RuntimeException) {
            Reply.Unavailable
        } finally {
            connection?.disconnect()
        }
    }
}

/**
 * Prioritised, failure-resilient MAC-prefix lookup queue:
 * - Makers missing from the built-in offline database (`lan-vendors.tsv`) are always queued and drained first.
 * - Nearby Wi-Fi access points enqueue only makers missing from the built-in list ([missingOnly] = true).
 * - HTTP 429 waits for `Retry-After` and retries the same prefix.
 * - One bad prefix never blocks the rest of the queue.
 * - Failures never clear remaining queued prefixes so the next audit retries them even if devices did not change.
 * - When a 6-character lookup returns `"IEEE Registration Authority"`, matching 9-character prefixes are queued
 *   immediately in the same run.
 */
class MakerSearchQueue(
    private val isBuiltIn: (String) -> Boolean = OuiDatabase::hasBuiltIn,
    private val prefixResolver: (String?) -> String? = MakerSearch::prefix,
    private val extendedResolver: (String?) -> String? = MakerSearch::extendedPrefix
) {
    private val priorityQueue = LinkedHashSet<String>()
    private val secondaryQueue = LinkedHashSet<String>()
    private val sharedUpgrades = LinkedHashMap<String, MutableSet<String>>()

    fun hasPending(): Boolean = priorityQueue.isNotEmpty() || secondaryQueue.isNotEmpty()

    fun pendingPrefixes(): List<String> = priorityQueue.toList() + secondaryQueue.toList()

    /** Empties all pending prefixes and shared-range upgrade mappings (used when deleting all application data). */
    fun clear() {
        priorityQueue.clear()
        secondaryQueue.clear()
        sharedUpgrades.clear()
    }

    private fun effectivePrefix(mac: String, cache: Map<String, OnlineMaker>): String? {
        val base = prefixResolver(mac) ?: return null
        if (base.length == 6 && OuiDatabase.isRegistryPlaceholder(cache[base]?.maker)) {
            return extendedResolver(mac) ?: base
        }
        return base
    }

    /** Returns true if any MAC in [macs] would require an online lookup under [missingOnly]. */
    fun hasDue(
        macs: List<String>,
        cache: Map<String, OnlineMaker>,
        now: Long,
        missingOnly: Boolean
    ): Boolean {
        for (mac in macs) {
            val builtIn = isBuiltIn(mac)
            if (missingOnly && builtIn) continue
            val prefix = effectivePrefix(mac, cache) ?: continue
            if (MakerSearch.due(prefix, cache, now)) return true
        }
        return false
    }

    /**
     * Enqueues due prefixes from [macs], placing makers missing from the built-in list ahead of built-in ones.
     * When [missingOnly] is true (nearby Wi-Fi), prefixes already present in the built-in list are skipped.
     */
    fun enqueue(
        macs: List<String>,
        cache: Map<String, OnlineMaker>,
        now: Long,
        missingOnly: Boolean
    ): Int {
        var added = 0
        for (mac in macs) {
            val builtIn = isBuiltIn(mac)
            if (missingOnly && builtIn) continue
            val prefix = effectivePrefix(mac, cache) ?: continue
            if (prefix.length == 6) {
                extendedResolver(mac)?.let { p9 ->
                    sharedUpgrades.getOrPut(prefix) { LinkedHashSet() }.add(p9)
                }
            }
            if (!MakerSearch.due(prefix, cache, now)) continue
            if (!builtIn) {
                secondaryQueue.remove(prefix)
                if (priorityQueue.add(prefix)) added++
            } else if (prefix !in priorityQueue) {
                if (secondaryQueue.add(prefix)) added++
            }
        }
        return added
    }

    private fun prependTo(queue: LinkedHashSet<String>, items: List<String>) {
        if (items.isEmpty()) return
        val existing = queue.toList()
        queue.clear()
        queue.addAll(items)
        queue.addAll(existing)
    }

    suspend fun drain(
        cache: Map<String, OnlineMaker>,
        isAllowed: () -> Boolean,
        lookup: suspend (String) -> MakerSearch.Reply = MakerSearch::search,
        sleep: suspend (Long) -> Unit = { delay(it) },
        clock: () -> Long = System::currentTimeMillis
    ): Map<String, OnlineMaker> {
        val answers = LinkedHashMap<String, OnlineMaker>()
        val deferredPriority = mutableListOf<String>()
        val deferredSecondary = mutableListOf<String>()
        var consecutiveUnavailable = 0
        var rateLimitRetries = 0
        var lastPrefixRateLimited: String? = null

        try {
            while (hasPending() && consecutiveUnavailable < 2 && isAllowed()) {
                val fromPriority = priorityQueue.isNotEmpty()
                val queue = if (fromPriority) priorityQueue else secondaryQueue
                val prefix = queue.first()
                queue.remove(prefix)

                if (prefix in answers || !MakerSearch.due(prefix, cache, clock())) continue

                var skipDelay = false
                when (val reply = lookup(prefix)) {
                    is MakerSearch.Reply.Answer -> {
                        consecutiveUnavailable = 0
                        rateLimitRetries = 0
                        lastPrefixRateLimited = null
                        val now = clock()
                        answers[prefix] = OnlineMaker(reply.maker, now)
                        // Shared-range upgrade in the same run when IEEE placeholder is returned.
                        if (prefix.length == 6 && OuiDatabase.isRegistryPlaceholder(reply.maker)) {
                            val upgrades = sharedUpgrades[prefix].orEmpty()
                                .filter { it !in answers && MakerSearch.due(it, cache, now) }
                            if (upgrades.isNotEmpty()) {
                                upgrades.forEach { secondaryQueue.remove(it) }
                                prependTo(priorityQueue, upgrades)
                            }
                        }
                    }
                    is MakerSearch.Reply.RateLimited -> {
                        prependTo(queue, listOf(prefix))
                        rateLimitRetries = if (lastPrefixRateLimited == prefix) rateLimitRetries + 1 else 1
                        lastPrefixRateLimited = prefix
                        if (rateLimitRetries > 3) {
                            break
                        }
                        sleep(reply.retryAfterMs)
                        skipDelay = true
                    }
                    MakerSearch.Reply.BadPrefix -> {
                        // One bad prefix never blocks or penalises the rest of the queue.
                        consecutiveUnavailable = 0
                        rateLimitRetries = 0
                        lastPrefixRateLimited = null
                    }
                    MakerSearch.Reply.Unavailable -> {
                        consecutiveUnavailable++
                        rateLimitRetries = 0
                        lastPrefixRateLimited = null
                        if (fromPriority) deferredPriority.add(prefix) else deferredSecondary.add(prefix)
                    }
                }

                if (!skipDelay && hasPending() && consecutiveUnavailable < 2 && isAllowed()) {
                    sleep(MakerSearch.REQUEST_DELAY_MS)
                }
            }
        } finally {
            // Never clear remaining prefixes on failure or interruption — keep deferred items for retry.
            prependTo(priorityQueue, deferredPriority)
            prependTo(secondaryQueue, deferredSecondary)
        }

        return answers
    }
}
