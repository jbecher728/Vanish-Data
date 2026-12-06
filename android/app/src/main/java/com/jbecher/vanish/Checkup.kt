package com.jbecher.vanish

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings

/** One step of the phone privacy checkup. [action] is an Android settings screen, [url] a web page. */
data class CheckStep(val id: String, val title: String, val why: String, val action: String? = null, val url: String? = null)

val PHONE_CHECKUP = listOf(
    CheckStep(
        "ad_id", "Delete your advertising ID",
        "Apps use this ID to link what you do across apps for ads. Deleting it stops that tracking.",
        action = "com.google.android.gms.settings.ADS_PRIVACY",
    ),
    CheckStep(
        "permissions", "Review app permissions",
        "Check which apps can use location, camera, microphone, contacts and nearby devices. Set unused ones to \"Don't allow\".",
        action = Settings.ACTION_PRIVACY_SETTINGS,
    ),
    CheckStep(
        "location", "Check location access",
        "See which apps used your location recently. Prefer \"Only while using the app\", and turn off precise location where it isn't needed.",
        action = Settings.ACTION_LOCATION_SOURCE_SETTINGS,
    ),
    CheckStep(
        "unused_apps", "Remove apps you don't use",
        "Every installed app can collect data in the background. Uninstall the ones you no longer open.",
        action = Settings.ACTION_APPLICATION_SETTINGS,
    ),
    CheckStep(
        "google_activity", "Turn off Google activity tracking",
        "Pause or auto-delete Web & App Activity, Timeline (location history) and YouTube history.",
        url = "https://myaccount.google.com/activitycontrols",
    ),
    CheckStep(
        "google_ads", "Turn off personalized Google ads",
        "Stops Google from tailoring ads to your activity and profile.",
        url = "https://myadcenter.google.com/",
    ),
    CheckStep(
        "google_checkup", "Run Google's Privacy Checkup",
        "Reviews what's public on your Google profile and what third-party apps can see.",
        url = "https://myaccount.google.com/privacycheckup",
    ),
    CheckStep(
        "third_party", "Remove old app sign-ins",
        "Apps and sites you signed into with Google may still have access to your account data.",
        url = "https://myaccount.google.com/connections",
    ),
    CheckStep(
        "lock_screen", "Hide private notifications on the lock screen",
        "Stops message contents and codes showing to anyone holding your phone.",
        action = Settings.ACTION_SECURITY_SETTINGS,
    ),
)

/** Opens a settings screen or web page, falling back to main Settings if this phone lacks that screen. */
fun openStep(context: Context, step: CheckStep) {
    val intent = when {
        step.url != null -> Intent(Intent.ACTION_VIEW, Uri.parse(step.url))
        step.action != null -> Intent(step.action)
        else -> return
    }.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        runCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

private val urlPattern = Regex("https?://\\S+[^\\s.,)]")

/** The tool's "official steps" are sentences ending in their source link; split that off for a button. */
fun splitLink(text: String): Pair<String, String?> {
    val url = urlPattern.findAll(text).lastOrNull()?.value ?: return text to null
    return text.replace(url, "").trim().trimEnd('.', ' ') + "." to url
}
