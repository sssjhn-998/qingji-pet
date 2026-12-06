package com.qingji.pet

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * 动作表仓库：读 assets/actions.json，并维护“可启动包名白名单”。
 *
 * 加新软件的标准流程（不用改核心代码）：
 *  1. 在 assets/actions.json 里加一行（actionId / title / targetPackage / keywords）；
 *  2. 如果是新包名，把它也加到下面的 ALLOWED_PACKAGES；
 *  3. 在 AndroidManifest 的 <queries> 里加一行 <package android:name="新包名" />，
 *     否则 Android 11+ 上查不到这个 App 是否安装。
 *  4. 重新编译安装即可，LocalRuleAiBridge 会自动按 keywords 匹配到它。
 */
class ActionRepository(private val context: Context) {

    companion object {
        /** 可启动包名白名单（与 actions.json 保持一致）。不在里面的包一律不启动。 */
        val ALLOWED_PACKAGES = setOf(
            "com.qingji.todo",          // 轻记待办
            "com.tencent.mm",            // 微信
            "com.eg.android.AlipayGphone", // 支付宝
            "com.autonavi.minimap",      // 高德地图
            "com.baidu.BaiduMap",        // 百度地图
            "com.android.chrome",        // Chrome 浏览器
            "com.tencent.mtt",           // QQ 浏览器（备用）
        )

        fun isAllowedPackage(pkg: String): Boolean = pkg in ALLOWED_PACKAGES
    }

    data class ActionEntry(val action: PetAction, val keywords: List<String>)

    private val entries: List<ActionEntry> by lazy { load() }

    fun all(): List<PetAction> = entries.map { it.action }

    fun findById(actionId: String): PetAction? =
        entries.firstOrNull { it.action.actionId == actionId }?.action

    /** 按关键词匹配：输入包含任一 keyword 即命中（取 keywords 最长、命中最多的优先）。 */
    fun findByKeyword(input: String): PetAction? {
        var best: ActionEntry? = null
        var bestScore = 0
        for (e in entries) {
            var score = 0
            for (kw in e.keywords) {
                if (kw.isNotEmpty() && kw in input) score += kw.length
            }
            if (score > bestScore) {
                bestScore = score
                best = e
            }
        }
        return best?.action
    }

    private fun load(): List<ActionEntry> {
        return try {
            val text = context.assets.open("actions.json").bufferedReader().readText()
            val arr = JSONArray(text)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val extras = mutableMapOf<String, String>()
                    o.optJSONObject("extras")?.let { jo ->
                        jo.keys().forEach { k -> extras[k] = jo.optString(k) }
                    }
                    val keywords = mutableListOf<String>()
                    o.optJSONArray("keywords")?.let { ka ->
                        for (j in 0 until ka.length()) keywords += ka.optString(j)
                    }
                    val fallback = when (o.optString("fallback", "TOAST_AND_STORE")) {
                        "TOAST_ONLY" -> FallbackBehavior.TOAST_ONLY
                        "TOAST_AND_WEB_SEARCH" -> FallbackBehavior.TOAST_AND_WEB_SEARCH
                        else -> FallbackBehavior.TOAST_AND_STORE
                    }
                    add(
                        ActionEntry(
                            action = PetAction(
                                actionId = o.optString("actionId"),
                                title = o.optString("title"),
                                targetPackage = o.optString("targetPackage", ""),
                                deepLink = o.optString("deepLink").takeIf { it.isNotBlank() },
                                extras = extras,
                                fallback = fallback,
                            ),
                            keywords = keywords,
                        )
                    )
                }
            }
        } catch (e: Exception) {
            // actions.json 读不到时退回内置最小表，保证宠物还能打开轻记待办
            listOf(
                ActionEntry(
                    PetAction("qingji_new", "新建提醒", "com.qingji.todo"),
                    listOf("新建提醒", "新建", "提醒"),
                ),
                ActionEntry(
                    PetAction("qingji_today", "今日清单", "com.qingji.todo"),
                    listOf("今日清单", "待办", "清单"),
                ),
            )
        }
    }
}
