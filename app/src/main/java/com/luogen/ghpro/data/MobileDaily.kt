package com.luogen.ghpro.data

import android.content.Context
import android.net.TrafficStats
import android.os.Process
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 本 App 今天实际用了多少移动数据。
 *
 * 口径取系统 TrafficStats 的「按 UID + 蜂窝网络」收发总量，而不是只累加下载线程的字节：
 * 浏览仓库、加载头像和图片、搜索、后台轮询通知、下载全部算在里面，
 * 这样和手机自带流量管家里看到的本 App 用量是一套数字。
 *
 * 系统只给累计值，所以每天记一个起点读数，今日用量 = 当前读数 - 起点读数；
 * 跨天时把当前读数换成新起点，从零开始记。
 */
object MobileDaily {
    private const val PREF = "ghpro_mobile_daily"
    private const val KEY_DAY = "day_key"
    private const val KEY_BASE = "day_base"

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)

    private fun todayKey(): String = SimpleDateFormat("yyyyMMdd", Locale.US).format(Date())

    /** 按传输类型（1 = 蜂窝）取本 UID 收发量；Android 11 以下没有这个重载，返回 -1。 */
    private fun uidTransportBytes(uid: Int, rx: Boolean): Long = try {
        val m = TrafficStats::class.java.getMethod(
            if (rx) "getUidRxBytes" else "getUidTxBytes",
            Int::class.javaPrimitiveType, Int::class.javaPrimitiveType
        )
        (m.invoke(null, uid, TRANSPORT_CELLULAR) as? Long) ?: -1L
    } catch (t: Throwable) {
        -1L
    }

    /** 本 UID 的蜂窝收发总和；设备不支持按传输类型统计时返回 -1。 */
    private fun rawCellular(): Long {
        val uid = Process.myUid()
        val rx = uidTransportBytes(uid, rx = true)
        val tx = uidTransportBytes(uid, rx = false)
        if (rx < 0 && tx < 0) return -1L
        return rx.coerceAtLeast(0L) + tx.coerceAtLeast(0L)
    }

    private const val TRANSPORT_CELLULAR = 1

    /** 今日移动数据用量（字节）。系统不支持精确统计时返回 -1，由调用方兜底。 */
    fun todayBytes(ctx: Context): Long {
        val cur = rawCellular()
        if (cur < 0) return -1L
        val sp = prefs(ctx)
        val key = todayKey()
        val savedKey = sp.getString(KEY_DAY, null)
        val base = sp.getLong(KEY_BASE, -1L)
        // 跨天、首次记录、或系统计数被清零（重启后个别机型会归零）都重建起点
        if (savedKey != key || base < 0L || cur < base) {
            sp.edit().putString(KEY_DAY, key).putLong(KEY_BASE, cur).apply()
            return 0L
        }
        return (cur - base).coerceAtLeast(0L)
    }
}
