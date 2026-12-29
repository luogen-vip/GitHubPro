package com.luogen.ghpro.util

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/**
 * 后台存活相关的系统入口。
 *
 * 这里只做「引导用户去系统里放行」，不假装自己能绕过厂商策略：
 * 电池优化白名单和自启动权限都必须由用户在系统界面里点同意，App 无权自行授予。
 */
object BootHelp {

    /** 是否已被排除在电池优化之外（也就是允许后台自由跑）。 */
    fun ignoringBattery(ctx: Context): Boolean = runCatching {
        val pm = ctx.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return false
        pm.isIgnoringBatteryOptimizations(ctx.packageName)
    }.getOrDefault(false)

    /**
     * 弹系统对话框请求加入电池优化白名单。
     * 部分机型/系统版本没有这个直跳入口，退回到电池优化列表页，再不行就开应用详情。
     */
    @SuppressLint("BatteryLife")
    fun requestIgnoreBattery(ctx: Context) {
        val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
            .setData(Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { ctx.startActivity(direct) }.isSuccess) return

        val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (runCatching { ctx.startActivity(list) }.isSuccess) return

        openAppDetails(ctx)
    }

    /**
     * 打开厂商的自启动管理页。各家包名不同，逐个试；一处都没开起来就退到应用详情页，
     * 让用户自己从“权限 / 自启动”里找。
     */
    fun openAutoStart(ctx: Context) {
        val candidates = mutableListOf<Intent>()
        when {
            isMiui() || isXiaomi() -> {
                candidates += Intent().setClassName(
                    "com.miui.securitycenter",
                    "com.miui.permcenter.autostart.AutoStartManagementActivity"
                )
                candidates += Intent().setClassName(
                    "com.miui.securitycenter",
                    "com.miui.powercenter.PowerSettings"
                )
            }
            isHuawei() || isHonor() -> {
                candidates += Intent().setClassName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"
                )
                candidates += Intent().setClassName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.optimize.process.ProtectActivity"
                )
                candidates += Intent().setClassName(
                    "com.huawei.systemmanager",
                    "com.huawei.systemmanager.appcontrol.activity.StartupAppControlActivity"
                )
            }
            isOppo() || isOnePlus() || isRealme() -> {
                candidates += Intent().setClassName(
                    "com.coloros.safecenter",
                    "com.coloros.safecenter.permission.startup.StartupAppListActivity"
                )
                candidates += Intent().setClassName(
                    "com.oplus.safecenter",
                    "com.oplus.safecenter.permission.startup.StartupAppListActivity"
                )
                candidates += Intent().setClassName(
                    "com.coloros.oppoguardelf",
                    "com.coloros.powermanager.fuelgaue.PowerUsageModelActivity"
                )
            }
            isVivo() || isIqoo() -> {
                candidates += Intent().setClassName(
                    "com.vivo.permissionmanager",
                    "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"
                )
                candidates += Intent().setClassName(
                    "com.iqoo.secure",
                    "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"
                )
            }
            isMeizu() -> {
                candidates += Intent().setClassName(
                    "com.meizu.safe",
                    "com.meizu.safe.permission.SmartBGActivity"
                )
                candidates += Intent().setClassName(
                    "com.meizu.safe",
                    "com.meizu.safe.powerui.PowerAppPermissionActivity"
                )
            }
            isSamsung() -> {
                candidates += Intent().setClassName(
                    "com.samsung.android.lool",
                    "com.samsung.android.sm.ui.battery.BatteryActivity"
                )
                candidates += Intent().setClassName(
                    "com.samsung.android.sm",
                    "com.samsung.android.sm.ui.battery.BatteryActivity"
                )
            }
        }
        candidates.forEach { it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        for (i in candidates) {
            if (runCatching { ctx.startActivity(i) }.isSuccess) return
        }
        openAppDetails(ctx)
    }

    private fun openAppDetails(ctx: Context) {
        val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
            .setData(Uri.parse("package:${ctx.packageName}"))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { ctx.startActivity(i) }
    }

    private fun brand(): String = (Build.BRAND ?: "").lowercase()
    private fun manufacturer(): String = (Build.MANUFACTURER ?: "").lowercase()

    private fun isXiaomi() = manufacturer().contains("xiaomi")
    private fun isMiui() = (runCatching {
        val c = Class.forName("android.os.SystemProperties")
        val get = c.getMethod("get", String::class.java)
        (get.invoke(null, "ro.miui.ui.version.name") as? String).orEmpty()
    }.getOrNull() ?: "").isNotEmpty() || brand() == "redmi" || brand() == "poco"

    private fun isHuawei() = manufacturer().contains("huawei") || brand() == "huawei"
    private fun isHonor() = manufacturer().contains("honor") || brand() == "honor"
    private fun isOppo() = manufacturer().contains("oppo") || brand() == "oppo"
    private fun isOnePlus() = manufacturer().contains("oneplus") || brand() == "oneplus"
    private fun isRealme() = manufacturer().contains("realme") || brand() == "realme"
    private fun isVivo() = manufacturer().contains("vivo") || brand() == "vivo"
    private fun isIqoo() = brand() == "iqoo" || manufacturer().contains("iqoo")
    private fun isMeizu() = manufacturer().contains("meizu") || brand() == "meizu"
    private fun isSamsung() = manufacturer().contains("samsung") || brand() == "samsung"
}
