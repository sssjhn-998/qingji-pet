# 轻记宠物 — vivo X300 悬浮窗桌面宠物

独立 App，不改轻记待办源码。包名 `com.qingji.pet`，应用名“轻记宠物”，
目标手机 vivo X300 标准版（OriginOS 6 / Android 16，1216×2640，6.31 英寸）。
宠物形象：红熊猫“小红”（小熊猫，2026-12-06 由黑白大熊猫改成），**以用户参考图为准的写实红熊猫幼崽**
（v6，2026-12-06）：参考图 `panda-v5-ref/reference.png`（用户发来的办公桌前写本子的红熊猫幼崽）。
**淡黄色小围兜、上面一颗栗子图案，是这只熊猫的标志，三种状态都要戴着。**
新增道具：一台银色轻薄笔记本 + 一部黑色全面屏手机，熊猫仍是主角、最大最清楚，
电脑和手机是配角、不遮脸和围兜；半身也可以，以构图完整为准。
待机：熊猫坐在笔记本后面、手机放爪边；开心：举起手机展示、笔记本在身后；
睡觉：趴在合着的笔记本旁边、手机放脸边。
（v7，2026-12-06：只改开心态——取消电脑，只展示小熊猫双爪捧着黑色手机、低头看屏幕笑；
待机和睡觉仍带电脑+手机不变。v6 开心图备份在 `panda-source-v6/`，v7 原图在 `panda-v7-raw/`。）
（v8，2026-12-06：只改开心态尺寸——没有重生成，只用 PIL 等比缩小+居中，和左右对齐；量到的主体高度待机/睡觉均为 890px、开心原为 947px，缩放系数 0.94，改后开心高 888px、中心 (513.5, 509.5)、底部 953，和左右基本一致。v7 开心图备份在 `panda-source-v7/`。）
真实细腻的红棕色毛发纹理（看得见一根根毛、毛尖深浅变化）、自然光、真实鼻子和小爪子，
同时保留可爱点——头更大脸更圆、眼睛更大更圆更亮有神、身体圆胖。
红棕色蓬松毛、白脸、白色眉毛、尖耳朵带白毛簇、黑亮带高光的大圆眼睛、
一条蓬松大尾巴带奶油色/红棕色环纹，没有硬描边。
v5 参考图版的三张图备份在 `panda-source-v5/`，v4 写实版的三张图备份在 `panda-source-v4/`，v3 卡通毛绒版备份在 `panda-source-v3/`，
黑白大熊猫 v2 版备份在 `panda-source-v2/`。
三张 1024×1024 透明底 PNG 在 `app/src/main/res/drawable-nodpi/`，
`PetDrawing.kt` 按状态贴图 + Compose 动画（待机浮动呼吸、开心跳起拉伸、
睡觉缓慢呼吸 + 头顶飘 zZ、拖动轻微倾斜）。

- compileSdk 35 / targetSdk 35 / minSdk 29 / Java 17 / AGP 8.7.3 / Kotlin 2.0.21
- 与轻记待办 v1.5.10 同一套工具链参数

## 安装步骤（X300）

1. 把 `app/build/outputs/apk/debug/app-debug.apk` 传到手机（微信文件传输 / 数据线 / 网盘均可）。
2. 在手机上点开 APK 安装；提示“允许安装未知应用”时，允许本次安装（或去设置里给浏览器/文件管理开“安装未知应用”）。
3. 打开“轻记宠物”，按引导一步步开权限：
   - 悬浮窗权限：设置 → 应用 → 轻记宠物 → 悬浮窗 → 允许
   - 通知权限：点“去开启”允许（前台服务常驻通知用）
   - 忽略电池优化：点“去开启”选允许
4. **vivo 特别步骤（最重要）**：打开 **i管家 → 应用管理 → 轻记宠物**，
   允许后台运行和自启动。否则 OriginOS 会在锁屏 / 清后台时杀掉宠物。
5. 点“开始宠物”，小熊猫就飘在桌面上了。

## 功能说明

- **悬浮窗**：ForegroundService + `TYPE_APPLICATION_OVERLAY`，带常驻通知，
  通知栏点“停止宠物”可随时关闭。
