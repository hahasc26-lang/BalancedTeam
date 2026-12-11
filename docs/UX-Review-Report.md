# BalancedTeam 使用体验（UX）审查报告

> 审查日期：2026-12-11
> 审查范围：全部玩家/管理员可感知路径 —— 命令反馈、GUI 交互、消息与本地化、音效、冷却与错误提示、配置默认值
> 审查方式：静态代码走查（`src/main/java` 全部 60 个类）+ 三份语言文件（en_US / zh_CN / zh_TW，各 323 键）交叉比对

---

## 一、总体评价

插件整体体验设计成熟度较高：

| 维度 | 评价 |
|------|------|
| 本地化体系 | ★★★★★ 三语言键完全对齐、占位符一致、自动语言检测 + 玩家手动切换 + 回退链完整 |
| GUI 结构 | ★★★★☆ 分页、防抖、防拖拽刷物品、二次确认、空占位提示齐全 |
| 音效反馈 | ★★★★☆ 点击/翻页/成功/失败/警告五类音效覆盖良好 |
| 命令反馈 | ★★★☆☆ 大部分路径有提示，但存在**异步失败静默**与**时间单位重复**两类系统性问题 |
| 消息文案 | ★★★☆☆ 存在 `{TIME}` 已格式化又拼接"秒"的单位重复问题（约 15 处） |
| 配置默认值 | ★★★☆☆ 默认 MySQL + 明文密码，对首次使用者不友好 |

以下按严重程度列出所有发现的问题。

---

## 二、P1 — 明显错误 / 直接误导用户

### 1. 时间占位符单位重复（"30 sec 秒" 类问题，约 15 处）

代码统一用 `TimeUtil.formatDuration()` 填充 `{TIME}`/`{TIMEOUT}`/`{REMAINING}`/`{COOLDOWN}`/`{PROTECTION}`，其输出**自带单位**（如 `30秒`、`5min`、`1小时30分`），但大量语言模板又在占位符后硬编码了"秒 / seconds / s"：

| 语言键 | zh_CN 文案（问题部分） | 实际渲染结果 |
|--------|------------------------|--------------|
| `cooldown`（[zh_CN.yml:19](src/main/resources/lang/zh_CN.yml:19)） | `请在 &e{TIME} &c秒后再试` | "请在 **30秒 秒** 后再试" |
| `team_invite_received`（[:75](src/main/resources/lang/zh_CN.yml:75)） | `({TIMEOUT}秒内有效)` | "(**1小时 秒**内有效)" |
| `team_applicant_on_cooldown`（[:91](src/main/resources/lang/zh_CN.yml:91)） | `还剩 &e{TIME} &c秒` | "还剩 60秒 秒" |
| `team_post_war_protected`（[:136](src/main/resources/lang/zh_CN.yml:136)） | `(剩余 {TIME} 秒)` | "剩余 25分 秒" |
| `enemy_post_war_protected`（[:174](src/main/resources/lang/zh_CN.yml:174)） | `(剩余 {TIME} 秒)` | 同上 |
| `truce_protection_started`（[:195](src/main/resources/lang/zh_CN.yml:195)） | `(持续 {TIME} 秒)` | 同上 |
| `truce_list_request_item` / `sent_item` / `protection_item`（[:198-200](src/main/resources/lang/zh_CN.yml:198)） | `(剩余 {TIME} 秒)` | 同上 |
| `gui.menu.ff_leader_tip`（[:386](src/main/resources/lang/zh_CN.yml:386)） | `(冷却: {COOLDOWN}秒)` | "冷却: 30秒秒" |
| `gui.menu.invite_item_lore`（[:394](src/main/resources/lang/zh_CN.yml:394)） | `有 &e{TIMEOUT} &7秒时间确认` | 同上 |
| `gui.notification.invite_item_lore`（[:578](src/main/resources/lang/zh_CN.yml:578)） | `有效时间剩余: &e{REMAINING} &7秒` | 同上 |
| `gui.notification.application_item_lore` | `Expires in: &e{REMAINING} &7seconds` | "Expires in: 50min seconds" |
| `gui.notification.truce_item_lore` | `activates &a{PROTECTION}s` | "activates 30mins" |
| `gui.player_select.player_item_already_invited_lore` | `Expires in: &e{REMAINING}s` | 同上 |

