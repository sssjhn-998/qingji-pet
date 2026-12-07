package com.qingji.pet

/**
 * 红熊猫三态底图分类（形象、围兜、笔记本、手机道具均保持不变）：
 * - IDLE：坐在笔记本后
 * - HAPPY：双爪捧手机
 * - SLEEPING：团身盖尾睡觉（笔记本合上）
 */
enum class PetMood { IDLE, HAPPY, SLEEPING }

/**
 * 14 套 Veo 3.1 原生 16fps 电影级无缝循环动作（每套 127 帧 / 8.0s），匹配具体使用场景。
 */
enum class PetActionType(
    val label: String,
    val scene: String,
    val baseMood: PetMood,
    val cycleDurationMs: Int = 8000,
) {
    IDLE_BREATHE("待机呼吸", "日常安静陪伴", PetMood.IDLE),
    GREETING("打招呼", "启动唤醒 / 问好", PetMood.IDLE),
    HAPPY("开心", "夸奖反馈 / 愉快聊天", PetMood.HAPPY),
    TYPING("工作打字", "工作专注 / 处理事项", PetMood.IDLE),
    PHONE_PLAY("玩手机", "休闲放松 / 刷消息", PetMood.HAPPY),
    THINKING("思考", "AI 思考 / 解析指令", PetMood.IDLE),
    REMIND_TODO("提醒待办", "轻记待办 / 日程提醒", PetMood.IDLE),
    CELEBRATE("庆祝完成", "任务完成 / 执行成功", PetMood.IDLE),
    SLEEPING("睡觉打盹", "久未互动 / 午休夜间", PetMood.SLEEPING),
    STRETCH("伸懒腰", "睡醒唤醒 / 舒展身体", PetMood.IDLE),
    DRINK_WATER("喝水", "久坐关怀 / 喝水提醒", PetMood.IDLE),
    SHY_COVER("害羞捂脸", "被夸可爱 / 亲密互动", PetMood.IDLE),
    WALKING("走路", "原地散步 / 活动筋骨", PetMood.IDLE),
    TIRED("疲惫", "深夜陪伴 / 久坐提醒", PetMood.IDLE),
}

/** 小熊猫头顶常驻对话框轮播的 5 类信息（天气 / 待办条数 / 最近待办 / 休息提醒 / 喝水提醒）。 */
enum class OverheadDialogKind { WEATHER, TODO_COUNT, TODO_NEXT, REST, WATER }

/** 小熊猫悬浮消息框类别（待办提醒 / 休息提醒 / 贴心提示）。 */
enum class MessageCategory { TODO_REMINDER, REST_REMINDER, TIP }

/** 悬浮消息框数据模型。 */
data class PetMessageCard(
    val category: MessageCategory,
    val badge: String,
    val title: String,
    val body: String,
    val primaryLabel: String = "知道了",
    val secondaryLabel: String? = null,
)

/** 悬浮窗与预览室共用的宠物运行时状态。 */
data class PetUiState(
    /** 当前激活的 14 选 1 场景动作（后台异步解码，切换时 0.65~0.80s 平滑过渡） */
    val action: PetActionType = PetActionType.IDLE_BREATHE,
    /** 拖动时的水平倾斜方向（-1..1），用于极克制的倾斜反馈 */
    val dragTilt: Float = 0f,
    /** 是否正躲在屏幕左右边栏里（显示独立探头建模，不挡屏幕空间） */
    val isDockedToEdge: Boolean = false,
    /** 停靠边栏方向：-1 左边栏，+1 右边栏 */
    val dockSide: Int = 1,
    /** 在外面时头顶常驻对话框当前轮播类别 */
    val overheadKind: OverheadDialogKind = OverheadDialogKind.WEATHER,
    /** 在外面时头顶常驻对话框文本（天气温度 / 待办提醒 / 休息提醒） */
    val overheadText: String = "🌤️ 正在获取实时天气...",
    val bubbleText: String? = null,
    val messageCard: PetMessageCard? = null,
    val showCommandPanel: Boolean = false,
    val showMenu: Boolean = false,
) {
    val mood: PetMood get() = action.baseMood
}
