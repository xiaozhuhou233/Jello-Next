# Jello for Sigma · Fabric 1.21.11

此工程由 1.16.5 Fabric 版移植而来，供个人非商业使用。原项目及其使用限制见 [LICENSE](LICENSE)。

## Windows 一键启动

双击 [Start-Jello.bat](Start-Jello.bat) 即可检查 JDK、增量构建发布包并启动 Minecraft 1.21.11 Fabric。游戏打开后保留命令窗口，退出时请从游戏菜单正常退出。只想生成 JAR 时，双击 [Build-Jello.bat](Build-Jello.bat)，结果在 [build/libs](build/libs/)。

- 脚本使用 `JAVA_HOME` 或 PATH 中的 JDK 21+。首次运行需要联网下载 Gradle 和游戏资源。失败时命令窗口保留错误信息，游戏日志在 `run/logs/latest.log`。
- 启动任务使用 Fabric Loom 的本地离线身份，加载正式 JAR，不加载自动测试 Mod。世界存放在 `run/saves/`，设置存放在 `run/jello-remake/`，与启动器实例分开。Realms 和用户资料可能显示 401。需要正版联机时使用下方启动器安装方式。
- 脚本默认关闭 Discord 状态和 YouTube 工具自动下载，Spotify 桌面控制可直接使用。若需两项可选功能，可在工程目录运行 `.\gradlew.bat launchJello -PwithMusicTools -PwithDiscord`，两个参数可分别使用。

## 安装与操作

1. 在启动器中建立 **Minecraft Java 版 1.21.11** 实例，安装 Fabric Loader **0.20.1 或更高版本**。使用 Java 21 或更高版本，显卡驱动须支持 OpenGL 3.3。建议先用干净的独立实例验证。
2. 将 [Jello-1.1.1+mc1.21.11.jar](build/libs/Jello-1.1.1+mc1.21.11.jar) 放进此实例的 `mods` 文件夹。只需这一个 JAR，已内嵌 7 个依赖，无需单独安装 Fabric API。不要同时加载旧版 Sigma、Jello 或测试包。
3. 进入世界后按 **右 Shift** 打开 Click GUI，按 **右 Ctrl** 打开 Spotlight。暂停菜单底部有 Jello for Fabric Options。聊天栏输入 `.help` 可查看客户端命令。

设置、档案、音乐工具和地图数据位于实例工作目录的 `jello-remake/`。建议保留旧版备份，首次运行使用新配置。请勿复制或分享账号文件。微软登录走系统浏览器授权，已移除 Cookie、Token 导入及旧 ViaFabric 流程。

## Spotify

[Spotify 面板（模拟曲目）](docs/screenshots/spotify-spectrum.png) · [频谱、粒子及方块数（测试音源）](docs/screenshots/spotify-hud.png) · [TargetESP 圆环](docs/screenshots/targetesp.png) · [未连接状态](docs/screenshots/spotify-idle.png) · [主菜单](docs/screenshots/menu.png) · [单人世界](docs/screenshots/hud.png)

1. 在 Windows 10 1809 或更高版本的 Spotify 桌面应用中登录并播放一首歌。桌面应用需要向 Windows 提供媒体控制。浏览器中的 Spotify 页面不提供此处使用的桌面会话。
2. 在游戏中按右 Shift。若播放器收在右边缘，点击 **Music**，再选左侧 **Spotify**。窗口需要大于 800 × 600，建议至少 1280 × 720。
3. 面板显示封面、曲名、艺人、专辑和播放进度。可暂停、继续、切换上下曲，并在 Spotify 允许时点击进度条跳转。媒体信息和可用操作由桌面应用提供。切换标签或关闭界面后，Spotify 可继续播放。
4. 输入关键词或粘贴完整的 `https://open.spotify.com/…` 分享链接、`spotify:…` URI，按 Enter 或点击 **Open**。支持单曲、专辑、歌单、艺人、节目和单集。搜索结果与歌单在 Spotify 中打开，按需在应用里选择播放。其他操作系统仅提供网页版跳转。

