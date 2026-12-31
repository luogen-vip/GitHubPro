package com.luogen.ghpro.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.luogen.ghpro.data.Reader

/** 通知栏“停止朗读”按钮：不打开 App 也能停。 */
class ReadStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Reader.ACTION_STOP) Reader.stop()
    }
}
