package com.qingji.pet

/**
 * 红熊猫三态底图分类（形象、围兜、笔记本、手机道具均保持不变）：
 * - IDLE：坐在笔记本后
 * - HAPPY：双爪捧手机
 * - SLEEPING：团身盖尾睡觉（笔记本合上）
 */
enum class PetMood { IDLE, HAPPY, SLEEPING }

/**
 * 14 套 Muse（Jolly）风格真实小动作，每个动作独立无缝循环，并匹配具体使用场景。
 */
enum class PetActionType(
    val label: String,
    val scene: String,
    val baseMood: PetMood,
    val cycleDurationMs: Int,
) {
    IDLE_BREATHE(
        label = "待机呼吸",
        scene = "日常安静陪伴",
        baseMood = PetMood.IDLE,
        cycleDurationMs = 8000,
    ),
    GREETING(
        label = "打招呼",
        scene = "启动唤醒 / 问好",
        baseMood = PetMood.IDLE,
        cycleDurationMs = 8000,
    ),
    HAPPY(
        label = "开心",
        scene = "夸奖反馈 / 愉快聊天",
        baseMood = PetMood.HAPPY,
        cycleDurationMs = 8000,
    ),
    TYPING(
        label = "工作打字",
        scene = "工作专注 / 处理事项",
        baseMood = PetMood.IDLE,
        cycleDurationMs = 8000,
    ),
    PHONE_PLAY(
        label = "玩手机",
        scene = "休闲放松 / 刷消息",
        baseMood = PetMood.HAPPY,
        cycleDurationMs = 3800,
    ),
    THINKING(
        label = "思考",
        scene = "AI 思考 / 解析指令",
        baseMood = PetMood.IDLE,
        cycleDurationMs = 4200,
    ),
    REMIND_TODO(
        label = "提醒待办",
        scene = "轻记待办 / 日程提醒",
        baseMood = PetMood.IDLE,
        cycleDurationMs = 3400,
    ),
    CELEBRATE(
        label = "庆祝完成",
        scene = "任务完成 / 执行成功",
        baseMood = PetMood.IDLE,
        cycleDurationMs = 3200,
    ),
    SLEEPING(
        label = "睡觉打盹",
        scene = "久未互动 / 午休夜间",
        baseMood = PetMood.SLEEPING,
        cycleDurationMs = 8000,
    ),
    STRETCH(
        label = "伸懒腰",
        scene = "睡醒唤醒 / 舒展身体",
        baseMood = PetMood.IDLE,
        cycleDurationMs = 3800,
    ),
    DRINK_WATER(
        label = "喝水",
        scene = "久坐关怀 / 喝水提醒",
        baseMood = PetMood.IDLE,
        cycleDurationMs = 4200,
    ),
    SHY_COVER(
        label = "害羞捂脸",
        scene = "被夸可爱 / 亲密互动",
        baseMood = PetMood.IDLE,
        cycleDurationMs = 3800,
    ),
    WALKING(
        label = "走路",
        scene = "原地散步 / 活动筋骨",
        baseMood = PetMood.IDLE,
        cycleDurationMs = 3200,
    ),
    TIRED(
        label = "疲惫",
        scene = "深夜陪伴 / 久坐提醒",
        baseMood = PetMood.IDLE,
        cycleDurationMs = 4600,
    ),
}

/** 悬浮窗与预览室共用的宠物运行时状态。 */
data class PetUiState(
    /** 当前激活的 14 选 1 场景动作（切换时由 PetDrawing 做 0.75s 平滑渐变） */
    val action: PetActionType = PetActionType.IDLE_BREATHE,
    /** 拖动时的水平倾斜方向（-1..1），用于 3D 弹性微倾 */
    val dragTilt: Float = 0f,
    val bubbleText: String? = null,
    val showCommandPanel: Boolean = false,
    val showMenu: Boolean = false,
) {
    val mood: PetMood get() = action.baseMood
}
