package com.qingji.pet

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class TodoBridgeSummary(
    val todayPendingCount: Int,
    val nearestTodoTitle: String?,
    val fromQingJiTodoApp: Boolean,
)

/**
 * 跨应用待办读取桥：
 * - 优先通过只读 ContentProvider 读取「轻记待办」（com.qingji.todo / com.qingji.todo.love）里的真实今日未完成待办数与最近一条待办；
 * - 若手机上的轻记待办尚未升级包含 petbridge 接口，则自动回退读取小熊猫本地记下的待办列表。
 */
object TodoSyncReader {
    private val AUTHORITIES = listOf(
        "com.qingji.todo.petbridge",
        "com.qingji.todo.love.petbridge",
    )

    suspend fun fetchSummary(context: Context, prefs: PetPrefs): TodoBridgeSummary = withContext(Dispatchers.IO) {
        for (auth in AUTHORITIES) {
            try {
                val uri = Uri.parse("content://$auth/summary")
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val countIdx = cursor.getColumnIndex("pending_count")
                        val nextIdx = cursor.getColumnIndex("nearest_title")
                        val count = if (countIdx >= 0) cursor.getInt(countIdx) else 0
                        val nextTitle = if (nextIdx >= 0) cursor.getString(nextIdx)?.trim()?.takeIf { it.isNotBlank() } else null
                        return@withContext TodoBridgeSummary(
                            todayPendingCount = count.coerceAtLeast(0),
                            nearestTodoTitle = nextTitle,
                            fromQingJiTodoApp = true,
                        )
                    }
                }
            } catch (_: Exception) {
                // 目标 App 尚未开放 petbridge 或未安装，继续尝试下一源
            }
        }

        val local = prefs.getRecentTodos()
        TodoBridgeSummary(
            todayPendingCount = local.size,
            nearestTodoTitle = local.firstOrNull(),
            fromQingJiTodoApp = false,
        )
    }
}
