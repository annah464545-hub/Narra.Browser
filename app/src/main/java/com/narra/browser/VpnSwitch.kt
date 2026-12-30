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

    /** 今つながっている VPN の識別子。空なら未接続。つなぎ直すと値が変わる */
    private fun vpnState(ctx: Context): String {
        val cm = ctx.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        return cm.allNetworks
            .filter { cm.getNetworkCapabilities(it)?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true }
            .map { it.networkHandle }.sorted().joinToString(",")
    }

    private var seen: String? = null

    /** 前回の確認から VPN の状態が変わっていれば true */
    fun changed(ctx: Context): Boolean {
        val now = vpnState(ctx)
        val before = seen
        seen = now
        return before != null && before != now
    }

    fun show(act: Activity, reset: () -> Unit) {
        val on = vpnState(act).isNotEmpty()
        // 選択中の表示は「本アプリで最後に選んだもの」。VPN が無ければ必ず「オフ」
        val checked = if (on) prefs(act).getInt("vpn_choice", 0) else 0
        AlertDialog.Builder(act)
            .setTitle(if (on) "接続方法(端末は VPN 接続中)" else "接続方法(VPN 未接続)")
            .setSingleChoiceItems(NAMES, checked) { dialog, i ->
                dialog.dismiss()
                select(act, i, on, reset)
            }
            .setNeutralButton("Spotify の接続をリセット") { _, _ -> reset() }
            .setNegativeButton("閉じる", null)
            .show()
    }

    private fun select(act: Activity, choice: Int, on: Boolean, reset: () -> Unit) {
        if (choice == 0) {
            prefs(act).edit().putInt("vpn_choice", 0).apply()
            if (!on) { reset(); return }
            // どのアプリの VPN かは判別できないので、端末の VPN 設定を開く
            act.toast("接続中の VPN を切断してください(広告ブロックアプリの場合もあります)")
            runCatching { act.startActivity(Intent(Settings.ACTION_VPN_SETTINGS)) }
                .onFailure { act.toast("VPN 設定を開けませんでした") }
            return
        }
        if (open(act, PACKAGES[choice])) {
            prefs(act).edit().putInt("vpn_choice", choice).apply()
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
