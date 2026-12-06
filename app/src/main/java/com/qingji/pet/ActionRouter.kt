package com.qingji.pet

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast

/**
 * 统一动作路由层：所有“跳到别的软件”都走这里。
 *
 * 优先级（固定不变，AiBridge / 悬浮窗都不用关心细节）：
 *  1. deepLink（替换 {query}/{text} 占位符后，用 ACTION_VIEW 打开）
 *  2. targetPackage 的启动 Intent（getLaunchIntentForPackage）
 *  3. fallback：按 PetAction.fallback 决定 —— Toast / 应用商店 / 浏览器搜索
 *
 * 安全原则：只启动白名单里的包。
 * 白名单 = assets/actions.json 里配置的包名 + ActionRepository.ALLOWED_PACKAGES。
 * 不在白名单里的包名一律拒绝启动，只 Toast 提示，不执行任意代码、不反射调 Activity。
 */
object ActionRouter {

    fun isInstalled(context: Context, packageName: String): Boolean {
        if (packageName.isBlank()) return false
        return try {
            context.packageManager.getPackageInfo(packageName, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }

    /** 执行一个动作，返回是否成功跳走。 */
    fun route(context: Context, action: PetAction): Boolean {
        // —— 安全检查：只允许白名单包名 ——
        if (action.targetPackage.isNotBlank() &&
            !ActionRepository.isAllowedPackage(action.targetPackage)
        ) {
            Toast.makeText(context, "这个软件不在白名单里，不能打开", Toast.LENGTH_LONG).show()
            return false
        }

        // 1) deepLink 优先
        val link = action.deepLink?.let { fillPlaceholders(it, action.extras) }
        if (!link.isNullOrBlank()) {
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(link)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                    action.targetPackage.takeIf { it.isNotBlank() }?.let { setPackage(it) }
                    action.extras.forEach { (k, v) -> putExtra(k, v) }
                }
                context.startActivity(intent)
                return true
            } catch (e: ActivityNotFoundException) {
                // deepLink 打不开，继续往下走包名启动
            }
        }

        // 2) 包名启动
        if (action.targetPackage.isNotBlank()) {
            val launch = context.packageManager.getLaunchIntentForPackage(action.targetPackage)
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                action.extras.forEach { (k, v) -> launch.putExtra(k, v) }
                // 若是新建待办并携带了内容，顺带写入剪贴板作为兜底（在目标 App 未适配外部 Intent 时也可直接粘贴）
                val todoText = action.extras["text"]?.trim()
                if (action.actionId == "qingji_new" && !todoText.isNullOrBlank()) {
                    try {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("qingji_todo", todoText))
                    } catch (_: Exception) {}
                }
                try {
                    context.startActivity(launch)
                    return true
                } catch (e: ActivityNotFoundException) {
                    // 走 fallback
                }
            }
        }

        // 3) fallback
        when (action.fallback) {
            FallbackBehavior.TOAST_ONLY -> {
                Toast.makeText(context, "打不开「${action.title}」，请检查是否安装了对应软件", Toast.LENGTH_LONG).show()
            }
            FallbackBehavior.TOAST_AND_STORE -> {
                Toast.makeText(context, "没有安装「${action.title}」对应的软件，正在打开应用商店", Toast.LENGTH_LONG).show()
                openStore(context, action.targetPackage)
            }
            FallbackBehavior.TOAST_AND_WEB_SEARCH -> {
                Toast.makeText(context, "打不开「${action.title}」，改用浏览器搜索", Toast.LENGTH_LONG).show()
                val q = action.extras["query"] ?: action.title
                try {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://www.baidu.com/s?wd=" + Uri.encode(q)))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                } catch (e: ActivityNotFoundException) {
                    // 浏览器也没有，提示已出过，不再重复
                }
            }
        }
        return false
    }

    private fun fillPlaceholders(template: String, extras: Map<String, String>): String {
        var out = template
        val q = extras["query"] ?: extras["text"] ?: ""
        out = out.replace("{query}", Uri.encode(q)).replace("{text}", Uri.encode(q))
        return out
    }

    private fun openStore(context: Context, packageName: String) {
        if (packageName.isBlank()) return
        try {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$packageName"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        } catch (e: ActivityNotFoundException) {
            try {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=$packageName"))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e2: ActivityNotFoundException) {
                // 无商店也无浏览器，忽略
            }
        }
    }
}
