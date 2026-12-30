package com.narra.browser

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.Settings

/** オフ / Proton VPN / Orbot の切り替え。接続と切断の操作は、それぞれのアプリで行う */
object VpnSwitch {
    private val NAMES = arrayOf("オフ", "Proton VPN", "Orbot(Tor)")
    private val PACKAGES = arrayOf("", "ch.protonvpn.android", "org.torproject.android")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("narra", Context.MODE_PRIVATE)

    private fun connected(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        return cm.allNetworks.any { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
    }

    fun show(act: Activity) {
        val on = connected(act)
        val last = prefs(act).getInt("vpn_choice", 0)
        AlertDialog.Builder(act)
            .setTitle(if (on) "接続方法(VPN 接続中)" else "接続方法(VPN 未接続)")
            // VPN がつながっていない時は「オフ」を選択中にする
            .setSingleChoiceItems(NAMES, if (on) last else 0) { dialog, i ->
                dialog.dismiss()
                select(act, i, last, on)
            }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun select(act: Activity, choice: Int, last: Int, on: Boolean) {
        if (choice == 0) {
            if (!on) { act.toast("VPN は接続されていません"); return }
            act.toast("開いた画面で切断してください")
            if (!open(act, PACKAGES[last])) runCatching { act.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
            return
        }
        prefs(act).edit().putInt("vpn_choice", choice).apply()
        if (open(act, PACKAGES[choice])) {
            act.toast("${NAMES[choice]} の画面で接続してください")
        } else {
            act.toast("${NAMES[choice]} が入っていません。インストール画面を開きます")
            val market = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + PACKAGES[choice]))
            runCatching { act.startActivity(market) }.onFailure { act.toast("ストアを開けませんでした") }
        }
    }

    private fun open(act: Activity, pkg: String): Boolean {
        val launch = if (pkg.isEmpty()) null else act.packageManager.getLaunchIntentForPackage(pkg)
        return launch != null && runCatching { act.startActivity(launch) }.isSuccess
    }
}
