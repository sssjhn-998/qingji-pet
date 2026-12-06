package com.qingji.pet

/**
 * 统一动作：悬浮窗 / AI / 主界面之间只传这个对象，不直接传 Intent。
 *
 * @param actionId 唯一标识，如 "qingji_new"（actions.json 里的 id）
 * @param title 给用户看的名字，如“新建提醒”
 * @param targetPackage 目标 App 包名，如 "com.qingji.todo"；浏览器搜索等无固定 App 时可为空
 * @param deepLink 优先尝试的链接，如 "https://www.baidu.com/s?wd={query}"；
 *   支持占位符 {query} / {text}，由 ActionRouter 用 extras 里的 query/text 替换。
 *   轻记待办目前没有对外 deepLink，留空即可，路由会退到包名启动。
 * @param extras 附加参数，如 {"screen":"new"}、{"query":"明天开会"}
 * @param fallback 目标打不开时的行为
 */
data class PetAction(
    val actionId: String,
    val title: String,
    val targetPackage: String = "",
    val deepLink: String? = null,
    val extras: Map<String, String> = emptyMap(),
    val fallback: FallbackBehavior = FallbackBehavior.TOAST_AND_STORE,
)

enum class FallbackBehavior {
    /** 只 Toast 提示 */
    TOAST_ONLY,
    /** Toast 提示 + 引导去应用商店（默认） */
    TOAST_AND_STORE,
    /** Toast 提示 + 用浏览器打开搜索页 */
    TOAST_AND_WEB_SEARCH,
}