en_US / zh_TW 同样存在。

**修复建议（二选一）：**
- 方案 A（推荐）：删除语言模板中硬编码的"秒/seconds/s"，统一信任 `formatDuration` 输出；
- 方案 B：这些键改为传入裸数字（`String.valueOf(seconds)`），模板保留单位。方案 B 会失去"1小时30分"的复合格式化能力，不推荐。

**附带不一致**：[NotificationGui.java:461](src/main/java/com/balancedteam/gui/NotificationGui.java:461) 的 `bcProtMap.put("TIME", String.valueOf(protectionSeconds))` 传裸秒数，而同文件 [:478](src/main/java/com/balancedteam/gui/NotificationGui.java:478) 传格式化字符串——同一个键两种格式，修复时需统一。

### 2. 异步操作失败完全静默（玩家点击后无任何反馈）

以下路径在数据库/业务返回 `false` 时既不发消息也不播错误音效，玩家会以为"卡了"：

| 位置 | 场景 |
|------|------|
| [TeamCommand.java:666-671](src/main/java/com/balancedteam/command/TeamCommand.java:666) | `/team ff on/off` 切换失败（冷却竞态）→ 无响应 |
| [TeamMenuGui.java:184-191](src/main/java/com/balancedteam/gui/TeamMenuGui.java:184) | GUI 友伤开关失败 → 无响应 |
| [TeamCommand.java:769-788](src/main/java/com/balancedteam/command/TeamCommand.java:769) | `/team ally accept` 失败 → 无响应 |
| [TeamCommand.java:799-806](src/main/java/com/balancedteam/command/TeamCommand.java:799) | `/team ally remove` 失败 → 无响应 |
| [TeamCommand.java:887-904](src/main/java/com/balancedteam/command/TeamCommand.java:887) | `/team enemy add` 失败 → 无响应（GUI 路径 [TeamSelectGui.java:436-439](src/main/java/com/balancedteam/gui/TeamSelectGui.java:436) 有提示，命令路径没有） |
| [AllyManageGui.java:89-107](src/main/java/com/balancedteam/gui/AllyManageGui.java:89) | 解除同盟失败 → 无响应 |
| [ConfirmGui.java:307-310](src/main/java/com/balancedteam/gui/ConfirmGui.java:307) | 解散团队 `thenRun` 无失败分支 → 数据库异常时队长以为已解散 |

**建议**：所有 `thenAccept(success -> ...)` 补齐 `else { SoundUtil.playError + database_error 消息 }`（参照 [TeamCommand.java:1036-1039](src/main/java/com/balancedteam/command/TeamCommand.java:1036) 停战请求的写法）。

### 3. 接受邀请时"先消耗邀请、后检查满员"，导致邀请被白白吞掉

[TeamCommand.java:392-404](src/main/java/com/balancedteam/command/TeamCommand.java:392)：`consumeInvite()` 成功后才发现队伍已满并报错——邀请已被删除，玩家需重新求邀请。
[NotificationGui.java:168-183](src/main/java/com/balancedteam/gui/NotificationGui.java:168)：同样的顺序问题。

**建议**：把 `maxMembers` 检查移到 `consumeInvite` 之前（两处 GUI/命令路径顺序应一致）。

### 4. `/teamlang <错误代码>` 永不报"语言不存在"，静默切换到默认语言

[TeamLangCommand.java:153-160](src/main/java/com/balancedteam/command/TeamLangCommand.java:153)：`resolveLanguageCode()` 在完全匹配失败时会**回退到默认语言**（[ClientLanguageManager.java:241-265](src/main/java/com/balancedteam/manager/ClientLanguageManager.java:241)），因此随后的 `exists` 检查恒为 true，`lang_not_found` 成为死代码。玩家输入 `/teamlang fr_FR` 会收到"已成功切换为 English"——严重误导。

**建议**：`setLanguage` 中先做严格匹配（`languageConfigs.containsKey(normalizeCode(rawCode))` + 前缀匹配白名单），失败直接返回 `lang_not_found`。