**音频由 Spotify 播放。** 本功能不下载 Spotify 音频、不需要开发者密钥，也不读取 Spotify 登录凭据。桌面控制独立于 Python、FFmpeg 和 yt-dlp。打开面板时，Mod 通过系统自带 Windows PowerShell 运行包内的 [只针对 Spotify 的本机媒体控制脚本](src/main/resources/jello/spotify.ps1)。如果桌面控制无法连接，请确认 Spotify 响应系统媒体键，并检查系统是否允许运行 Windows PowerShell。

### 让 Spotify 跟着音乐显示 HUD

在 Spotify 标签页点左侧的柱状图图标，确认显示 **HUD spectrum on**。换曲时会弹出 Now Playing 通知。关闭 Click GUI 后仍然显示歌曲、艺人、封面和 114 段频谱。低频带控制封面缩放，粒子效果通过 **Gui → MusicParticles** 单独开启。回到 **Search YouTube** 或选择 YouTube 歌单可切换音源。切换到 Spotify 会暂停 Jello 正在播放的 YouTube 音乐，切回时需手动继续播放。

频谱使用 Windows 的 [进程回环采集](src/main/resources/jello/SpotifyLoopback.cs)，要求系统内部版本至少 20348，推荐 Windows 11。仅处理当前用户会话的 Spotify 桌面进程树，不采集麦克风或整个系统混音，不写入音频文件。Spotify 在其他设备上播放、音频受保护、系统不支持或无音频输出时，可能只有封面和文字。暂停、切换音源、隐藏 HUD、退出世界或关闭游戏时停止频谱采集。

## Monet 封面配色

双击 [Start-Monet.bat](Start-Monet.bat) 直接进入独立创意存档 **Monet Garden**，加载同名配置并选择 Spotify。存档在 `run/saves/Monet Garden`，可在普通单人游戏列表打开。普通启动仍使用 Default 配置。场景固定在傍晚雨天，石路机位在 X 3.5、Y -56、Z 7.5，朝南，俯仰角 -3°。

**Color Boost** 单独调节各层 HCT 彩度和雨丝、反射、薄霭的显色强度。0 对应原版配色，50 为默认值，100 为上限。可对照[同机位截图](docs/screenshots/monet-boost.png)。关闭封面混色可将 **Strength** 设为 0。

按右 Shift，打开 **Music → Spotify**，或在 Jello 中选择有缩略图的 YouTube 歌曲。**Render → Monet** 默认开启。Spotify 面板左下显示七个代表色，暂停播放、关闭频谱或按 F1 隐藏 HUD 时仍可使用当前封面。

