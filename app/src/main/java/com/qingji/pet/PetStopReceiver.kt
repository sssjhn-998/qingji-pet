package com.qingji.pet

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 通知栏“停止宠物”按钮的接收器：关闭服务并取消自动复活。 */
class PetStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == PetFloatingService.ACTION_STOP_PET) {
            PetPrefs(context).petWantedRunning = false
            PetKeepAlive.cancelRevive(context)
            context.stopService(Intent(context, PetFloatingService::class.java))
        }
    }
}