### 5. 拒绝不存在的邀请也提示"已拒绝"

[TeamCommand.java:426-440](src/main/java/com/balancedteam/command/TeamCommand.java:426)：`/team reject <不存在的队>` 时 `team == null` 仍发送 `team_invite_rejected`。应提示 `team_invite_no_pending`。

### 6. 聊天手动输入模式的"点击填入命令"硬编码为邀请命令

[ChatInputManager.java:70-74](src/main/java/com/balancedteam/manager/ChatInputManager.java:70)：suggest 组件固定 `ClickEvent(SUGGEST_COMMAND, "/team invite ")`，且提示文案固定读取 `gui.player_select.chat_prompt_suggest`。但 [TeamSelectGui.java:257](src/main/java/com/balancedteam/gui/TeamSelectGui.java:257)（结盟/宣战输入**团队名**）复用同一 `requestInput`——玩家点击自动填入的却是 `/team invite <玩家名>`，完全错误。

**建议**：`requestInput` 增加 `suggestCommand` / `suggestTextKey` 参数，由各调用方传入（`/team ally add `、`/team enemy add `）。

---

## 三、P2 — 体验缺陷

### 7. GUI 全局 200ms 防抖静默吞掉点击

[GuiHolder.java:101-106](src/main/java/com/balancedteam/gui/GuiHolder.java:101)：所有点击共用一个时间戳，200ms 内的第二次点击被无提示丢弃。快速翻页、连续处理多条通知时会被"吞点击"。
**建议**：防抖降为 80-100ms，或仅对**写操作**（邀请/宣战/确认）防抖，翻页/返回等纯导航不设防抖。

### 8. 一次性确认按钮在失败后失效

[GuiHolder.java:45-50](src/main/java/com/balancedteam/gui/GuiHolder.java:45) + [ConfirmGui.java:291](src/main/java/com/balancedteam/gui/ConfirmGui.java:291)：`setOneTimeClickHandler` 先注销再执行，若异步失败（见问题 2），玩家留在确认界面但确认按钮已死，只能取消重进。
**建议**：失败分支中重新注册 handler 或 `holder.refresh(player)`。

### 9. 聊天输入会话可能"劫持"玩家聊天 30 秒

[PlayerListener.java:50-59](src/main/java/com/balancedteam/listener/PlayerListener.java:50)：输入会话激活期间所有聊天被吞掉。玩家点了"手动输入"后又去干别的事，30 秒内正常聊天全部被当作队名/玩家名处理。
**建议**：玩家重新打开任何本插件 GUI 或执行任意命令时自动 `cancel(player, true)`；超时提示中说明"输入 cancel 可取消"。

### 10. 取消关键词硬编码，与语言包脱节

[ChatInputManager.java:152-164](src/main/java/com/balancedteam/manager/ChatInputManager.java:152)：`cancel/exit/quit/取消` 写死在代码里；`chat_input_cancel_keyword` 语言键缺失时（当前三份语言包均未定义该键）其他语言玩家无本地化取消词。
**建议**：在语言包补充 `chat_input_cancel_keyword`（zh_TW：`取消`，en_US：`cancel`），代码硬编码词保留为兜底。

### 11. 伤害被保护拦截时，受害者无感知

[DamageListener.java:83-117](src/main/java/com/balancedteam/listener/DamageListener.java:83)：只向**攻击者**发送提示。水晶/TNT 混战中受害者莫名其妙不掉血，容易误以为卡顿或外挂。
**建议**：以更长冷却（如 5s）向受害者发送轻量 actionbar 提示（`actionBar` 不刷屏）。

### 12. 邀请/申请消息不可点击

[TeamCommand.java:362](src/main/java/com/balancedteam/command/TeamCommand.java:362) 的 `team_invite_received` 与 [TeamDetailGui.java:244](src/main/java/com/balancedteam/gui/TeamDetailGui.java:244) 的 `team_apply_received` 均为纯文本。
**建议**：参照 [ChatInputManager.java:73-79](src/main/java/com/balancedteam/manager/ChatInputManager.java:73) 的 TextComponent 用法，为"接受/拒绝"加 `SUGGEST_COMMAND`/`RUN_COMMAND` 点击事件（注意 spigot API 的 Bukkit 兼容降级已有先例可抄）。

