package com.qingji.pet

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * AI 理解层统一返回：
 * - [action]：需要跳转执行的白名单动作（纯聊天时为 null）
 * - [reply]：红熊猫团团对用户的气泡回复（可由大模型生成，也可由本地规则生成）
 */
data class AiResponse(
    val action: PetAction? = null,
    val reply: String? = null,
)

/**
 * ============================================================
 * AI 指令接口（三层分离核心架构）
 * ------------------------------------------------------------
 * 悬浮窗只做一件事：把用户输入的文字交给 [AiBridge.handleCommand]，
 * 拿到 [AiResponse] 后把 [AiResponse.action] 交给 [ActionRouter.route] 执行。
 * ============================================================
 */
interface AiBridge {
    suspend fun handleCommand(text: String): AiResponse
}

/**
 * 增强版智能本地规则桥（零延迟、免密钥、断网可用）：
 *  1) 自动识别自然时间日程（如“明天早上9点开会”“后天下午交报告”“半小时后喝水”）→ qingji_new
 *  2) 兼容显式指令（创建/新建/提醒/代办/导航/搜索/微信/支付宝）
 *  3) 支持日常闲聊、问时间等轻量互动，不再动辄回“没听懂”
 */
class LocalRuleAiBridge(
    private val repository: ActionRepository,
) : AiBridge {

    private val timeRegex = Regex(
        "(今天|明天|后天|大后天|今晚|明早|明晚|下周[一二三四五六日天]?|周[一二三四五六日天]|星期[一二三四五六日天]|" +
            "早上|上午|中午|下午|傍晚|晚上|凌晨|\\d{1,2}\\s*点|[一二两三四五六七八九十]+\\s*点|\\d{1,2}:\\d{2}|半小时后|[一二两三四五六七八九十\\d]+\\s*(分钟|小时)后)"
    )

    override suspend fun handleCommand(text: String): AiResponse {
        val input = text.trim()
        if (input.isEmpty()) return AiResponse()

        // 0) 问时间 / 日期
        if (("几点" in input || "什么时间" in input || "今天几号" in input || "星期几" in input) && input.length <= 12) {
            val nowStr = SimpleDateFormat("M月d日 EEEE HH:mm", Locale.CHINA).format(Date())
            return AiResponse(reply = "现在是 $nowStr 哦～")
        }

        // 1) 显式“创建/新建/提醒/记一下”意图
        val isExplicitCreate =
            "创建" in input || "新建" in input || "新增" in input ||
                "记一" in input || "提醒" in input || "加个" in input ||
                "添加" in input || "帮我记" in input || "定个" in input
        if (isExplicitCreate) {
            return buildNewTodoResponse(input)
        }

        // 2) 查看待办 / 清单（排除带具体时间的日程创建）
        val isViewList =
            ("看看" in input || "查看" in input || "打开" in input || "今日" in input || "今天的" in input) &&
                ("待办" in input || "代办" in input || "清单" in input)
        if (isViewList) {
            val act = repository.findById("qingji_today")
            return AiResponse(action = act, reply = "好嘞，带你看看今日清单～")
        }

        // 3) 明确软件/功能关键词（微信、支付宝、导航、搜索）
        val explicitAppAction = when {
            "微信" in input -> repository.findById("wechat")
            "支付宝" in input || "付钱" in input || "付款" in input -> repository.findById("alipay")
            "导航" in input || ("怎么走" in input) || ("去" in input && "哪" in input) ->
                repository.findById("map_navi")?.let { enrichActionExtras(it, input) }
            "搜索" in input || "搜一下" in input || "查一下" in input || input.startsWith("搜") || input.startsWith("查") ->
                repository.findById("browser_search")?.let { enrichActionExtras(it, input) }
            else -> null
        }
        if (explicitAppAction != null) {
            return AiResponse(action = explicitAppAction)
        }

        // 4) 自然日程识别：包含时间词 + 事项内容（例如“明天早上9点开会”、“下午3点取快递”、“今晚8点跑步”）
        if (timeRegex.containsMatchIn(input) && input.length >= 4 && !input.endsWith("?") && !input.endsWith("？")) {
            return buildNewTodoResponse(input)
        }

        // 5) actions.json 通用关键词匹配
        repository.findByKeyword(input)?.let { matched ->
            return AiResponse(action = enrichActionExtras(matched, input))
        }

        // 6) 轻记待办兜底
        if ("待办" in input || "代办" in input || "清单" in input) {
            return AiResponse(action = repository.findById("qingji_today"))
        }

        // 7) 轻量闲聊（更像有生命力的小熊猫）
        val chatReply = when {
            "你好" in input || "哈喽" in input || "在吗" in input || "团团" in input ->
                "我在呢！告诉我日程或想打开的软件就行～"
            "累" in input || "困" in input || "难过" in input ->
                "抱抱你！先歇一会儿，喝口温水吧～"
            "谢谢" in input || "棒" in input || "可爱" in input ->
                "嘿嘿，能帮到你我最开心啦！"
            "天气" in input -> {
                val searchAct = repository.findById("browser_search")
                    ?.copy(extras = mapOf("query" to input))
                return AiResponse(action = searchAct, reply = "我帮你搜一下天气～")
            }
            else -> null
        }
        if (chatReply != null) {
            return AiResponse(reply = chatReply)
        }

        return AiResponse(
            reply = "没听懂，可以说“明天早上9点开会”或到主界面接入大模型 AI～",
        )
    }

    private fun buildNewTodoResponse(input: String): AiResponse {
        val base = repository.findById("qingji_new")
            ?: PetAction("qingji_new", "新建提醒", "com.qingji.todo")
        val payload = extractTodoPayload(input)
        val act = base.copy(
            extras = base.extras + mapOf(
                "screen" to "new",
                "text" to payload,
                "query" to payload,
                "raw_text" to input,
            ),
        )
        return AiResponse(
            action = act,
            reply = "记下啦「$payload」，正在打开轻记待办～",
        )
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
            "创建一个", "新建一个", "添加一个", "加一个", "加个", "定一个", "定个",
            "创建", "新建提醒", "新建", "新增", "记一下", "提醒我", "提醒", "帮我记",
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
 * 远程大模型 AI 桥（标准 OpenAI Chat Completions 兼容协议）：
 * - 支持 DeepSeek、通义千问（DashScope）、Kimi（Moonshot）、智谱 GLM、OpenAI 等任意兼容接口；
 * - API Key 仅由用户在 App 设置页填写并保存在本机，不硬编码、不上传 Git；
 * - 严格安全校验：模型只能从 actions.json 的白名单 actionId 中选择，绝不执行任意包名或代码；
 * - 未填 API Key / 网络超时 / 解析异常时，自动静默降级到智能本地规则桥，保证随时可用。
 */
class RemoteAiBridge(
    private val apiBaseUrl: String,
    private val model: String,
    private val apiKey: String,
    private val repository: ActionRepository,
    private val fallbackBridge: LocalRuleAiBridge = LocalRuleAiBridge(repository),
) : AiBridge {

    override suspend fun handleCommand(text: String): AiResponse {
        val input = text.trim()
        if (input.isEmpty()) return AiResponse()
        if (apiKey.isBlank() || apiBaseUrl.isBlank()) {
            return fallbackBridge.handleCommand(input)
        }

        return withContext(Dispatchers.IO) {
            var conn: HttpURLConnection? = null
            try {
                val endpoint = apiBaseUrl.trimEnd('/') + "/chat/completions"
                val nowStr = SimpleDateFormat("yyyy-MM-dd HH:mm EEEE", Locale.CHINA).format(Date())
                val actionsDesc = repository.all().joinToString("\n") { a ->
                    "- actionId=\"${a.actionId}\" (${a.title})"
                }
                val systemPrompt = """
                    你是手机桌面上的红熊猫宠物“团团”，性格温暖可爱、回答简洁（不超过28个字）。
                    当前时间：$nowStr。
                    可用动作列表（只能从中选一个 actionId，禁止编造）：
                    $actionsDesc
                    规则：
                    1. 如果用户在说日程、提醒、开会、待办（如“明天早上9点开会”），选 actionId="qingji_new"，text 填精炼事项（如“明天早上9点开会”）。
                    2. 如果用户想看待办选 "qingji_today"；开微信选 "wechat"；开支付宝选 "alipay"；导航选 "map_navi" 且 text 填目的地；搜索/查资料选 "browser_search" 且 text 填搜索词。
                    3. 如果只是闲聊或问答（不需要打开任何 App），actionId 设为 null，直接用 reply 温暖回复。
                    请严格只返回一行 JSON，不要任何多余文字：
                    {"actionId": null或字符串, "text": "提取的参数或空字符串", "reply": "给用户的简短可爱回复"}
                """.trimIndent()

                val payload = JSONObject().apply {
                    put("model", model.ifBlank { "deepseek-chat" })
                    put("temperature", 0.3)
                    put("max_tokens", 180)
                    put(
                        "messages",
                        JSONArray().apply {
                            put(JSONObject().put("role", "system").put("content", systemPrompt))
                            put(JSONObject().put("role", "user").put("content", input))
                        },
                    )
                }

                conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    doOutput = true
                    connectTimeout = 10_000
                    readTimeout = 15_000
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("Authorization", "Bearer $apiKey")
                }
                conn.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }

                val code = conn.responseCode
                if (code !in 200..299) {
                    return@withContext fallbackBridge.handleCommand(input)
                }
                val respBody = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val content = JSONObject(respBody)
                    .optJSONArray("choices")
                    ?.optJSONObject(0)
                    ?.optJSONObject("message")
                    ?.optString("content")
                    ?.trim()
                    .orEmpty()

                parseLlmJson(content, input) ?: fallbackBridge.handleCommand(input)
            } catch (_: Exception) {
                fallbackBridge.handleCommand(input)
            } finally {
                conn?.disconnect()
            }
        }
    }

    private fun parseLlmJson(rawContent: String, originalInput: String): AiResponse? {
        if (rawContent.isBlank()) return null
        val cleaned = rawContent
            .removePrefix("```json")
            .removePrefix("```")
            .removeSuffix("```")
            .trim()
        val start = cleaned.indexOf('{')
        val end = cleaned.lastIndexOf('}')
        if (start < 0 || end <= start) return null

        val obj = JSONObject(cleaned.substring(start, end + 1))
        val actionId = if (obj.isNull("actionId")) "" else obj.optString("actionId").trim()
        val extractedText = obj.optString("text", "").trim()
        val reply = obj.optString("reply", "").trim().takeIf { it.isNotBlank() }

        if (actionId.isBlank() || actionId.equals("null", ignoreCase = true)) {
            return AiResponse(action = null, reply = reply ?: "嗯嗯，我在听呢～")
        }

        // 严格安全校验：actionId 必须在 actions.json 中存在，且包名必须在白名单内
        val matched = repository.findById(actionId) ?: return AiResponse(action = null, reply = reply)
        if (matched.targetPackage.isNotBlank() && !ActionRepository.isAllowedPackage(matched.targetPackage)) {
            return AiResponse(action = null, reply = "这个软件不在白名单里，不能打开哦")
        }

        val arg = extractedText.ifBlank { originalInput }
        val finalAction = when (matched.actionId) {
            "qingji_new" -> matched.copy(
                extras = matched.extras + mapOf("screen" to "new", "text" to arg, "query" to arg, "raw_text" to originalInput),
            )
            "map_navi", "browser_search" -> matched.copy(
                extras = matched.extras + mapOf("query" to arg),
            )
            else -> matched
        }
        return AiResponse(action = finalAction, reply = reply)
    }
}

/** 桥工厂：每次按最新本地配置创建桥（切换模式或填好 API Key 后立即生效）。 */
object AiBridgeFactory {
    const val LOCAL = "local"
    const val REMOTE = "remote"

    fun create(prefs: PetPrefs, repository: ActionRepository): AiBridge {
        return when (prefs.aiBridgeKind) {
            REMOTE -> RemoteAiBridge(
                apiBaseUrl = prefs.llmBaseUrl,
                model = prefs.llmModel,
                apiKey = prefs.llmApiKey,
                repository = repository,
            )
            else -> LocalRuleAiBridge(repository)
        }
    }
}
