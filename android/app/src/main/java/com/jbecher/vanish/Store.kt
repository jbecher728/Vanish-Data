package com.jbecher.vanish

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/** App settings. Kept encrypted on the phone (Android Keystore); nothing here leaves the device. */
class Store(context: Context) {

    private val prefs: SharedPreferences = runCatching {
        val key = MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(
            context, "vanish_secure", key,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }.getOrElse { context.getSharedPreferences("vanish_plain", Context.MODE_PRIVATE) }

    /** The mail provider's app password (not the normal account password). Used to send and read. */
    var mailPassword: String
        get() = prefs.getString("mail_password", "") ?: ""
        set(v) = prefs.edit().putString("mail_password", v.trim()).apply()

    /** Only for providers the tool doesn't know (it knows Gmail, Outlook, Yahoo and others). */
    var smtpHost: String
        get() = prefs.getString("smtp_host", "") ?: ""
        set(v) = prefs.edit().putString("smtp_host", v.trim()).apply()

    var limit: Int
        get() = prefs.getInt("limit", 25)
        set(v) = prefs.edit().putInt("limit", v).apply()

    /** "off", "daily" or "weekly". */
    var schedule: String
        get() = prefs.getString("schedule", "weekly") ?: "weekly"
        set(v) = prefs.edit().putString("schedule", v).apply()

    /** Ask each broker for a copy of your data before it deletes. Mirrored to vanish_prefs.json for the Python side. */
    var askCopy: Boolean
        get() = prefs.getBoolean("ask_copy", true)
        set(v) = prefs.edit().putBoolean("ask_copy", v).apply()

    var breachWatch: Boolean
        get() = prefs.getBoolean("breach_watch", true)
        set(v) = prefs.edit().putBoolean("breach_watch", v).apply()

    /** Breach names already seen for each email, so only new ones raise an alert. */
    var knownBreaches: Set<String>
        get() = prefs.getStringSet("known_breaches", emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit().putStringSet("known_breaches", v).apply()

    var lastBreachCheck: Long
        get() = prefs.getLong("last_breach_check", 0L)
        set(v) = prefs.edit().putLong("last_breach_check", v).apply()

    /** Ticked checklist items (official steps and phone checkup). */
    var ticked: Set<String>
        get() = prefs.getStringSet("ticked", emptySet())?.toSet() ?: emptySet()
        set(v) = prefs.edit().putStringSet("ticked", v).apply()

    var setupDone: Boolean
        get() = prefs.getBoolean("setup_done", false)
        set(v) = prefs.edit().putBoolean("setup_done", v).apply()

    fun clear() = prefs.edit().clear().apply()
}
