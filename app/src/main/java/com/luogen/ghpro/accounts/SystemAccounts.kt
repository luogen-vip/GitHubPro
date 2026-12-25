package com.luogen.ghpro.accounts

import android.accounts.Account
import android.accounts.AccountManager
import android.content.Context
import android.os.Bundle

/**
 * 系统账户条目的增删。只维护“一条”当前身份的账户：
 * 系统设置里看到的就是当前登录的这个 GitHub 账号；切号时旧条目换成新的，退出时整条移除。
 */
object SystemAccounts {

    /** 账户类型标识，一经确定不能再改（改了系统里会出现两个类型）。 */
    const val TYPE = "com.luogen.ghpro"

    private fun manager(ctx: Context): AccountManager = AccountManager.get(ctx.applicationContext)

    /** 已经登录时调用：保证系统账户列表里有当前这个登录名。 */
    fun ensure(ctx: Context?, login: String?) {
        val c = ctx ?: return
        runCatching {
            val am = manager(c)
            val name = login?.trim()?.takeIf { it.isNotBlank() } ?: "GitHub Pro"
            val existing = am.getAccountsByType(TYPE)
            if (existing.any { it.name == name }) return
            // 换了账号：先把旧条目摘掉，系统里只留当前这条，避免出现“两个账号”。
            existing.forEach { old -> runCatching { am.removeAccountExplicitly(old) } }
            val account = Account(name, TYPE)
            am.addAccountExplicitly(account, null, Bundle().apply {
                putString("login", login?.trim().orEmpty())
            })
        }
    }

    /** 退出登录 / 清空账号时调用：把系统里的那条账户也删掉。 */
    fun remove(ctx: Context?) {
        val c = ctx ?: return
        runCatching {
            val am = manager(c)
            am.getAccountsByType(TYPE).forEach { acc -> runCatching { am.removeAccountExplicitly(acc) } }
        }
    }

    /** 给设置页显示用：系统里是否已经有本 App 的账户。 */
    fun exists(ctx: Context?): Boolean {
        val c = ctx ?: return false
        return runCatching { manager(c).getAccountsByType(TYPE).isNotEmpty() }.getOrDefault(false)
    }
}
