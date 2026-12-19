package com.sinjunyoung.omega.scraper

import android.content.Context
import com.sinjunyoung.omega.net.SecretBox

/**
 * The scraper's settings: whether it runs after each scan, the user's own ScreenScraper account (optional; without one
 * the developer account's shared limits apply, and the API turns away anonymous users when busy), and until when the
 * day's limit stops it.
 */
class ScraperSettings(context: Context) {
    private val preferences = context.getSharedPreferences("omega_scraper", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = preferences.getBoolean(KEY_ENABLED, true)
        set(value) = preferences.edit().putBoolean(KEY_ENABLED, value).apply()

    var user: String
        get() = preferences.getString(KEY_USER, "").orEmpty()
        set(value) = preferences.edit().putString(KEY_USER, value.trim()).apply()

    /** Kept encrypted ([SecretBox]); one saved in plain text by an earlier version is encrypted the first time it's read. */
    var password: String
        get() {
            preferences.getString(KEY_PLAIN_PASSWORD, null)?.let { plain ->
                password = plain
                return plain
            }
            return SecretBox.open(preferences.getString(KEY_PASSWORD, "").orEmpty())
        }
        set(value) = preferences.edit().putString(KEY_PASSWORD, SecretBox.seal(value)).remove(KEY_PLAIN_PASSWORD).apply()

    val hasAccount: Boolean get() = user.isNotEmpty() && password.isNotEmpty()

    /** Epoch ms before which the scraper doesn't ask: ScreenScraper's daily limit was reached. */
    var pausedUntil: Long
        get() = preferences.getLong(KEY_PAUSED_UNTIL, 0L)
        set(value) = preferences.edit().putLong(KEY_PAUSED_UNTIL, value).apply()

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val KEY_USER = "user"
        const val KEY_PASSWORD = "password_sealed"
        const val KEY_PLAIN_PASSWORD = "password"
        const val KEY_PAUSED_UNTIL = "paused_until"
    }
}
