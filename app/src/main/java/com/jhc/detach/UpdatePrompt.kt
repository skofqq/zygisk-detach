// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * When the update window shows: after the launch check finds a version the person hasn't put off
 * with "Later", when they open it from settings, and once after an update to say it's done.
 */
object UpdatePrompt {
    private lateinit var prefs: SharedPreferences

    /** Check GitHub for a new version each time the app starts; on by default. */
    var checkOnLaunch by mutableStateOf(true)
        private set

    var visible by mutableStateOf(false)
        private set

    /** The version just installed by the updater, shown as "Update completed" once. */
    var completed by mutableStateOf<String?>(null)
        private set
    var completedNotes = ""
        private set

    private var launchChecked = false

    fun init(context: Context, currentVersion: String) {
        if (::prefs.isInitialized) return
        prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
        checkOnLaunch = prefs.getBoolean("update_check_on_launch", true)
        val installed = prefs.getString("update_installed", null)
        if (installed != null) {
            if (installed == currentVersion) {
                completed = installed
                completedNotes = prefs.getString("update_installed_notes", null).orEmpty()
                visible = true
            }
            // shown once; a version that didn't end up installed is forgotten too
            prefs.edit().remove("update_installed").remove("update_installed_notes").apply()
        }
    }

    /** At app start: looks for an update in the background, if the person wants that. */
    fun checkAtLaunch(currentVersion: String) {
        if (launchChecked || !checkOnLaunch) return
        launchChecked = true
        if (Updater.state == UpdateState.Idle) Updater.check(currentVersion)
    }

    /** Called when a check finds [update]: pops the window up unless that version was put off. */
    fun onFound(update: UpdateState.Available) {
        if (!::prefs.isInitialized || completed != null) return
        if (prefs.getString("update_declined", null) != update.version) visible = true
    }

    fun show() {
        visible = true
    }

    /** "Later": this version is not offered at launch again; a newer one is. */
    fun later() {
        Updater.offered?.let { prefs.edit().putString("update_declined", it.version).apply() }
        visible = false
    }

    fun close() {
        visible = false
        completed = null
    }

    /** Remembered right before pm replaces the app, so the new version can say it's done. */
    fun installing(update: UpdateState.Available) {
        prefs.edit()
            .putString("update_installed", update.version)
            .putString("update_installed_notes", update.notes)
            .commit()
    }

    fun installFailed() {
        prefs.edit().remove("update_installed").remove("update_installed_notes").apply()
    }

    fun updateCheckOnLaunch(value: Boolean) {
        checkOnLaunch = value
        prefs.edit().putBoolean("update_check_on_launch", value).apply()
    }
}
