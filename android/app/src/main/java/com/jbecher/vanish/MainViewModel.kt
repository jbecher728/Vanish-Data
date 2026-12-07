package com.jbecher.vanish

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import org.json.JSONObject

data class Company(
    val key: String, val name: String, val email: String, val privacyPage: String,
    val exportUrl: String, val deleteUrl: String, val ref: String, val state: String,
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx get() = getApplication<Application>()
    val store = Store(app)

    var setupDone by mutableStateOf(store.setupDone)
        private set
    var busy by mutableStateOf<String?>(null)   // what is running right now, in words
        private set
    var error by mutableStateOf<String?>(null)
    var toast by mutableStateOf<String?>(null)

    var snapshot by mutableStateOf<Snapshot?>(null)
        private set
    var history by mutableStateOf<List<RunRecord>>(emptyList())
        private set
    var companies by mutableStateOf<List<Company>>(emptyList())
        private set
    var officialSteps by mutableStateOf<List<String>>(emptyList())
        private set
    var places by mutableStateOf<List<Pair<String, String>>>(emptyList())
        private set
    var ticked by mutableStateOf(store.ticked)
        private set

    var breaches by mutableStateOf<Map<String, List<String>>?>(null)
        private set
    var passwordResult by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch {
            places = runCatching { Engine.places(ctx) }.getOrDefault(emptyList())
            reload()
        }
    }

    private fun work(label: String, block: suspend () -> Unit) {
        if (busy != null) return
        busy = label
        error = null
        viewModelScope.launch {
            try { block() } catch (e: Exception) { error = e.message ?: e.toString() } finally { busy = null }
        }
    }

    /** Re-reads everything from the phone's own files (fast, no network). */
    suspend fun reload() {
        snapshot = Engine.snapshot(ctx)
        history = History.all(ctx)
        if (setupDone) {
            companies = runCatching { parseCompanies() }.getOrDefault(companies)
            officialSteps = runCatching {
                val arr = (Engine.tool(ctx, "fdb_more") as JSONObject).getJSONArray("steps")
                (0 until arr.length()).map { arr.getString(it) }
            }.getOrDefault(officialSteps)
        }
    }

    private suspend fun parseCompanies(): List<Company> {
        val arr = Engine.companies(ctx)
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Company(o.getString("key"), o.getString("name"), o.optString("email"), o.optString("privacy_page"),
                o.optString("export_url"), o.optString("delete_url"), o.optString("ref"), o.optString("state"))
        }
    }

    fun refresh() = work("Refreshing") { reload() }

    fun saveSetup(
        name: String, email: String, email2: String, city: String, region: String, country: String, place: String,
        password: String, smtpHost: String, limit: Int, schedule: String, breachWatch: Boolean, askCopy: Boolean,
    ) = work("Saving") {
        Engine.tool(ctx, "fdb_setup", JSONObject()
            .put("name", name).put("email", email).put("email2", email2).put("city", city)
            .put("region", region).put("country", country).put("place", place))
        if (password.isNotBlank()) store.mailPassword = password
        store.smtpHost = smtpHost
        store.limit = limit.coerceIn(1, 200)
        store.schedule = schedule
        store.breachWatch = breachWatch
        store.askCopy = askCopy
        java.io.File(Engine.home(ctx), "vanish_prefs.json").writeText(JSONObject().put("ask_copy", askCopy).toString())
        val first = !store.setupDone
        store.setupDone = true
        setupDone = true
        RunWorker.schedule(ctx, schedule)
        reload()
        if (first) toast = "Saved. Tap Run now to write and send your first letters."
    }

    /** The whole routine, right now: find brokers, write, send, read replies, chase. */
    fun runNow(limit: Int = store.limit) = work("Running: finding brokers, writing and sending letters…") {
        val record = try {
            RunRecord.fromResult(Engine.auto(ctx, limit, send = true, read = true), auto = false)
        } catch (e: Exception) {
            RunRecord.failed(e.message ?: e.toString(), auto = false)
        }
        History.add(ctx, record)
        reload()
        toast = record.summary()
    }

    fun formSubmitted(ref: String) = work("Saving") {
        Engine.tool(ctx, "fdb_mark_sent", JSONObject().put("refs", ref)); reload()
        toast = "Marked as sent. The deadline clock starts now."
    }

    fun formWantsId(ref: String) = work("Saving") {
        Engine.tool(ctx, "fdb_form_demands_id", JSONObject().put("ref", ref)); reload()
        toast = "Got it. The request continues by email instead."
    }

    /** Reads a reply pasted by hand; returns what it means and the answer to send, if any. */
    fun readReply(ref: String, text: String, onResult: (String) -> Unit) = work("Reading their reply") {
        val out = Engine.tool(ctx, "fdb_read_reply", JSONObject().put("ref", ref).put("text", text)) as JSONObject
        reload()
        onResult(buildString {
            append(out.optString("meaning").ifBlank { out.optString("kind") })
            if (out.has("answer") && !out.isNull("answer")) append("\n\nAn answer was written and goes out with the next run.")
        })
    }

    fun companyLetter(c: Company, everything: Boolean) = work("Writing letter") {
        Engine.companyLetter(ctx, c.key, everything); reload()
        toast = "Letter to ${c.name} written. It goes out with the next run, or tap Run now."
    }

    fun skipBroker(name: String) = work("Skipping") {
        Engine.tool(ctx, "fdb_skip_brokers", JSONObject().put("text", name)); reload()
        toast = "$name will never be written to."
    }

    fun toggleTick(id: String) {
        ticked = if (id in ticked) ticked - id else ticked + id
        store.ticked = ticked
    }

    fun checkBreaches(extra: String) = work("Checking breaches") {
        val emails = (listOfNotNull(snapshot?.profile?.email, snapshot?.profile?.email2) + extra.split(",", " ", "\n"))
            .map { it.trim() }.filter { it.contains("@") }.distinct()
        if (emails.isEmpty()) throw EngineError("Add an email address to check.")
        val found = Breach.checkAll(emails)
        breaches = found
        store.knownBreaches = store.knownBreaches + found.flatMap { (e, n) -> n.map { "$e|$it" } }
        store.lastBreachCheck = System.currentTimeMillis()
    }

    fun checkPassword(password: String) = work("Checking password") {
        val n = Breach.passwordCount(password)
        passwordResult = if (n == 0) "Not found in any known breach. Still, never reuse it."
        else "Found $n times in breaches. Stop using this password everywhere."
    }

    fun clearPasswordResult() { passwordResult = null }

    /** Result of Settings > Test email connection, shown in a dialog. */
    var mailTestResult by mutableStateOf<String?>(null)

    fun testMail() = work("Testing your email connection…") {
        val r = Engine.mailTest(ctx)
        val steps = r.getJSONArray("steps")
        val lines = (0 until steps.length()).joinToString("\n\n") { "• " + steps.getString(it) }
        mailTestResult = (if (r.getBoolean("ok")) "Everything works.\n\n" else "Something is off.\n\n") + lines
    }

    fun wipeEverything() = work("Deleting") {
        Engine.wipe(ctx)
        store.clear()
        RunWorker.schedule(ctx, "off")
        setupDone = false
        snapshot = null; history = emptyList(); companies = emptyList(); breaches = null; ticked = emptySet()
        toast = "All Vanish data deleted from this phone."
    }
}
