package com.qingji.pet

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat

/**
 * 独立轻量进程（:pet）的无障碍防杀守护服务（复刻轻记待办 IslandAccessibilityService 保活架构）：
 * - 与主界面进程完全隔离：从最近任务划掉关闭轻记宠物主 App 时，:pet 进程由系统托管持续存活，小熊猫不会消失；
 * - 零屏幕内容读取（canRetrieveWindowContent=false），绝不读取任何隐私文字；
 * - 服务连接与亮屏解锁时自动检查并拉起悬浮红熊猫。
 */
class PetAccessibilityService : AccessibilityService() {

    companion object {
        fun isEnabled(context: Context): Boolean {
            return try {
                val expected = ComponentName(context, PetAccessibilityService::class.java).flattenToString()
                val enabled = Settings.Secure.getString(
                    context.contentResolver,
                    Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                ).orEmpty()
                enabled.split(':').any { it.equals(expected, ignoreCase = true) }
            } catch (_: Exception) {
                false
            }
        }
    }

    private var unlockReceiverRegistered = false

    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_USER_PRESENT) {
                if (!PetFloatingService.isRunning) {
                    PetKeepAlive.startPetIfWanted(this@PetAccessibilityService)
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        if (!unlockReceiverRegistered) {
            val filter = IntentFilter(Intent.ACTION_USER_PRESENT)
            ContextCompat.registerReceiver(
                this,
                unlockReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
            unlockReceiverRegistered = true
        }
        // 无障碍服务连上后，如果用户开启了宠物，自动确保悬浮窗在运行
        if (!PetFloatingService.isRunning) {
            PetKeepAlive.startPetIfWanted(this)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 不读取任何屏幕内容，仅借系统托管的无障碍生命周期保持 :pet 独立进程不被划掉后台误杀
    }

    override fun onInterrupt() {
        // 无需额外处理
    }

    override fun onDestroy() {
        if (unlockReceiverRegistered) {
            try {
                unregisterReceiver(unlockReceiver)
            } catch (_: Exception) {}
            unlockReceiverRegistered = false
        }
        super.onDestroy()
    }
}
