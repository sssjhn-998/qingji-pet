package com.qingji.pet

/** 宠物心情 / 状态。绘制层只认这个枚举，换动物时保持枚举不变即可。 */
enum class PetMood { IDLE, HAPPY, SLEEPING }

/** 生动自主动作姿态（类似 Muse 桌宠：敲键盘、左右巡逻张望、思考、自然待机）。 */
enum class PetActionPose { NORMAL, TYPING, PATROL, THINKING }

/** 悬浮窗宠物的运行时状态（由 PetFloatingService 维护）。 */
data class PetUiState(
    val mood: PetMood = PetMood.IDLE,
    /** 当前自主小动作（仅在待机/清醒时生效） */
    val actionPose: PetActionPose = PetActionPose.NORMAL,
    /** 巡逻/张望方向：-1f 向左，0f 居中，+1f 向右 */
    val patrolDir: Float = 0f,
    /** 0f=睁眼，1f=闭眼（眨眼动画用） */
    val blink: Float = 0f,
    /** 耳朵/手臂摆动相位 0..1 */
    val wiggle: Float = 0f,
    /** 原地小碎步偏移（-1..1），待机时偶尔走两步用 */
    val stepOffset: Float = 0f,
    /** 开心跳跃高度 0..1 */
    val jump: Float = 0f,
    /** 拖动时的水平倾斜方向（-1..1），用于 3D 弹性微倾 */
    val dragTilt: Float = 0f,
    val bubbleText: String? = null,
    val showCommandPanel: Boolean = false,
    val showMenu: Boolean = false,
)
