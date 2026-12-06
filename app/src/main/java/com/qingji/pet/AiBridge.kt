package com.qingji.pet

/**
 * ============================================================
 * AI 指令接口（三层分离核心架构）
 * ------------------------------------------------------------
 * 悬浮窗只做一件事：把用户输入的文字交给 [AiBridge.handleCommand]，
 * 拿到 [PetAction] 后交给 [ActionRouter.route] 执行。
 * 悬浮窗和路由代码永远不需要知道“这句话是怎么理解的”。
 * ============================================================
 */
interface AiBridge {
    /** 理解一句话，返回要执行的动作；理解不了返回 null（由调用方提示用户）。 */
    fun handleCommand(text: String): PetAction?
}

/**
 * 本地规则版（当前默认实现）：关键词匹配 + 自然语言意图与内容提取，不联网。
 * 例如：“帮我创建一个下午3点开会的代办” -> actionId=qingji_new, extras={screen=new, text=下午3点开会}
 */
class LocalRuleAiBridge(
    private val repository: ActionRepository,
) : AiBridge {

    override fun handleCommand(text: String): PetAction? {
        val input = text.trim()
        if (input.isEmpty()) return null

        // 1) 优先识别“创建/新建/提醒/记一下”类意图（避免“创建...代办”被误判成“查看今日清单”）
        val isCreateTodoIntent =
            "创建" in input || "新建" in input || "新增" in input ||
                "记一" in input || "提醒" in input || "加个" in input ||
                "添加" in input || "帮我记" in input
        if (isCreateTodoIntent) {
            val base = repository.findById("qingji_new")
                ?: PetAction("qingji_new", "新建提醒", "com.qingji.todo")
            val payload = extractTodoPayload(input)
            return base.copy(
                extras = base.extras + mapOf(
                    "screen" to "new",
                    "text" to payload,
                    "query" to payload,
                    "raw_text" to input,
                ),
            )
        }

        // 2) 按 actions.json 里的 keywords 匹配，并补齐提取后的 query/text 参数
        repository.findByKeyword(input)?.let { matched ->
            return enrichActionExtras(matched, input)
        }

        // 3) 内置兜底规则（兼容“代办”常见错别字等）
        return when {
            "待办" in input || "代办" in input || "清单" in input || ("今天" in input && ("有" in input || "看" in input)) ->
                repository.findById("qingji_today")
            "微信" in input || "发微信" in input ->
                repository.findById("wechat")
            "支付" in input || "支付宝" in input || "付钱" in input ->
                repository.findById("alipay")
            "导航" in input || ("去" in input && ("哪" in input || "怎么走" in input)) ->
                repository.findById("map_navi")?.let { enrichActionExtras(it, input) }
            "搜索" in input || "搜" in input || "查" in input ->
                repository.findById("browser_search")?.let { enrichActionExtras(it, input) }
            else -> null
        }
    }

    private fun enrichActionExtras(action: PetAction, input: String): PetAction {
        return when (action.actionId) {
            "qingji_new" -> {
                val payload = extractTodoPayload(input)
                action.copy(
                    extras = action.extras + mapOf(
                        "screen" to "new",
                        "text" to payload,
                        "query" to payload,
                        "raw_text" to input,
                    ),
                )
            }
            "map_navi" -> {
                val dest = extractQuery(input, listOf("帮我导航去", "导航去", "导航到", "导航", "怎么走", "去哪"))
                action.copy(extras = action.extras + mapOf("query" to dest))
            }
            "browser_search" -> {
                val q = extractQuery(input, listOf("帮我搜一下", "帮我搜索", "帮我查一下", "搜一下", "查一下", "搜索", "搜", "查"))
                action.copy(extras = action.extras + mapOf("query" to q))
            }
            else -> action
        }
    }

    private fun extractTodoPayload(input: String): String {
        var s = input.trim()
        val prefixes = listOf(
            "请帮我", "帮我", "麻烦帮我", "麻烦", "请",
            "创建一个", "新建一个", "添加一个", "加一个", "加个",
            "创建", "新建提醒", "新建", "新增", "记一下", "提醒我", "提醒",
        )
        var changed = true
        while (changed) {
            changed = false
            for (p in prefixes) {
                if (s.startsWith(p)) {
                    s = s.removePrefix(p).trim()
                    changed = true
                }
            }
        }
        val suffixes = listOf("的待办事项", "的代办事项", "的待办", "的代办", "的提醒", "待办", "代办", "提醒")
        for (suf in suffixes) {
            if (s.endsWith(suf) && s.length > suf.length) {
                s = s.removeSuffix(suf).trim()
            }
        }
        return s.ifBlank { input }
    }

    private fun extractQuery(input: String, prefixes: List<String>): String {
        var s = input.trim()
        for (p in prefixes) {
            if (s.startsWith(p)) {
                s = s.removePrefix(p).trim()
                break
            }
        }
        return s.ifBlank { input }
    }
}

/**
 * 远程 AI 版（预留空实现，以后接 LLM 时填这里）。
 */
class RemoteAiBridge(
    @Suppress("unused") private val apiBaseUrl: String = "",
    @Suppress("unused") private val repository: ActionRepository? = null,
) : AiBridge {
    override fun handleCommand(text: String): PetAction? {
        return null
    }
}

/** 桥的切换：MainActivity 设置里保存这个值，PetFloatingService 启动时按它创建桥。 */
object AiBridgeFactory {
    const val LOCAL = "local"
    const val REMOTE = "remote"

    fun create(kind: String, repository: ActionRepository): AiBridge {
        return when (kind) {
            REMOTE -> RemoteAiBridge(repository = repository)
            else -> LocalRuleAiBridge(repository)
        }
    }
}
