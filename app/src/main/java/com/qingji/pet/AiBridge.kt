package com.qingji.pet

/**
 * ============================================================
 * AI 指令接口（本次重点架构）
 * ------------------------------------------------------------
 * 悬浮窗只做一件事：把用户输入的文字交给 [AiBridge.handleCommand]，
 * 拿到 [PetAction] 后交给 [ActionRouter.route] 执行。
 * 悬浮窗和路由代码永远不需要知道“这句话是怎么理解的”。
 *
 * 以后接真正的 LLM 时：
 *  1. 新建一个类实现 AiBridge（见下面的 RemoteAiBridge 骨架），
 *     在里面调你的 LLM API，把模型返回解析成 PetAction；
 *  2. 在 MainActivity 的设置里把桥切换成它；
 *  3. 不用改 PetFloatingService、ActionRouter、actions.json 的结构。
 * ============================================================
 */
interface AiBridge {
    /** 理解一句话，返回要执行的动作；理解不了返回 null（由调用方提示用户）。 */
    fun handleCommand(text: String): PetAction?
}

/**
 * 本地规则版（当前默认实现）：关键词匹配，不联网、不调任何 API。
 * 规则全部来自 actions.json 的 keywords 字段 + 几个内置规则，
 * 所以加新软件时改 JSON 就能生效，不用改这段代码。
 */
class LocalRuleAiBridge(
    private val repository: ActionRepository,
) : AiBridge {

    override fun handleCommand(text: String): PetAction? {
        val input = text.trim()
        if (input.isEmpty()) return null

        // 1) 先按 actions.json 里的 keywords 匹配
        repository.findByKeyword(input)?.let { return it }

        // 2) 内置规则（与 JSON 互补）
        val lower = input.lowercase()
        return when {
            "新建" in input || "新增" in input || "记一" in input || "提醒" in input ->
                repository.findById("qingji_new")
                    ?.copy(extras = mapOf("text" to input))
            "待办" in input || "清单" in input || "今天" in input && ("有" in input || "看" in input) ->
                repository.findById("qingji_today")
            "微信" in input || "发微信" in input ->
                repository.findById("wechat")
            "支付" in input || "支付宝" in input || "付钱" in input ->
                repository.findById("alipay")
            "导航" in input || "去" in input && ("哪" in input || "怎么走" in input) ->
                repository.findById("map_navi")
                    ?.copy(extras = mapOf("query" to input))
            "搜索" in input || "搜" in input || "查" in input ->
                repository.findById("browser_search")
                    ?.copy(extras = mapOf("query" to input))
            else -> null
        }
    }
}

/**
 * 远程 AI 版（预留空实现，以后接 LLM 时填这里）。
 *
 * TODO(接 AI 时):
 *  - 在这里调 LLM API（例如 POST 到你的后端 / 直连模型服务），
 *    prompt 里把 actions.json 的动作表（actionId、title、keywords）
 *    一起发给模型，让模型只返回其中某一个 actionId + 参数，
 *    不要让模型自由编造包名或 deepLink。
 *  - 返回前必须校验：actionId 必须在 actions.json 里存在，
 *    targetPackage 必须在 ActionRepository 白名单里，否则返回 null。
 *  - 网络失败 / 超时 / 模型返回非法时返回 null，调用方会提示
 *    “没听懂，试试‘新建提醒’”，并可自动降级到 LocalRuleAiBridge。
 *  - API Key 不要写进代码，放后端或加密存储，不要提交到 Git。
 */
class RemoteAiBridge(
    @Suppress("unused") private val apiBaseUrl: String = "",
    @Suppress("unused") private val repository: ActionRepository? = null,
) : AiBridge {
    override fun handleCommand(text: String): PetAction? {
        // TODO: 接入 LLM API 后实现，见上方注释。现在返回 null 表示“未接通”。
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
