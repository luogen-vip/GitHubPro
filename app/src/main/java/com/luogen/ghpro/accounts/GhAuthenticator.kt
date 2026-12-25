package com.luogen.ghpro.accounts

import android.accounts.AbstractAccountAuthenticator
import android.accounts.Account
import android.accounts.AccountAuthenticatorResponse
import android.accounts.AccountManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.IBinder
import com.luogen.ghpro.MainActivity
import com.luogen.ghpro.R
import com.luogen.ghpro.data.Cfg

/**
 * 系统账户认证器：让 GitHub Pro 以「账户类型」的形式出现在系统的
 * 设置 → 账户（或“添加账户”列表）里，和邮件、网盘类 App 一样。
 *
 * 这里只是把系统账户条目和 App 内已登录的 GitHub 身份对齐：
 * 登录 / 切换账号时写入一条系统账户，退出时移除；令牌本身仍以 App 内存储为准，
 * 认证器读取时直接返回当前令牌，不额外造一份，避免两处不一致。
 */
class GhAuthenticator(private val ctx: Context) : AbstractAccountAuthenticator(ctx) {

    /** 点进系统里的这个账户，或系统要求“添加账户”时，都直接打开 App 处理。 */
    private fun openApp(): Intent = Intent(ctx, MainActivity::class.java).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }

    override fun editProperties(
        response: AccountAuthenticatorResponse?,
        accountType: String?
    ): Bundle = Bundle().apply { putParcelable(AccountManager.KEY_INTENT, openApp()) }

    override fun addAccount(
        response: AccountAuthenticatorResponse?,
        accountType: String?,
        authTokenType: String?,
        requiredFeatures: Array<out String>?,
        options: Bundle?
    ): Bundle = Bundle().apply { putParcelable(AccountManager.KEY_INTENT, openApp()) }

    override fun confirmCredentials(
        response: AccountAuthenticatorResponse?,
        account: Account?,
        options: Bundle?
    ): Bundle? = null

    override fun getAuthToken(
        response: AccountAuthenticatorResponse?,
        account: Account?,
        authTokenType: String?,
        options: Bundle?
    ): Bundle {
        val token = Cfg.token
        if (token.isNullOrBlank()) {
            // 没有令牌就别给假凭证，交回 App 去登录。
            return Bundle().apply { putParcelable(AccountManager.KEY_INTENT, openApp()) }
        }
        return Bundle().apply {
            putString(AccountManager.KEY_ACCOUNT_NAME, account?.name)
            putString(AccountManager.KEY_ACCOUNT_TYPE, SystemAccounts.TYPE)
            putString(AccountManager.KEY_AUTHTOKEN, token)
        }
    }

    override fun getAuthTokenLabel(authTokenType: String?): String =
        ctx.getString(R.string.account_type_label)

    override fun updateCredentials(
        response: AccountAuthenticatorResponse?,
        account: Account?,
        authTokenType: String?,
        options: Bundle?
    ): Bundle? = null

    override fun hasFeatures(
        response: AccountAuthenticatorResponse?,
        account: Account?,
        features: Array<out String>?
    ): Bundle = Bundle().apply { putBoolean(AccountManager.KEY_BOOLEAN_RESULT, false) }

    /**
     * 用户在系统设置里点“移除账户”时，系统会先问这里允不允许。
     * 允许的同时顺手退出 App 内登录，避免“系统里删了、App 里还登着”的不一致。
     */
    override fun getAccountRemovalAllowed(
        response: AccountAuthenticatorResponse?,
        account: Account
    ): Bundle {
        SystemAccounts.remove(ctx)
        Cfg.logoutPreservingSettings()
        return Bundle().apply { putBoolean(AccountManager.KEY_BOOLEAN_RESULT, true) }
    }
}

/** 系统绑定认证器的入口服务。 */
class GhAuthenticatorService : Service() {
    private lateinit var authenticator: GhAuthenticator

    override fun onCreate() {
        super.onCreate()
        authenticator = GhAuthenticator(this)
    }

    override fun onBind(intent: Intent?): IBinder = authenticator.iBinder
}
