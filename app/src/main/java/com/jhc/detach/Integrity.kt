// Added by skofqq in 2026. Part of a modified version of j-hc/zygisk-detach-app (Apache-2.0).
package com.jhc.detach

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp

/**
 * Apps that ask Play Store whether they are genuine (Play Integrity, Play licensing). Once detached,
 * Play Store no longer sees them as installed from Play, and some refuse to start or log in: banks,
 * wallets, Discord, WhatsApp, some games. Detaching them deserves a warning first.
 */
internal object Integrity {
    private val KNOWN = setOf(
        // messengers and social apps that check the install
        "com.discord", "com.whatsapp", "com.whatsapp.w4b", "com.snapchat.android",
        // wallets and payments
        "com.google.android.apps.walletnfcrel", "com.google.android.apps.nbu.paisa.user",
        "com.paypal.android.p2pmobile", "com.revolut.revolut", "com.wise.android",
        "com.samsung.android.spay", "com.venmo", "com.squareup.cash", "com.klarna.android",
        // banks
        "ru.sberbankmobile", "ru.sberbank.sberbankid", "com.idamob.tinkoff.android", "ru.tinkoff.investing",
        "ru.vtb24.mobilebanking.android", "ru.alfabank.mobile.android", "ru.raiffeisennews",
        "ru.gazprombank.android.mobilebank.app", "ru.rosbank.android", "ru.psbank.online",
        "ru.mts.money", "ru.ozon.fintech.finance", "com.yandex.bank", "ru.pochta.bank",
        "com.chase.sig.android", "com.wf.wellsfargomobile", "com.infonow.bofa", "com.citi.citimobile",
        "com.usaa.mobile.android.usaa", "com.barclays.android.barclaysmobilebanking",
        "uk.co.hsbc.hsbcukmobilebanking", "com.monzo.android", "com.starlingbank.android",
        "de.number26.android", "com.db.pwcc.dbmobile", "de.commerzbanking.mobil", "de.sparkasse.android",
        "com.ing.mobile", "nl.rabomobiel", "com.bbva.bbvacontigo", "es.lacaixa.mobile.android.newwapicon",
        "com.latuabancaperandroid", "it.bnl.apps.banking", "pl.mbank", "pl.pkobp.iko",
        "ua.privatbank.ap24", "com.ftband.mono", "kz.kaspi.mobile", "kz.halyk.onlinebank",
        "by.belarusbank.mobilebanking", "com.paytm", "net.one97.paytm", "com.phonepe.app",
        "in.org.npci.upiapp", "com.sbi.lotusintouch",
        // games and streaming with strict checks
        "com.nianticlabs.pokemongo", "com.nianticlabs.monsterhunter", "com.netflix.mediaclient",
        "com.supercell.clashroyale", "com.supercell.clashofclans", "com.supercell.brawlstars",
        "com.pubg.imobile", "com.tencent.ig", "com.activision.callofduty.shooter",
        "com.mojang.minecraftpe",
    )

    private const val LICENSE_PERMISSION = "com.android.vending.CHECK_LICENSE"

    /** Whether detaching [packageName] may break it. */
    fun isSensitive(context: Context, packageName: String, apk: String? = null): Boolean {
        if (packageName in KNOWN) return true
        // apps that use Play licensing say so in their manifest; an app only in the work profile
        // isn't visible to this profile, so its APK is read instead
        val pm = context.packageManager
        return try {
            val info = if (apk != null) pm.getPackageArchiveInfo(apk, PackageManager.GET_PERMISSIONS)
            else pm.getPackageInfo(packageName, PackageManager.GET_PERMISSIONS)
            info?.requestedPermissions?.contains(LICENSE_PERMISSION) == true
        } catch (_: Exception) {
            false
        }
    }

    private fun prefs(context: Context) = context.getSharedPreferences("integrity", Context.MODE_PRIVATE)

    /** The user asked not to be warned again. */
    fun muted(context: Context) = prefs(context).getBoolean("muted", false)

    fun mute(context: Context) {
        prefs(context).edit().putBoolean("muted", true).apply()
    }
}

/** Asked before detaching an app that may stop working once Play Store no longer vouches for it. */
@Composable
internal fun IntegrityDialog(label: String, onConfirm: (mute: Boolean) -> Unit, onDismiss: () -> Unit) {
    var mute by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Filled.Warning, contentDescription = null) },
        title = { Text(stringResource(R.string.integrity_title, label)) },
        text = {
            Column {
                Text(stringResource(R.string.integrity_text))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .toggleable(value = mute, role = Role.Checkbox, onValueChange = { mute = it })
                ) {
                    Checkbox(checked = mute, onCheckedChange = null)
                    Text(stringResource(R.string.integrity_mute), modifier = Modifier.padding(start = 12.dp))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(mute) }) { Text(stringResource(R.string.integrity_detach_anyway)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

/** Opens the app's page in Play Store, or on the Play website when there is no Play Store. */
internal fun Context.openInPlayStore(packageName: String) {
    val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName"))
        .setPackage(PLAY_STORE)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        startActivity(market)
    } catch (_: ActivityNotFoundException) {
        openUri("https://play.google.com/store/apps/details?id=$packageName")
    }
}