### 13. `createTeam` 失败统一报 `database_error`，掩盖真实原因

[TeamCommand.java:282-290](src/main/java/com/balancedteam/command/TeamCommand.java:282)：`TeamManager.createTeam` 对"已在队/冷却中/重名竞态"都返回 `null`（[TeamManager.java:107-116](src/main/java/com/balancedteam/manager/TeamManager.java:107)），玩家收到"数据库操作失败"。GUI 创建入口同样受影响。
**建议**：`CompletableFuture<Team>` 改为携带失败原因的返回结构，或至少区分 null 原因映射到对应消息键。

### 14. 入队申请有效期复用 `invite_timeout_seconds`

[TeamDetailGui.java:227](src/main/java/com/balancedteam/gui/TeamDetailGui.java:227)：申请超时读取的是邀请配置项。管理员想单独调整申请有效期无法做到，且帮助文案若区分"邀请/申请超时"会失真。
**建议**：新增 `balance.application_timeout_seconds` 配置（默认回退到 invite 值以兼容）。

### 15. 盟友管理 GUI 控制栏布局不一致

[AllyManageGui.java:121-154](src/main/java/com/balancedteam/gui/AllyManageGui.java:121)：上一页槽 27、下一页槽 35（第 4 行两端）、申请按钮槽 31（第 4 行中间）、返回槽 49（第 6 行）——同功能按钮位置与 EnemyManageGui/TeamMenuGui 习惯不一致（其他界面翻页在底行 45/53）。
**建议**：统一为"内容区 + 底行控制栏（45 上一页 / 49 返回 / 53 下一页）"布局。

### 16. 未加入队伍界面的"创建团队"按钮点击无引导

[TeamNotJoinedGui.java:59](src/main/java/com/balancedteam/gui/TeamNotJoinedGui.java:59)：点击只播 ding。lore 里写着命令却不能点击填入。
**建议**：点击后 `player.closeInventory()` + 聊天栏 `SUGGEST_COMMAND: "/team create "` 组件，或复用 ChatInputManager 直接输入队名创建。

### 17. 大型服务器玩家选择无搜索

[PlayerSelectGui.java:40-43](src/main/java/com/balancedteam/gui/PlayerSelectGui.java:40)：全量在线玩家 45/页翻页。200 人在线需翻 5 页找 ID。已有手动输入兜底，但输入前需先点按钮、关界面。
**建议**：底部加"按首字母过滤"或复用 ChatInputManager 做关键字过滤分页。

### 18. 团队聊天无频率限制

[ChatManager.java:69](src/main/java/com/balancedteam/manager/ChatManager.java:69)：`/tc` 锁定模式 + 直接发送均无冷却，配合 `balancedteam.chat.color` 权限可刷屏。
**建议**：增加 `chat.cooldown_ms`（默认 300-500ms）防连发。

---

## 四、P3 — 打磨建议

