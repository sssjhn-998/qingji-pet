package com.qingji.pet

import android.app.ActivityManager
import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.provider.Settings

/**
 * 后台常驻保活助手（参考轻记待办防划掉后台机制）：
 * - 服务声明 stopWithTask="false" + START_STICKY；
 * - 用户划掉最近任务（onTaskRemoved）时通过 AlarmManager 1.2 秒后自动拉起复活；
 * - 手机重启或覆盖安装后通过 PetBootReceiver 自动恢复悬浮红熊猫。
 */
object PetKeepAlive {

    private const val REVIVE_REQ_CODE = 3101

    @Suppress("DEPRECATION")
    fun isPetServiceRunning(context: Context): Boolean {
        if (PetFloatingService.isRunning) return true
        return try {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return false
            am.getRunningServices(100).any {
                it.service.className == PetFloatingService::class.java.name
            }
        } catch (_: Exception) {
            false
        }
    }

    fun startPetIfWanted(context: Context) {
        val prefs = PetPrefs(context)
        if (!prefs.keepAliveEnabled || !prefs.petWantedRunning || prefs.isHiddenNow) return
        if (!Settings.canDrawOverlays(context)) return
        val intent = Intent(context, PetFloatingService::class.java)
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        } catch (_: Exception) {
        }
    }

    fun scheduleRevive(context: Context, delayMs: Long = 1_200L) {
        val prefs = PetPrefs(context)
        if (!prefs.keepAliveEnabled || !prefs.petWantedRunning || prefs.isHiddenNow) return
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        val pi = revivePendingIntent(context)
        val triggerAt = SystemClock.elapsedRealtime() + delayMs
        try {
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
        } catch (_: Exception) {
            try {
                am.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, pi)
            } catch (_: Exception) {}
        }
    }

    fun cancelRevive(context: Context) {
        val am = context.getSystemService(Context.ALARM_SERVICE) as? AlarmManager ?: return
        try {
            am.cancel(revivePendingIntent(context))
        } catch (_: Exception) {}
    }

    private fun revivePendingIntent(context: Context): PendingIntent {
        val intent = Intent(context, PetReviveReceiver::class.java)
            .setAction(PetReviveReceiver.ACTION_REVIVE_PET)
        return PendingIntent.getBroadcast(
            context,
            REVIVE_REQ_CODE,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

class PetReviveReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_REVIVE_PET = "com.qingji.pet.ACTION_REVIVE_PET"
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_REVIVE_PET) {
            PetKeepAlive.startPetIfWanted(context)
        }
    }
}

class PetBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_BOOT_COMPLETED || action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            PetKeepAlive.startPetIfWanted(context)
        }
    }
}
