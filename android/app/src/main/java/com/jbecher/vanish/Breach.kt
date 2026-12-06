package com.jbecher.vanish

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest

/**
 * Breach checks.
 * - Emails: XposedOrNot's free public API (no key). The email address is sent to them.
 * - Passwords: Have I Been Pwned's Pwned Passwords range API. Only the first 5 characters of the
 *   password's SHA-1 hash leave the phone; the match is done here.
 */
object Breach {
    private const val UA = "Vanish-Android (personal privacy app)"

    private fun get(url: String, headers: Map<String, String> = emptyMap()): Pair<Int, String> {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000; readTimeout = 30_000
            setRequestProperty("User-Agent", UA)
            headers.forEach { (k, v) -> setRequestProperty(k, v) }
        }
        try {
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            return code to text
        } finally {
            conn.disconnect()
        }
    }

    /** Names of known breaches that include this email. Empty when none. */
    suspend fun emailBreaches(email: String): List<String> = withContext(Dispatchers.IO) {
        val (code, text) = get("https://api.xposedornot.com/v1/check-email/" + URLEncoder.encode(email.trim(), "UTF-8"))
        if (code == 404 || text.contains("Not found", ignoreCase = true)) return@withContext emptyList()
        if (code == 429) throw EngineError("The breach service is busy. Try again in a minute.")
        if (code !in 200..299) throw EngineError("Breach check failed ($code).")
        val arr = JSONObject(text).optJSONArray("breaches") ?: JSONArray()
        val out = mutableListOf<String>()
        fun walk(a: JSONArray) {
            for (i in 0 until a.length()) when (val v = a.get(i)) {
                is JSONArray -> walk(v)
                is String -> v.split(",").map { it.trim() }.filter { it.isNotEmpty() }.forEach(out::add)
            }
        }
        walk(arr)
        out.distinct().sorted()
    }

    /** Checks several emails, gently (the service allows about 2 requests a second). */
    suspend fun checkAll(emails: List<String>): Map<String, List<String>> {
        val out = LinkedHashMap<String, List<String>>()
        for ((i, e) in emails.withIndex()) {
            if (i > 0) delay(1200)
            out[e] = emailBreaches(e)
        }
        return out
    }

    /** How many times this password appears in known breaches (0 = not found). */
    suspend fun passwordCount(password: String): Int = withContext(Dispatchers.IO) {
        val hash = MessageDigest.getInstance("SHA-1").digest(password.toByteArray())
            .joinToString("") { "%02X".format(it) }
        val prefix = hash.take(5)
        val suffix = hash.drop(5)
        val (code, text) = get("https://api.pwnedpasswords.com/range/$prefix", mapOf("Add-Padding" to "true"))
        if (code !in 200..299) throw EngineError("Password check failed ($code).")
        text.lineSequence().map { it.trim().split(":") }
            .firstOrNull { it.size == 2 && it[0].equals(suffix, ignoreCase = true) }
            ?.get(1)?.toIntOrNull() ?: 0
    }
}
