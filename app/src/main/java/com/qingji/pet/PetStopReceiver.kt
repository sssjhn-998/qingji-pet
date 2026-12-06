package com.qingji.pet

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 通知栏“停止宠物”按钮的接收器。 */
class PetStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == PetFloatingService.ACTION_STOP_PET) {
            context.stopService(Intent(context, PetFloatingService::class.java))
        }
    }
}
