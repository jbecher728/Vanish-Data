package com.jbecher.vanish

import android.content.Context
import com.chaquo.python.Python
import com.chaquo.python.android.AndroidPlatform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** A problem the tool explains in plain words (its "Oops"), or any other failure. */
class EngineError(message: String) : Exception(message)

/**
 * Runs the data broker tool, which ships inside the app as Python, on the phone itself.
 * One call at a time: the screen and the background worker share the same files.
 */
object Engine {
    private val lock = Mutex()

    fun home(context: Context): File = File(context.filesDir, "fdb").apply { mkdirs() }
    fun stateFile(context: Context) = File(home(context), "state.json")

    private fun bridge(context: Context) = run {
        if (!Python.isStarted()) Python.start(AndroidPlatform(context.applicationContext))
        Python.getInstance().getModule("bridge")
    }

    private suspend fun call(context: Context, fn: String, vararg args: Any?): Any = lock.withLock {
        withContext(Dispatchers.IO) {
            val store = Store(context)
            val text = bridge(context).callAttr(fn, home(context).absolutePath, store.mailPassword, store.smtpHost, *args).toString()
            unwrap(text)
        }
    }

    private suspend fun callPlain(context: Context, fn: String, vararg args: Any?): Any = lock.withLock {
        withContext(Dispatchers.IO) { unwrap(bridge(context).callAttr(fn, *args).toString()) }
    }

    private fun unwrap(text: String): Any {
        val json = JSONObject(text)
        if (json.has("error")) throw EngineError(json.getString("error"))
        return json.get("ok")
    }

    /** Runs one of the tool's own commands, e.g. fdb_setup, fdb_mark_sent, fdb_read_reply. */
    suspend fun tool(context: Context, name: String, args: JSONObject = JSONObject()): Any =
        call(context, "tool", name, args.toString())

    /** Signs in to send and to read mail, step by step, sending nothing. {"ok": bool, "steps": [...]} */
    suspend fun mailTest(context: Context): JSONObject = call(context, "mail_test") as JSONObject

    /** The full routine: refresh brokers, write letters, read replies, chase, and send. */
    suspend fun auto(context: Context, limit: Int, send: Boolean, read: Boolean): JSONObject =
        call(context, "auto", limit, send, read) as JSONObject

    suspend fun companies(context: Context): JSONArray =
        lock.withLock { withContext(Dispatchers.IO) { unwrap(bridge(context).callAttr("companies", home(context).absolutePath).toString()) } } as JSONArray

    suspend fun companyLetter(context: Context, key: String, everything: Boolean): JSONObject =
        lock.withLock {
            withContext(Dispatchers.IO) {
                unwrap(bridge(context).callAttr("company_letter", home(context).absolutePath, key, everything).toString())
            }
        } as JSONObject

    suspend fun places(context: Context): List<Pair<String, String>> {
        val arr = callPlain(context, "places") as JSONArray
        return (0 until arr.length()).map { arr.getJSONArray(it).let { p -> p.getString(0) to p.getString(1) } }
    }

    /** The tool's progress file, read directly. */
    suspend fun snapshot(context: Context): Snapshot? = lock.withLock {
        withContext(Dispatchers.IO) {
            val f = stateFile(context)
            if (f.exists()) Snapshot.parse(f.readText()) else null
        }
    }

    suspend fun wipe(context: Context) = lock.withLock {
        withContext(Dispatchers.IO) { home(context).deleteRecursively() }
    }
}

/** One finished run, kept so the Home screen can show what happened. */
data class RunRecord(
    val time: Long,
    val auto: Boolean,
    val error: String?,
    val newBrokers: Int,
    val lettersWritten: Int,
    val sent: Int,
    val reminders: Int,
    val complaints: Int,
    val formsWaiting: Int,
    val waitingToSend: Int,
    val notes: List<String>,
) {
    val needsYou get() = error != null || notes.any { it.startsWith("Nothing was sent") || it.startsWith("Your mailbox was not read") } || complaints > 0

    fun toJson() = JSONObject().put("time", time).put("auto", auto).put("error", error ?: JSONObject.NULL)
        .put("new_brokers", newBrokers).put("letters_written", lettersWritten).put("sent", sent).put("reminders", reminders)
        .put("complaints", complaints).put("forms_waiting", formsWaiting).put("waiting_to_send", waitingToSend)
        .put("notes", JSONArray(notes))

    fun summary(): String = error?.let { "Run failed: $it" } ?: buildString {
        append("Sent $sent, wrote $lettersWritten new letter(s)")
        if (reminders > 0) append(", $reminders reminder(s)")
        if (newBrokers > 0) append(", $newBrokers new broker(s) found")
        append(".")
        if (formsWaiting > 0) append(" $formsWaiting form(s) wait for you.")
    }

    companion object {
        fun fromResult(result: JSONObject, auto: Boolean) = RunRecord(
            time = System.currentTimeMillis(), auto = auto, error = null,
            newBrokers = result.optInt("new_brokers"), lettersWritten = result.optInt("letters_written"),
            sent = result.optJSONArray("sent")?.length() ?: 0, reminders = result.optInt("reminders_written"),
            complaints = result.optInt("complaints_ready"), formsWaiting = result.optInt("forms_waiting"),
            waitingToSend = result.optInt("waiting_to_send"),
            notes = result.optJSONArray("notes")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
        )

        fun failed(message: String, auto: Boolean) = RunRecord(System.currentTimeMillis(), auto, message, 0, 0, 0, 0, 0, 0, 0, emptyList())

        fun fromJson(o: JSONObject) = RunRecord(
            o.getLong("time"), o.optBoolean("auto"), if (o.isNull("error")) null else o.optString("error"),
            o.optInt("new_brokers"), o.optInt("letters_written"), o.optInt("sent"), o.optInt("reminders"),
            o.optInt("complaints"), o.optInt("forms_waiting"), o.optInt("waiting_to_send"),
            o.optJSONArray("notes")?.let { a -> (0 until a.length()).map { a.getString(it) } } ?: emptyList(),
        )
    }
}

/** The last 30 runs, newest first, in a small file next to the tool's data. */
object History {
    private fun file(context: Context) = File(Engine.home(context), "vanish_runs.json")

    @Synchronized
    fun all(context: Context): List<RunRecord> = runCatching {
        val arr = JSONArray(file(context).readText())
        (0 until arr.length()).map { RunRecord.fromJson(arr.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    @Synchronized
    fun add(context: Context, record: RunRecord) {
        val list = (listOf(record) + all(context)).take(30)
        file(context).writeText(JSONArray(list.map { it.toJson() }).toString())
    }
}