- **Strength** 控制封面配色的混合比例。**Transition** 控制渐变时长，默认 2.4 秒，可设为 0.4 至 6 秒。快速换歌时从屏幕上当前的颜色接着过渡。封面缺失超过 1.2 秒或关闭 Monet 后，逐渐恢复原有手动颜色。
- 雨雪、WhiteDrizzle 雨丝、RainReflections 湿地反射、FloatingFog 雾体与光尘、FogBlur 远近雾和 HazeFilter 薄霭分别取色。按需打开这些效果。晴天可用 **World → Rain** 在本机显示降雨。Monet 不会开启其他模块或改写手动颜色。
- 通过 Google [Material Color Utilities](https://github.com/material-foundation/material-color-utilities/tree/e7dd2e6b54aa20d9a820aa11598a020e04ff9aa1/java) 的 Celebi 和 Score 从封面选色，参考 Tonal Spot，在 HCT 空间生成 12 个低彩度色，按效果分配色相与明度。换色在 CIELAB 空间平滑插值。
- [封面色板](docs/screenshots/monet-palette.png) · [雨景实拍](docs/screenshots/monet-album.png) · [切换到暖色测试图](docs/screenshots/monet-transition.png)。演示在独立单人世界内拍摄，调整了雾距、雨丝密度和薄霭参数。
- 运行 `gradlew.bat runMonetTest` 检查取色与过渡。若要重拍，可把本地不透明 PNG 或 JPEG 封面放到 `build/monet-preview/cover.img`，执行 `gradlew.bat productionSmoke -PmonetSmoke runMonetProof`。测试使用模拟的 Spotify 会话，在 `build/monet-smoke/screenshots/` 生成原图，并更新文档中的色板与过渡图。

## 疾跑、转头和挥剑

- **Movement → Sprint** 在前进时自动请求疾跑，仍由游戏判断体力和状态。**KeepSprint** 另行控制击退目标后保留的速度。BlockFly 的 Keep Sprint 控制搭路时是否保持疾跑。
- 按 **F5** 可看到角色随 BlockFly、KillAura 等模块转头，头部和躯干按帧插值。它只影响本地角色模型，无需额外打开渲染模块。KillAura 选择 LockView 仍会主动移动镜头。
- **Render → Animation** 默认关闭。打开后，主手持剑、副手留空，按住使用键可预览格挡。也支持持盾时的剑动作。该动画不赋予剑新的防御能力。**Block Mode** 可选 Flux、1.7、Stella、SideDown、Leaked、Styles、Spin、Screw 和 Swang。**Swing Mode** 可选 Vanilla 和 Smooth。**Swing Speed** 是在 6 个游戏刻的基础上增减时长，负数更快。关闭 **Equip Progress** 可隐藏换手动画。
- **Movement → Fly** 支持 Vanilla、Hypixel、BlocksMC、Float、OldNCP、Motion、Boat、Old Watchdog 与 **LongJump Bow** 等模式。Vanilla 提供 Speed (Vanilla)，Motion 提供 Motion Speed，Old Watchdog 提供 Watchdog Boost 伤害包、Watchdog Speed、Watchdog Drop Fly / Drop Speed、Watchdog Timer Boost / Amount / Duration，所有模式共用 Lagback Check 与 Speed Display。**LongJump Bow** 会自动把快捷栏外的弓换入空格、切换并向上射箭，受伤后接跳与滑行加速，缺少弓或箭时会提示并关闭；关闭时恢复原快捷栏槽位。垂直方向用跳跃和潜行控制。Fly 与 Speed 互斥：开启其中一个会关闭另一个。
- **Movement → Speed → Mode → Rewound** 新增 **Rewound Speed** 滑块（0.1–5.0，默认 1.0），按倍率缩放 Rewound 模式的起跳、低跳、空中与基础速度。
- **KillAura AutoBlock** AB 激活状态（有盾时举盾，无盾时也保持 AB 状态）会同步给 Animation 模块：开启 Animation 并选择 Block Mode 时，KillAura 自动格挡期间主手剑会播放对应的格挡动画，可用来确认 AB 是否生效；持盾时还会通过 `Vanilla` / `Use Item` 模式保持真实的盾牌格挡状态。
- **Click GUI 右下角三个点** 打开的面板底部新增 **JelloMap / Spotlight / Snake / Flappy** 快捷入口，点击直接切换到对应界面。

[Flux 格挡](docs/screenshots/sword-flux.png) · [手动跳跃斜桥](docs/screenshots/bridge-held.png) · [Auto Jump 斜桥](docs/screenshots/bridge-auto.png) · [Telly Bridge](docs/screenshots/bridge-telly.png)

## PlayerMotion 动作加载器

**Render → PlayerMotion** 在客户端内加载了 Lunar Client 商店的 169 个 emote（动作），直接用原始 BOBJ 模型/动作文件在本地玩家身上播放，不转格式、不烘焙。

- **圆盘选择**：在键位界面或 `.bind PlayerMotion <键>` 给模块设置快捷键后，游戏中**按住**快捷键会打开屏幕中央的方向圆盘（HUD 悬浮层，不打开界面、不捕获鼠标，镜头照常转动）；朝哪个方向转视角就高亮哪个扇区，**松开**快捷键立即播放该扇区的动作。视角未偏离起始方向（约 14° 死区）时松开不选择。模块启用期间该快捷键作为圆盘按住键，不再切换模块开关；禁用模块后按键仍用于开关模块。
- **盘位编辑**：启用 PlayerMotion（点击 ClickGUI 模块或按快捷键）会跳转到圆盘编辑界面；也可以在模块设置点 **Edit Wheel...** 打开同一界面。点圆盘扇区（或右上角轮盘位置）选中槽位，再点左侧列表里的动作即可分配；支持按名称/作者搜索、Clear Slot 清空、Esc 完成。修改即时保存到 `jello-remake/playermotion.json`。
- **设置**：**Slots**（4–8，默认 8）控制圆盘启用的扇区数；编辑界面始终显示 8 个槽位，超出 Slots 的槽位不会出现在圆盘上。**Auto Third Person**（默认开）让动作开始时自动切到第三人称（背后视角），动作结束/停止/关闭模块后切回第一人称（仅当原本是第一人称时自动切换，手动已在第三人称则保持不变）。**Random**（默认关）开启后按 **Random Delay**（3–120 秒，默认 10）持续从圆盘槽位里随机挑一个非空动作播放，避免连续重复同一个，同样受自动第三人称控制。
- **播放**：循环动作按关键帧片段循环；非循环动作播完后恢复原版模型；`stopOnMove` 动作在移动时停止。动作播放期间隐藏原版玩家模型与护甲/披风/手持物，用 `submitCustom` 在实体渲染管线中绘制原始 BOBJ 蒙皮网格（宽/细手臂分别使用 default/slim 模型与玩家自己的皮肤）。32 个动作带道具（38 个 prop BOBJ + 29 张贴图，webp 已转 png），按 `show_at` 时机跟随骨架显示。实体渲染层是 `DrawMode.QUADS`，三角形按 `(a,b,c,c)` 的 quad 发射（第 4 点重复第 3 点形成退化三角形），否则 quad 组装器会把相邻三角形的顶点拼在一起造成撕裂。**Gui → ActiveMods** 新增 **Exclude Render**（默认开）设置，隐藏 Render 分类模块在模块列表中的显示。
- **数据与代码**：资源在 `src/main/resources/assets/sigma/playermotion/`（`manifest.json`、`actions/` 169 个 `.bobj`、`models/wide.obj`/`slim.obj`、`props/`）与 `assets/sigma/textures/playermotion/`；解析器在 `util/playermotion/`（`BobjModel`、`BobjAction`、`PlayerMotionLibrary`、`PlayerMotionRenderer`），模块在 `module/impl/render/PlayerMotionModule.java`，编辑界面在 `gui/screen/playermotion/PlayerMotionScreen.java`。关键帧保留三次贝塞尔控制点按原样求值，旋转/位移单位分别为弧度和方块。
- **限制**：只作用于本地玩家模型（不发送动作数据包）；粒子方案与 molang 脚本暂未播放；播放期间不显示披风/护甲/手持物。模型通过原版实体渲染管线提交，光照、雾和世界深度遮挡与普通实体一致。
- **测试**：`.\gradlew.bat runPlayerMotionTest` 检查 manifest（169 个动作）、模型/动作解析、贝塞尔求值、蒙皮数值（与独立 Python 参考实现一致）及全部动作/道具/贴图资源；`.\gradlew.bat productionSmoke -PplayerMotionSmoke` 在真实客户端中验证启用模块打开编辑界面、按住键打开圆盘、转动视角后松开播放动作，并在 `build/playermotion-smoke/screenshots/pm5.png`（编辑界面）、`pm7.png`（圆盘高亮）、`pm8.png`（第三人称动作）留档。效果：[编辑界面](docs/screenshots/playermotion-editor.png) · [圆盘高亮](docs/screenshots/playermotion-wheel.png) · [播放动作](docs/screenshots/playermotion-emote.png)。

## Lunar 装饰（披风 / 翅膀 / 帽子 / 宠物 / 伙伴）

从 Lunar Client 商店爬取最新 532 件装饰（披风 120、翅膀 116、帽子 119、宠物 120、伙伴 57；同类目重复 slug 的旧条目已去重）并原生装进 Jello。**Click GUI 右下角三个点左侧新增同风格的「动作」「装饰」按钮**：点「动作」直接打开 PlayerMotion 圆盘编辑界面，点「装饰」打开装饰选择界面（Cloaks / Wings / Headwear / Pets / Companions 分类标签、搜索、缩略图列表、右侧大图预览与 Equip / Unequip；点选列表项后再点一次也可穿脱）。每类可装备一件，选择即时写入 `jello-remake/cosmetics.json`；旧的个人配置名会左移避开这两个按钮。

- **披风**：商店 176×136 披风贴图按 meta 的 `animation`（frametime / width / height）切成逐帧序列（120 件里 93 件为动画披风，最高 30 帧），以双面布片挂在玩家背后，随行走、下落和潜行摆动。
- **翅膀 / 帽子 / 宠物**：解析 Bedrock `minecraft:geometry`（骨骼层级、盒型 UV 与逐面 UV、inflate、mirror、uv_rotation）和 `format_version 1.8.0` 动画（关键帧线性插值、pre/post、easing 容错），内置 Molang 解释器（q./query.、c./context.、v./t.、option.、math.*、lunar.sigmoid/interval/movewave、语句/赋值/return/条件语句/三元）。模型自带玩家骨架（bipedHead / bipedBody / armor* 等），自动跟随头部转动；状态机按 `extra.state_machine`（single / molang 控制器）与玩家状态（潜行、游泳、鞘翅、飞行、水中、移动）切换动画；169 件装饰使用序列帧动画贴图（含 93 件披风、30 件翅膀、14 件宠物等），按 tick 与 frametime 播放。
- **默认头饰（OBJ）**：32 件老式头饰（bandanna / 面具 / 眼镜 / 早期帽子）是纯 Wavefront OBJ 网格，直接解析网格与法线并用同一管线渲染，逐帧贴图动画同样支持。
- **伙伴**：57 只地面伙伴站在玩家侧后方（Bedrock 空间固定偏移 +X/+Z），按 `extra.states` 状态机（follow_owner / playful_wander 等，依据 `c.afk_timer` 与 `query.owner_distance`）切换行走 / 待机 / afk 动画。
- **性能**：模型、动画与缩略图按需解析并缓存；每帧只遍历当前装备的装饰骨骼/立方体，CPU 变换后经 `queue.submitCustom` 与玩家模型同一条实体 QUADS 管线提交，不额外创建贴图图集。
- **数据与代码**：爬取与转换脚本在 `D:/skidtime/lc-scrape/scripts/`（`crawl_lunar_cosmetics.py`、`build_cosmetics_assets.py`）；资源在 `src/main/resources/assets/sigma/cosmetics/`（`manifest.json`、`models/` 306 个、`meta/` 230 个）与 `assets/sigma/textures/cosmetics/`（534 张 PNG，webp 按逻辑分辨率缩放转换）；代码在 `util/cosmetics/`（`Molang`、`BedrockModel`、`BedrockAnimation`、`ObjModel`、`CosmeticDefinition`、`CosmeticLibrary`、`CosmeticRenderer`）、`storage/impl/CosmeticStorage.java`、`gui/screen/cosmetics/CosmeticsScreen.java`、`gui/screen/holder/CosmeticsHolder.java`；渲染混入 `MixinLivingEntityRenderer` 在原版玩家模型提交后追加 `CosmeticRenderer.render`。
- **限制**：装饰只作用于本地玩家（不发送数据包，其他玩家看不到）；粒子 morph 与全局 molang 不播放；PlayerMotion / MVP 动作播放期间不渲染装饰；伙伴为固定侧后方站位而非寻路；`option.*` 使用 `extra.cosmetic_options` 的默认值。
- **测试**：`.\gradlew.bat runCosmeticTest` 校验 manifest（532 件）、380 个 Bedrock 模型 + 32 个 OBJ + 120 件披风贴图尺寸、230 个动画文件、Molang 关键表达式与状态机选动画，以及所有动画在多个时间点求值后的姿态范围（最大 72.85 px）；`.\gradlew.bat productionSmoke -PcosmeticSmoke` 在真实客户端中验证 Click GUI 右下角出现「动作」「装饰」按钮、装饰选择界面打开、五类装饰同时装备后的背面/正面渲染、动画随时间推进、切换动画披风 OneBlocky Islands 与动画贴图翅膀 Paw Bat Wings 后重新渲染，以及「动作」打开 PlayerMotion 编辑界面（`build/cosmetic-smoke/screenshots/cs5.png`、`cs7.png`、`cs9.png`、`cs10.png`、`cs11.png`）。效果：[Click GUI 按钮](docs/screenshots/cosmetics-clickgui.png) · [装饰选择](docs/screenshots/cosmetics-picker.png) · [背面（动态披风+冰翼+王冠+冰精灵+圣诞猫）](docs/screenshots/cosmetics-back.png) · [正面](docs/screenshots/cosmetics-front.png) · [动画披风与动画贴图翅膀](docs/screenshots/cosmetics-animated.png)。

## 扩展模块

| Click GUI 分类 | 模块 | 使用说明 |
| --- | --- | --- |
| Combat | KillAura、TargetStrafe | Single / Switch 选择目标，可按距离、血量、角度、护甲和存活时间排序。支持 1.8 CPS 与 1.9+ 冷却、盾牌 AutoBlock（Vanilla / Use Item）和原版 Jello 动态目标圆环。TargetStrafe 使用同一个目标，提供 Adaptive 和 Behind；开启 **Speed Check** 后仅在 Speed 模块启用时环绕。 |
| Combat | Velocity、Criticals | Velocity 提供 Normal、Packet 水平和垂直百分比，以及 Reduce 水平衰减。Criticals 支持 Packet（8 种偏移预设）、AACv4、NoGround 和 Jump 模式，以及 Hurt Time、Delay、Step Timer、Pre-FDistance、Keep Packet 等设置。 |
| Combat | AutoPot | 生命值不高于 Pot Health 且缺少生命恢复效果时，自动切换并投掷最好的喷溅型再生药水；缺少速度效果时投掷喷溅型速度药水；优先选择等级更高、持续时间更长的单效果药水。KillAura 有目标时不使用，受击退包后重新计时。 |
| Movement | Fly、NoSlowDown、KeepSprint | Fly 支持 Vanilla、Hypixel、BlocksMC、Float、OldNCP、Motion、Boat、Old Watchdog 和 LongJump Bow 九种模式，含 Speed (Vanilla)、Motion Speed、Old Watchdog 全套设置与 Lagback Check / Speed Display，与 Speed 互斥。NoSlowDown 控制用物品时的减速。KeepSprint 调整攻击后保留的水平速度。 |
| Movement | BlockFly | 搭路模块，提供 Classic / Advanced 双模式，包含 Swapper、Silent、Tower / Tower Move、KeepY、Safe Walk、Rotation Mode（DEFAULT / SIDE / EYE_ANGLE / BACKWARD）、Place Mode、Spoof、Ray-Cast、Tower、Extend、Stairs、Hotbar Move 等设置。AutoPot、InvManager 和 AutoArmor 在 BlockFly 启用期间会自动暂停，不切换物品也不投掷药水。 |
| Item | InvManager、AutoArmor | 槽位 1–9，设为 0 跳过。只整理玩家背包，换甲保留旧装备。**Cleaner**（默认开启）会丢弃垃圾物品（腐肉、蛛眼、羽毛、种子、伤害性药水、经验瓶、唱片等）、多余箭矢与超量可放置方块（Blocks / Arrows 上限，Keep Projectiles 控制雪球和鸡蛋），**Drop Extra Gear** 会丢弃非最佳的多余武器、工具与护甲（含重复装备）。**Keep Golden Apple**（默认开启）保护金苹果与附魔金苹果并堆叠最多的那一组整理到 **Golden Apple Slot**（默认第 9 格，设为 0 跳过），Cleaner 不会丢弃它们。AutoArmor 在背包满时跳过需要腾位置的换甲。 |
| Player | AntiVoid、NoFall | AntiVoid 在下虚空时暂存移动包，超过 Pull MS 后拉回最后一次可信地面位置；NoFall 在下落时发送 onGround 包并改写位置+视角包，可选用 Void Check 跳过无方块下方的场景。 |
| Render | FogBlur、FloatingFog、HazeFilter | 移植自 NeoRaven。**FogBlur** 以玩家为中心做径向雾化模糊：保存清晰半径内画面，远处叠加以 Distance / Fade 控制的 Kawase 模糊，可开启 Client Color 并用 **Color** 自定义雾色、**Tint** 调整着色强度。**FloatingFog** 是体积漂浮雾，支持 **Color** 自定义颜色、Fog density、Fog range、Drift speed 与 Floating particles（漂浮光尘）。**HazeFilter** 是梦幻朦胧滤镜：色散、柔焦、过曝、随距离加重的薄雾、Terrain adaptive 与 Exit flash。 |
| Render | RainReflections、WhiteDrizzle、WeatherColor | 移植自 NeoRaven。**RainReflections** 用深度重建把屏幕空间反射合成到被雨淋湿的地面，**Quality** 提供 Classic 与 Cinematic SSR（水洼、积水面反射、雨滴与脚步涟漪，随降雨打湿/变干）；**WhiteDrizzle** 用随风摆动的白色细雨替换原版雨丝并保留降雪；**WeatherColor** 分别给雨和雪染色（Rain color / Snow color）。 |
| World | Rain、Weather | **Rain** 仅在客户端强制下雨（不改服务端与存档），关闭后恢复进入该世界时的天气，便于在晴天配合上面的雨雾特效。**Weather** 可在客户端强制 **Clear / Rain / Thunder**，支持 Rain Strength 与 Thunder Strength，**Ignore Server Weather**（默认开启）会拦截服务端天气状态包，关闭后恢复进入该世界时的天气。另带天气调节：**Time**（0 为原版，1–24 为客户端时刻，拦截服务端时间包）与 **Lightning**（Disabled、Vanilla、Uncommon、Common、Frequent、Intense、Chaotic，客户端生成闪电与雷声）。 |

这些模块按 1.21.11 的事件与交互机制适配。未包含特定服务器的反作弊绕过、封包伪造和物品伪装。视觉特效（FogBlur / FloatingFog / HazeFilter / RainReflections / WhiteDrizzle / WeatherColor / Rain）基于 NeoRaven（GPLv3）。仅供本地个人使用。


## YouTube 和 Discord

- 点击 **Search YouTube** 返回原有搜索，左侧保留预设歌单。YouTube 播放需要 Python 3.11+、FFmpeg 和 ffprobe。启动时默认在后台准备 yt-dlp，按需准备 Deno。
- 只使用 Spotify 时，可通过 JVM 参数 `-Djello.disableMusicDownload=true` 关闭音乐工具自动下载。可用 `-Djello.disableRpc=true` 关闭 Discord RPC。

## 构建与复测

在工程根目录打开 PowerShell。使用 JDK 21+，首次构建需要网络。工程采用 Gradle 9.5.1、Loom 1.17.21 和 Yarn 1.21.11+build.6。三个旧依赖的本地 Maven 副本位于 `gradle/local-repo/`。

```powershell
.\gradlew.bat build runYoutubeUtilsTest runYoutubeVideoIdTest runSpotifyTest runSpotifySpectrumTest runPlayerMotionTest runCosmeticTest
.\gradlew.bat runSpotifyTest runSpotifySpectrumTest -PspotifyReadOnly
.\gradlew.bat productionSmoke
.\gradlew.bat productionSmoke -PplayerMotionSmoke
.\gradlew.bat productionSmoke -PcosmeticSmoke
```

第二行是 Windows 可选只读测试，检查媒体字段和音频帧统计，不发送播放控制命令。第三行会启动真正的客户端，使用发布 JAR 和单独的测试 Mod，在 `build/production-smoke/` 创建测试世界和截图，测试完成后自动退出。第四行是 PlayerMotion 专用短流程（独立目录 `build/playermotion-smoke/`），只验证编辑界面、圆盘与动作播放并保存 pm5–pm8 截图。第五行是装饰专用短流程（独立目录 `build/cosmetic-smoke/`），验证 Click GUI 的「动作」「装饰」按钮、装饰选择界面、动态披风与 Bedrock 动画模型渲染并保存 cs5–cs12 截图。开发测试可用 `.\gradlew.bat runClient -Psmoke`。测试时关闭音乐工具下载与 RPC，离线测试身份可能导致 Realms 授权错误。调试视觉模块时可设置环境变量 `JELLO_VISUAL_SMOKE` 为逗号分隔的模块名子集（例如 `RainReflections,Rain` 或 `Weather`），默认启用全部视觉模块。

### 主菜单缩放与点击测试

在 Windows 桌面运行 `.\gradlew.bat --offline build productionSmoke -PmenuSmoke`。首次运行若本机缺少依赖，请去掉 `--offline`。测试使用独立的 `build/menu-smoke/` 目录，依次最大化、还原到 1280 × 720、调整至 1177 × 699 并再次最大化。每次通过 Minecraft 注册的鼠标回调模拟点击齿轮，检查设置页和返回后的主菜单。截图可对照 [最大化](docs/screenshots/menu-max.png) 与 [还原](docs/screenshots/menu-restored.png)。

## 验证范围与差异

- 使用正式 JAR 在隔离的创造模式世界测试，打开 Sprint 和 Ray Cast。手动跳跃（−45°）、Auto Jump（45°）、Telly Bridge 搭配 Nearest（−32°）各连续跳跃 4 次，三座桥各有 23 格石头（含起点），均在起始高度落地。另已检查 F5 角色朝向、Flux 格挡和 Old Watchdog 的加速及滑行。

- 本机使用 JDK 23，目标字节码为 Java 21。已检查发布包的加载、主菜单、单人世界、HUD、后视镜、右 Shift 事件、地图、键位、Spotlight、暂停菜单、小游戏、账号页面、存档和退出。
- Spotify 实机只读验证已取得媒体状态、标题、时长、封面和回环音频帧。测试时播放器暂停，未验证真实歌曲的律动。游戏内测试使用模拟播放器和合成音频，未向真实 Spotify 发送播放命令。已在隔离单人世界验证模块注册与开关、背包换位、InvManager 整理与 Cleaner 丢弃多余物品（重复护甲与腐肉）、金苹果整理到 Golden Apple Slot、AutoPot 投掷喷溅速度药水、BlockFly 补缺口并恢复槽位，以及 KillAura 和 TargetStrafe 共用目标。未验证外部应用跳转、真实微软登录、多人服务器、Realms、Discord RPC 和 YouTube 实际音频播放。共 50 个模块，未逐一实测所有模式。
- NeoRaven 视觉模块的 1.21.11 移植在正式 JAR 的 productionSmoke 中启用并截图核对：FogBlur 的远距模糊/雾色、FloatingFog 的雾气与漂浮粒子、HazeFilter 的色散与柔光晕影、RainReflections + WhiteDrizzle + Rain 的雨天效果，以及关闭时的资源释放。RainReflections 修复了 1.21.11 `renderWorld` 在绘制手部前清空主深度导致深度采样恒为 1 的问题（在 `WorldRenderer.render` 后捕获世界深度快照）；用 `JELLO_VISUAL_SMOKE=RainReflections,Rain` 独立运行确认 Cinematic SSR 的湿润地面与水洼反射正常。Weather 模块用 `JELLO_VISUAL_SMOKE=Weather` 验证了强制降雨与关闭恢复。该测试中随后的 Scaffold「Diagonal jump bridge」断言在关闭全部视觉模块时同样复现，属于当前 Scaffold 逻辑的已知失败，与本轮改动无关。
- Shadow ESP 使用投影贴图，视觉效果与旧版模板轮廓存在差异。熔炉跟踪使用服务端返回的输出槽，未保留旧版完整的本地配方预测。
- 请遵守所用服务器的规则。许可证限制商业用途及再分发，请勿对外发布本工程或成品。
