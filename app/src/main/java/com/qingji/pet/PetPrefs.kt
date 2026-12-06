package com.qingji.pet

import android.content.Context

/**
 * 轻量偏好：宠物大小、隐藏到何时、AI 桥选择及大模型本地配置。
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
}