1. **`[NO_PREFIX]` 文档承诺未实现**：语言文件头注释（[zh_CN.yml:9](src/main/resources/lang/zh_CN.yml:9)）声明"以 [NO_PREFIX] 开头的消息不加前缀"，但 [ConfigManager.getMessage](src/main/java/com/balancedteam/config/ConfigManager.java:130) 无条件拼接前缀。要么实现，要么删除注释。
2. **`formatDuration` 英文单位无空格**：[TimeUtil.java:156-157](src/main/java/com/balancedteam/util/TimeUtil.java:156) `<60s` 分支返回 `30sec`（无空格），与 ≥60s 分支的 `5min 30sec` 风格不一致。
3. **首次安装默认 MySQL**：[config.yml:19-25](src/main/resources/config.yml:19) 默认 `type: mysql` + `root/password` 占位，未配置 DB 的服主开服直接失败（插件 disable）。建议默认 `sqlite`，并在 MySQL 连接失败日志中给出"如何切换 sqlite"的指引。
4. **`/teamadmin disband` 无二次确认**（[TeamAdminCommand.java:63](src/main/java/com/balancedteam/command/TeamAdminCommand.java:63)）：管理员手滑即删队。建议加 `confirm` 参数或复用 ConfirmGui。
5. **`/teamadmin reload` 不重载数据库配置**：改 DB 密码需重启。消息文案已如实说明"配置及语言文件"，可接受，但可提示"数据库配置需重启生效"。
6. **停战全服广播噪音**：[TeamCommand.java:1109-1111](src/main/java/com/balancedteam/command/TeamCommand.java:1109) 每次停战全服广播（结盟同样）。小服合理，大服建议做成可配置 `balance.broadcast_alliances: true/false`。
7. **`TeamDetailGui` 局部变量命名 `Team Team`**（[TeamDetailGui.java:256](src/main/java/com/balancedteam/gui/TeamDetailGui.java:256)）：类型与变量同名，可读性差（非功能问题）。
8. **成员列表 lore 无行数上限**：[TeamDetailGui.java:73-81](src/main/java/com/balancedteam/gui/TeamDetailGui.java:73) 成员全部展开，若 `max_members` 调大（如 50）lore 会超出屏幕。建议超过 ~10 人截断并显示"…及其他 N 人"。
9. **`/team list` 非法页码静默回退**（[TeamCommand.java:63-68](src/main/java/com/balancedteam/command/TeamCommand.java:63)）：可接受，但建议对非数字参数提示 usage。
10. **音效可配置化**：SoundUtil 音效硬编码，部分玩家/服务器希望静音或自定义。建议 `config.yml` 增加 `sounds:` 节（含 `enabled: false` 总开关）。
11. **`team_create_invalid_name` 文案与正则脱节**：文案写死"仅支持中英文、数字和下划线"，但 `name_regex` 可配置（如允许空格）。建议文案改为引用配置说明或中性表述"名称不符合服务器规则"。
12. **`/team` 无参数对玩家直接开 GUI、对控制台开 help**——合理；但 `plugin.yml` 中 `team` 的 `usage: /team help` 对玩家实际是开 GUI，可改为 `/team [子命令]`。

---

## 五、亮点（建议保持）

- 三语言文件 323 键**零缺失、占位符零差异**（脚本比对验证）；
- 语言解析五级回退链（精确 → 前缀模糊 → 客户端默认 → 服务端 → 兜底）设计完善；
- GUI 防物品提取（[GuiListener.java:26-40](src/main/java/com/balancedteam/listener/GuiListener.java:26)）、一次性确认按钮、状态二次校验（[ConfirmGui.java:294-299](src/main/java/com/balancedteam/gui/ConfirmGui.java:294)）严谨；
- 伤害拦截消息 1.5s 冷却防刷屏（[DamageListener.java:522-534](src/main/java/com/balancedteam/listener/DamageListener.java:522)）；
- 危险操作（解散/踢人/转让/升降职）全部有二次确认 GUI + 颜色语义（红/黄/绿玻璃背景）；
- 团队聊天颜色权限管控（普通玩家无法注入颜色码，[ChatManager.java:80-84](src/main/java/com/balancedteam/manager/ChatManager.java:80)）；
- Tab 补全深度上下文感知（停战请求按"可接受/可撤销"分别补全，[TeamCommand.java:1260-1288](src/main/java/com/balancedteam/command/TeamCommand.java:1260)）。

---

## 六、修复优先级路线图

| 优先级 | 事项 | 工作量 |
|--------|------|--------|
| P1-1 | 清理语言文件时间单位重复（约 15 键 × 3 文件）+ 统一 `bcProtMap` 裸秒数 | 小 |
| P1-2 | 补齐 7 处异步失败静默分支的 `else` 反馈 | 小 |
| P1-3 | 接受邀请的满员检查前置（2 处） | 极小 |
| P1-4 | `/teamlang` 严格匹配修复死代码分支 | 小 |
| P1-6 | ChatInputManager suggest 命令参数化 | 小 |
| P2 | 防抖策略、一次性按钮失败恢复、输入会话劫持防护、受害者提示、可点击消息 | 中 |
| P3 | 默认 sqlite、音效配置化、广播开关、布局统一等 | 按需 |

---

*报告由静态代码走查生成；P1 级问题均给出文件行号定位，可直接按图索骥修复。*
