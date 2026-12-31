package com.narra.browser

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import androidx.car.app.connection.CarConnection

/**
 * Bluetooth(または Android Auto)が切れたら一時停止してメディアコントロールで待機し、
 * つながったら待機中の再生を始める。
 * 両方を「出力先があるか」にまとめて見るので、車で片方からもう片方へ移る時も追従する。
 */
object BtAutoPlay {
    private val handler = Handler(Looper.getMainLooper())
    private var connected = false
    private var carProjecting = false

    fun start(app: Context, session: MediaSession) {
        handler.post {
            val am = app.getSystemService(AudioManager::class.java) ?: return@post
            fun bluetooth() = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
                // 26 / 27 は Bluetooth LE Audio のイヤホンとスピーカー
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == 26 || it.type == 27
            }

            val resume = Runnable {
                if (session.isActive && session.controller.playbackState?.state == PlaybackState.STATE_PAUSED) {
                    session.controller.transportControls.play()
                }
            }

            fun update() {
                val now = bluetooth() || carProjecting
                if (now == connected) return
                connected = now
                handler.removeCallbacks(resume)
                if (now) {
                    // 音の出力先が切り替わりきるのを少し待つ
                    handler.postDelayed(resume, 2000)
                } else if (session.isActive) {
                    // すでに止まっていても送る(自動の再開でスマホから鳴らないようにする)
                    session.controller.transportControls.pause()
                }
            }

            // 起動した時点でつながっている機器では、再生を始めない
            connected = bluetooth()
            am.registerAudioDeviceCallback(object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>?) = update()
                override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>?) = update()
            }, handler)
            CarConnection(app).type.observeForever { type ->
                carProjecting = type == CarConnection.CONNECTION_TYPE_PROJECTION
                update()
            }
        }
    }
}
