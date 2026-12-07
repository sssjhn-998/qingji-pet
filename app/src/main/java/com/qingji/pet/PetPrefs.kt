package com.qingji.pet

import android.content.Context
import org.json.JSONArray

/**
 * 轻量偏好：宠物大小、保活守护、边栏自动隐藏、休息提醒、本地待办摘要及大模型配置。
 * 全部仅存储在设备本地 SharedPreferences，API Key 绝不写入代码或上传仓库。
 */
class PetPrefs(context: Context) {
    private val sp = context.getSharedPreferences("pet_prefs", Context.MODE_PRIVATE)

    var petSizeDp: Int
        get() = sp.getInt("pet_size_dp", 110)
        set(v) { sp.edit().putInt("pet_size_dp", v.coerceIn(70, 160)).apply() }

    var hiddenUntilMillis: Long
        get() = sp.getLong("hidden_until", 0L)
        set(v) { sp.edit().putLong("hidden_until", v).apply() }

    val isHiddenNow: Boolean get() = System.currentTimeMillis() < hiddenUntilMillis

    var petWantedRunning: Boolean
        get() = sp.getBoolean("pet_wanted_running", false)
        set(v) { sp.edit().putBoolean("pet_wanted_running", v).apply() }

    var keepAliveEnabled: Boolean
        get() = sp.getBoolean("keep_alive_enabled", true)
        set(v) { sp.edit().putBoolean("keep_alive_enabled", v).apply() }

    var autoEdgeHide: Boolean
        get() = sp.getBoolean("auto_edge_hide", true)
        set(v) { sp.edit().putBoolean("auto_edge_hide", v).apply() }

    var restIntervalMinutes: Int
        get() = sp.getInt("rest_interval_min", 45)
        set(v) { sp.edit().putInt("rest_interval_min", v.coerceIn(0, 180)).apply() }

    var aiBridgeKind: String
        get() = sp.getString("ai_bridge", AiBridgeFactory.LOCAL) ?: AiBridgeFactory.LOCAL
        set(v) { sp.edit().putString("ai_bridge", v).apply() }

    var llmBaseUrl: String
        get() = sp.getString("llm_base_url", "https://api.deepseek.com/v1") ?: "https://api.deepseek.com/v1"
        set(v) { sp.edit().putString("llm_base_url", v.trim()).apply() }

    var llmModel: String
        get() = sp.getString("llm_model", "deepseek-chat") ?: "deepseek-chat"
        set(v) { sp.edit().putString("llm_model", v.trim()).apply() }

    var llmApiKey: String
        get() = sp.getString("llm_api_key", "") ?: ""
        set(v) { sp.edit().putString("llm_api_key", v.trim()).apply() }

    var lastX: Int
        get() = sp.getInt("last_x", -1)
        set(v) { sp.edit().putInt("last_x", v).apply() }

    var lastY: Int
        get() = sp.getInt("last_y", -1)
        set(v) { sp.edit().putInt("last_y", v).apply() }

    fun addRecentTodo(text: String) {
        val clean = text.trim()
        if (clean.isEmpty()) return
        val list = getRecentTodos().toMutableList()
        list.remove(clean)
        list.add(0, clean)
        val arr = JSONArray()
        list.take(5).forEach { arr.put(it) }
        sp.edit().putString("recent_todos", arr.toString()).apply()
    }

    fun getRecentTodos(): List<String> {
        val raw = sp.getString("recent_todos", null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i).trim()
                    if (s.isNotEmpty()) add(s)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
