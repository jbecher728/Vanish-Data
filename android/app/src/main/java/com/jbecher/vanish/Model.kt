package com.jbecher.vanish

import org.json.JSONObject

/** Plain words for each request state, matching STATE_WORDS in tool/fuck_data_brokers.py. */
val STATE_WORDS = linkedMapOf(
    "done" to "they say deleted",
    "no_record" to "they hold nothing",
    "acknowledged" to "they said \"received\"",
    "answered" to "you answered their excuse",
    "sent" to "sent, waiting",
    "draft" to "letter written, not sent",
    "form" to "they want their form filled in",
    "id_wall" to "their only form demands ID",
    "refused" to "refused twice",
    "bounced" to "their address is dead",
)

data class Profile(val name: String, val email: String, val email2: String, val city: String, val region: String, val country: String, val place: String) {
    val where get() = listOf(city, region, country).filter { it.isNotBlank() }.joinToString(", ")
}

data class Broker(val id: String, val name: String, val email: String, val website: String, val rightsUrl: String) {
    /** Same rule as form_url() in the Python tool. */
    val formUrl: String get() = webAddress(rightsUrl).ifEmpty { webAddress(website) }
}

data class Request(
    val ref: String,
    val brokerKey: String,
    val broker: Broker?,
    val state: String,
    val via: String,
    val subject: String,
    val body: String,
    val sentAt: Long,
    val dueAt: Long,
    val log: List<String>,
    /** "" (not asked), "asked" or "received": the copy of your data this broker was asked for. */
    val copy: String = "",
    val copies: List<CopyItem> = emptyList(),
) {
    val brokerName get() = broker?.name ?: "Unknown broker"
    /** Same rule as form_waiting() in the Python tool. */
    val formWaiting get() = state == "form" || (state == "draft" && via == "form")
    val overdue get() = state in setOf("sent", "acknowledged", "answered") && dueAt > 0 && dueAt < System.currentTimeMillis() / 1000
}

data class CopyFile(val name: String, val path: String, val size: Long, val type: String)

/** One reply from a broker carrying your data: saved files and any download links (never opened by Vanish). */
data class CopyItem(val date: String, val from: String, val subject: String, val files: List<CopyFile>, val links: List<String>) {
    companion object {
        fun list(arr: org.json.JSONArray?): List<CopyItem> = if (arr == null) emptyList() else (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val f = o.optJSONArray("files")
            val l = o.optJSONArray("links")
            CopyItem(
                o.optString("date"), o.optString("from"), o.optString("subject"),
                f?.let { a -> (0 until a.length()).map { a.getJSONObject(it).let { x -> CopyFile(x.optString("name"), x.optString("path"), x.optLong("size"), x.optString("type")) } } } ?: emptyList(),
                l?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList(),
            )
        }
    }
}

data class Snapshot(
    val profile: Profile?,
    val brokersKnown: Int,
    val brokersWithEmail: Int,
    val requests: List<Request>,
) {
    /** Data brokers only; letters to big companies (keys starting "app-") show on the Companies tab. */
    val brokerRequests get() = requests.filter { !it.brokerKey.startsWith("app-") }
    val byState: Map<String, Int> get() = requests.groupingBy { it.state }.eachCount()
    val overdue get() = requests.count { it.overdue }
    val forms get() = requests.filter { it.formWaiting }
    val unsentDrafts get() = requests.count { it.state == "draft" && it.via != "form" }
    val finished get() = requests.count { it.state == "done" || it.state == "no_record" }
    val copiesAsked get() = requests.count { it.copy.isNotEmpty() }
    val copiesReceived get() = requests.filter { it.copy == "received" }

    companion object {
        fun parse(text: String): Snapshot {
            val root = JSONObject(text)
            val p = root.optJSONObject("profile")
            val profile = p?.let {
                Profile(it.optString("name"), it.optString("email"), it.optString("email2"), it.optString("city"), it.optString("region"), it.optString("country"), it.optString("place"))
            }
            val brokersJson = root.optJSONObject("brokers") ?: JSONObject()
            val brokers = HashMap<String, Broker>()
            var withEmail = 0
            for (id in brokersJson.keys()) {
                val b = brokersJson.getJSONObject(id)
                val broker = Broker(id, b.optString("name"), b.optString("email"), b.optString("website"), b.optString("rights_url"))
                if (broker.email.isNotBlank()) withEmail++
                brokers[id] = broker
            }
            val copiesJson = root.optJSONObject("copies") ?: JSONObject()
            val reqJson = root.optJSONObject("requests") ?: JSONObject()
            val requests = reqJson.keys().asSequence().map { ref ->
                val r = reqJson.getJSONObject(ref)
                val logArr = r.optJSONArray("log")
                Request(
                    ref = r.optString("ref", ref),
                    brokerKey = r.optString("broker"),
                    broker = brokers[r.optString("broker")],
                    state = r.optString("state"),
                    via = r.optString("via"),
                    subject = r.optString("subject"),
                    body = r.optString("body"),
                    sentAt = r.optLong("sent_at"),
                    dueAt = r.optLong("due_at"),
                    log = logArr?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList(),
                    copy = r.optString("copy"),
                    copies = CopyItem.list(copiesJson.optJSONArray(r.optString("ref", ref))),
                )
            }.sortedBy { it.brokerName.lowercase() }.toList()
            return Snapshot(profile, brokers.size, withEmail, requests)
        }
    }
}

private val hasScheme = Regex("^https?://", RegexOption.IGNORE_CASE)
private val bareHost = Regex("^[A-Za-z0-9][A-Za-z0-9.-]*\\.[A-Za-z]{2,}(?:[/?#][^\\s\"<>]*)?$")
private val fullUrl = Regex("^https?://[^\\s\"<>]+$", RegexOption.IGNORE_CASE)

/** Port of web_address() from the Python tool: a usable web address, or "". */
fun webAddress(value: String?): String {
    var url = (value ?: "").trim().trimEnd(';', ',', '.')
    if (url.isNotEmpty() && !hasScheme.containsMatchIn(url) && bareHost.matches(url)) url = "https://$url"
    return if (fullUrl.matches(url)) url else ""
}
