package com.qingji.pet

/** 宠物心情 / 状态。绘制层只认这个枚举，换动物时保持枚举不变即可。 */
enum class PetMood { IDLE, HAPPY, SLEEPING }

/** 悬浮窗宠物的运行时状态（由 PetFloatingService 维护）。 */
data class PetUiState(
    val mood: PetMood = PetMood.IDLE,
    /** 0f=睁眼，1f=闭眼（眨眼动画用） */
    val blink: Float = 0f,
    /** 耳朵/手臂摆动相位 0..1 */
    val wiggle: Float = 0f,
    /** 原地小碎步偏移（-1..1），待机时偶尔走两步用，不移动窗口本身 */
    val stepOffset: Float = 0f,
    /** 开心跳跃高度 0..1 */
    val jump: Float = 0f,
    /** 拖动时的水平倾斜方向（-1..1），用于 3D 弹性微倾 */
    val dragTilt: Float = 0f,
    val bubbleText: String? = null,
    val showCommandPanel: Boolean = false,
    val showMenu: Boolean = false,
)
