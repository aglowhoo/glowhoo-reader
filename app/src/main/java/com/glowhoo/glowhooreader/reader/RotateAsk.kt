package com.glowhoo.glowhooreader.reader

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.OrientationEventListener
import android.view.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * 端末の向きが変わったとき、すぐには画面を回さず、切り替えるかを聞く（3.17）。
 * 向きを変えるとページを組み直すので（タブレットで2秒ほど）、間違って傾けただけで待たされないようにする。
 *
 * - 端末の自動回転がオンのとき：画面を今の縦・横に留めておき、端末の縦横が変わったら [asking] に入れる
 * - オフのとき：何も聞かず、画面の向きは端末にまかせる
 */
class RotateAsk(private val activity: Activity) {
    /** 切り替えるかを聞いている向き（Configuration.ORIENTATION_…）。聞いていなければ null */
    var asking by mutableStateOf<Int?>(null)
        private set

    private val main = Handler(Looper.getMainLooper())
    private val current: Int get() = activity.resources.configuration.orientation

    /** 留めている縦・横。留めていなければ null */
    private var held: Int? = null

    /** 端末の縦横。落ち着いたものだけを入れる */
    private var posture = current
    private var candidate = posture
    private val settle = Runnable {
        if (candidate == posture) return@Runnable
        posture = candidate
        if (posture != (held ?: current)) asking = posture
    }

    /** 角度 0 のとき（端末のもとの向き）が縦長か */
    private val naturalPortrait: Boolean = run {
        val turned = activity.display?.rotation.let { it == Surface.ROTATION_90 || it == Surface.ROTATION_270 }
        (current == Configuration.ORIENTATION_PORTRAIT) != turned
    }

    private val sensor = object : OrientationEventListener(activity) {
        override fun onOrientationChanged(degrees: Int) {
            if (degrees == ORIENTATION_UNKNOWN) return // 平らに置いているとき
            val fromUpright = degrees % 180
            val upright = when {
                fromUpright <= NEAR || fromUpright >= 180 - NEAR -> true
                fromUpright in 90 - NEAR..90 + NEAR -> false
                else -> return // 斜めのあいだは、まだ決めない
            }
            val now = if (upright == naturalPortrait) Configuration.ORIENTATION_PORTRAIT else Configuration.ORIENTATION_LANDSCAPE
            if (now == candidate) return
            candidate = now
            main.removeCallbacks(settle)
            main.postDelayed(settle, SETTLE_MS)
        }
    }

    private val settingObserver = object : ContentObserver(main) {
        override fun onChange(selfChange: Boolean) = apply()
    }

    fun start() {
        activity.contentResolver.registerContentObserver(
            Settings.System.getUriFor(Settings.System.ACCELEROMETER_ROTATION), false, settingObserver,
        )
        apply()
    }

    fun stop() {
        activity.contentResolver.unregisterContentObserver(settingObserver)
        sensor.disable()
        main.removeCallbacks(settle)
        candidate = posture
    }

    /** ok なら聞いていた向きに切り替える。そうでなければ今の向きのまま（次に端末の縦横が変わるまで聞かない） */
    fun answer(ok: Boolean) {
        val to = asking ?: return
        asking = null
        if (ok) hold(to)
    }

    private fun apply() {
        val auto = Settings.System.getInt(activity.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
        if (auto && !activity.isInMultiWindowMode) {
            hold(held ?: current)
            sensor.enable()
        } else {
            sensor.disable()
            main.removeCallbacks(settle)
            asking = null
            posture = current
            candidate = posture
            held = null
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    /** 縦か横に留める。上下・左右が逆になるだけの回転は、組み直しが要らないので端末にまかせる */
    private fun hold(orientation: Int) {
        held = orientation
        activity.requestedOrientation =
            if (orientation == Configuration.ORIENTATION_LANDSCAPE) ActivityInfo.SCREEN_ORIENTATION_USER_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_USER_PORTRAIT
    }

    private companion object {
        /** まっすぐから何度までを、その向きとみなすか */
        const val NEAR = 30
        /** 向きが落ち着いたとみなすまでの時間 */
        const val SETTLE_MS = 500L
    }
}