- **拖动**：任意位置拖动，松手后自动贴近左右边缘（留 8dp 边距，不挡挖孔/状态栏）。
- **单击**：弹出指令输入框（文字入口 + 快捷动作 chips），输入后走 AI 桥 → 路由 → 跳转。
- **双击**：打开轻记待办（`com.qingji.todo`），未安装则 Toast 提示并引导去应用商店。
- **长按**：小菜单——换表情 / 变大变小 / 隐藏 1 小时 / 指令设置 / 退出。
- **待机动画**：眨眼、耳朵轻摆、偶尔原地走两步；超过 30 秒不动就打盹（闭眼 + 头顶飘 zZ）。
- **宠物状态**：待机 / 开心（张嘴笑、举起双臂、跳一下）/ 睡觉，三种。
- **大小调节**：主界面滑块 70–160dp，默认 110dp；长按菜单也可快速切换。
- **换宠物形象**：只换三张图——`app/src/main/res/drawable-nodpi/` 里的
  `panda_idle.png` / `panda_happy.png` / `panda_sleeping.png`
  （1024×1024 透明底 PNG，同名替换即可，动画和状态逻辑不用动）。
  生成图原图在 `panda-v7-raw/`（v7 只改开心态为玩手机无电脑；v8 只改开心态尺寸，缩放系数 0.94，v7 开心图备份在 `panda-source-v7/`；v6 带电脑+手机版原图在 `panda-v6-raw/`，v6 开心图备份在 `panda-source-v6/`；参考图在 `panda-v5-ref/reference.png`；
  v5 参考图版原图在 `panda-v5-raw/`、透明底图备份在 `panda-source-v5/`；v4 写实版原图在 `panda-v4-raw/`、透明底图备份在 `panda-source-v4/`；v3 卡通毛绒版原图在 `panda-v3-raw/`、
  透明底图备份在 `panda-source-v3/`；黑白大熊猫 v2 原图在 `panda-v2-cut/`、
  透明底图备份在 `panda-source-v2/`）；原生成图是白底，是用 rembg（u2net 模型，
  抠图脚本 `panda-v2-cut/rembg_one.py`，先缩到 1024 再推理、单线程、每张单独跑进程）
  抠成透明的。v6 的浅色笔记本会被 u2net 当背景吃掉，另用 `panda-v2-cut/recover_props.py`
  （亮度遮罩 + 连通域：恢复与主体相连的明显非白色区域）找回电脑/手机轮廓，
  再用原图 RGB 重新合成、缩到 960 居中留 3% 边。换动物时再改 `PetDrawing.kt` 里的图名和装饰（如睡觉的 zZ）。

## 如何接 AI / 如何接新软件

这是本 App 的重点架构：悬浮窗、AI 理解、跳转执行三层分离。

```
用户输入一句话
  → AiBridge.handleCommand(text)          # 理解：返回 PetAction
  → ActionRouter.route(context, action)   # 执行：deepLink → 包名启动 → fallback
  → 打开对应软件
```

三者分工：

| 文件 | 作用 | 改它什么时候 |
|---|---|---|
| `app/src/main/java/com/qingji/pet/AiBridge.kt` | `AiBridge` 接口 + `LocalRuleAiBridge`（本地关键词匹配，当前默认）+ `RemoteAiBridge`（预留空实现） | 接真正的 LLM 时，只实现 `RemoteAiBridge` |
| `app/src/main/java/com/qingji/pet/ActionRouter.kt` | 统一路由：优先 deepLink，其次 `getLaunchIntentForPackage`，找不到则按 fallback 处理（Toast / 应用商店 / 浏览器搜索） | 几乎不用改 |
| `app/src/main/assets/actions.json` | 可配置动作表：每个动作的 actionId、标题、目标包名、deepLink、extras、fallback、keywords | 加新软件时改这里 |
| `app/src/main/java/com/qingji/pet/ActionRepository.kt` | 读 actions.json + 维护白名单 `ALLOWED_PACKAGES` | 加新包名时同步加白名单 |
| `app/src/main/java/com/qingji/pet/PetAction.kt` | `PetAction` 数据类（actionId / title / targetPackage / deepLink / extras / fallback） | 加字段时改这里 |

### 接新软件（不用改核心代码，4 步）

1. 在 `assets/actions.json` 里加一行，例如：
   ```json
   {
     "actionId": "qq_music",
     "title": "打开QQ音乐",
     "targetPackage": "com.tencent.qqmusic",
     "deepLink": null,
     "extras": {},
     "fallback": "TOAST_AND_STORE",
     "keywords": ["打开QQ音乐", "听歌", "放音乐"]
   }
   ```
2. 把包名加到 `ActionRepository.ALLOWED_PACKAGES`。
3. 在 `AndroidManifest.xml` 的 `<queries>` 里加一行
   `<package android:name="com.tencent.qqmusic" />`（Android 11+ 否则查不到是否安装）。
4. 重新编译安装。本地规则桥会自动按 keywords 匹配到它。

### 接 AI（LLM）

1. 在 `AiBridge.kt` 里实现 `RemoteAiBridge.handleCommand(text)`：
   调你的 LLM API，prompt 里把 actions.json 的动作表（actionId、标题、keywords）
   一起发给模型，让模型**只返回其中某一个 actionId + 参数**。
2. 返回前必须校验：actionId 必须在 actions.json 里存在，
   targetPackage 必须在白名单里，否则返回 `null`。
3. 在主界面“AI 指令桥”里切换到“远程 AI（预留）”，或在代码里改默认桥。
   悬浮窗和路由代码不用改；网络失败/超时/模型返回非法时返回 `null`，
   宠物会提示“没听懂”，并可降级到本地规则桥。
4. API Key 不要写进代码、不要提交到 Git，放后端或加密存储。

### 安全原则

- 只启动用户配置白名单里的包名（`ActionRepository.ALLOWED_PACKAGES` + actions.json），
  不在白名单里的包一律拒绝启动，只 Toast 提示。
- 不执行任意代码、不反射调 Activity、不拼装用户输入当代码执行；
  用户输入只作为关键词匹配和 `{query}` 占位符的搜索词（会做 URL 编码）。

## 已知限制

- OriginOS 杀后台：锁屏 / 清后台 / 省电模式可能杀掉宠物，被杀后重新打开本 App 点“开始宠物”即可。
  已在 i管家允许后台 + 忽略电池优化的前提下，存活率会高很多，但 vivo 仍可能在极端省电时清理。
- 轻记待办目前没有对外 deepLink，所以“新建提醒 / 今日清单”目前是打开 App 主界面，
  附加参数 `extras.screen=new/today` 已随 Intent 发出，待办 App 支持后可直接跳到对应页。
- 高德地图 deepLink（`amapuri://`）只在已安装高德时生效，否则按 fallback 走应用商店。
- 悬浮窗输入框打开时需要获得焦点（弹键盘），关闭后恢复不抢焦点；个别全屏游戏/视频 App 上
  键盘与悬浮窗可能互相遮挡，先收起输入框再操作。
- 本机未跑模拟器、未在真机实测手势：拖动/单击/双击/长按的判定在代码里是标准手势，
  首次使用如觉得双击太灵敏，可在 `PetFloatingService` 里调手势阈值。
- 仅提供 debug APK，未签名发布包；如需上架/长期使用，请另做 release 签名。

## 本地编译（云电脑已验证的流程）

工具都在项目内，不装系统目录：

```
export JAVA_HOME=$HOME/workspace/desktop-pet/tools/jdk17
export ANDROID_HOME=$HOME/workspace/desktop-pet/tools/android-sdk
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/cmdline-tools/latest/bin:$PATH"
cd ~/workspace/desktop-pet
./gradlew assembleDebug --no-daemon
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

> 注意：本机 sdkmanager 因 egress 代理隧道问题无法联网取包列表，
> SDK 组件（platforms;android-35、build-tools;35.0.0、platform-tools）
> 是用 curl 直接从 dl.google.com 下载 zip 解压安装的，licenses 已手动写入。
> Gradle 依赖下载同样走代理配置（见编译命令的代理参数，不写入项目文件）。

## Զ��������GitHub Releases��

- �ֿ⣺https://github.com/sssjhn-998/qingji-pet
- �ӿڣ�pp/src/main/java/com/qingji/pet/AppUpdater.kt����Ԥ�� sssjhn-998/qingji-pet �� Releases API���������κ���Կ/Token����
- �������̣��� GitHub �ֿⴴ�� Release������ tag 1.0.1�����ϴ��� APK ������App ���������������¡������Զ��ȶ԰汾���������ء�
