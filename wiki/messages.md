[配置 Wiki](README.md) · [开服指南](../README.md)

# 聊天、公告与消息

**查默认配置**　[聊天、私聊和防刷屏](reference.md#chat) · [公告、轮播与定时通知](reference.md#announcement) · [欢迎语和系统提示](reference.md#messages)

新服执行 `--init` 后，控制台输入 `fcl announce guide` 就能试发。默认没有自动轮播。两名玩家可以在同一大厅用 `/msg Alex 你好` 和 `/reply 收到` 测试私聊。

**从 0.13 升级**　先按[运维指南](operations.md)备份，停服并替换同版本组件。执行 `java -jar FanCraftLobby-1.0.1.jar --init` 补齐文件。已有聊天配置会保留，请手动合入需要的新字段。检查自定义命令及别名是否占用下表命令或 `/announce`。基础欢迎语仍在 [configs/messages.yml](basics.md)，进出提示见[玩家与权限](players.md)。

## 频道与私聊

以下是 `modules/chat/config.yml` 完整示例。将 `fcl.chat.vip` 和 `fcl.chat.staff` 按需授给[大厅权限组](players.md)。已有入厅提示、权限或条件时请保留原字段。

```yaml
config-version: 1
mode: local
max-length: 120
cooldown-ms: 1500
repeat-ms: 10000
burst: 5
window: 5s
direct: true
blocked-words: ["示例过滤词"]
format: "<gray>[大厅] <white>%player_prefix%%player_name% › %chat_message%"
hover: "<gold>%player_name% <gray>· 到访 %player_visits% 次"
suggest: "/msg %player_name% "
styles:
  - condition: {type: permission, permission: fcl.chat.vip}
    format: "<gold>[赞助] %player_name% <white>› %chat_message%"
channels:
  - {id: near, radius: 24, format: "<green>[附近] %player_name% › %chat_message%"}
  - {id: staff, permission: fcl.chat.staff, format: "<gold>[管理] %player_name% › %chat_message%"}
feedback:
  filtered:
    text: "<red>请调整发言内容。"
    translations: {en: "<red>Please rephrase your message."}
  received:
    text: "<light_purple>[%chat_target% → 我] %chat_message%"
    translations: {en: "<light_purple>[%chat_target% → me] %chat_message%"}
```

| 玩家操作 | 效果 |
| --- | --- |
| `/channel`、`/channel near`、`/channel local` | 列出可用频道、在 24 格内发言、恢复大厅发言。切换只改变发送目标，接收取决于权限、距离和偏好 |
| `/channel staff` | 收发双方都需对应权限。撤权或删除频道后发送会被拒绝，请手动切回 local |
| `/msg Alex 内容`、`/reply 内容` | 同大厅在线、彼此可见且允许私聊的玩家之间通信。回复指向最近对话对象，离线后失效 |
| `/ignore Alex`、`/ignore`、`/unignore Alex` | 添加当前可见玩家、查看列表、解除。按 UUID 保存，最多 32 人，作用于大厅收到的公聊、私聊与跨服消息 |
| `@Alex` | 在公聊中提醒对方，最多识别 5 个不同名字。`/settings mentions off` 仅关闭提及提示 |
| `/settings private off`、`/settings global off` | 关闭大厅内私聊或跨服频道。其他键有 `chat` 和 `announcements`，均支持 `on`、`off`、`toggle` |
| `/language en_us`、`/language auto` | 保存语言选择或恢复跟随客户端。适用于公告和配置了翻译的聊天反馈 |

- `mode: local` 启用本套聊天，`proxy` 用于代理已接管普通聊天的场景，`"off"` 关闭。`direct: false` 单独禁用私聊。
- 内置 `local`，含它最多 16 个频道。ID 用小写字母开头，后接小写字母、数字、下划线或短横线，总长不超过 32。`radius` 为 0～512 格，0 不限距离。自定义频道只要满足收发条件就会收到消息，需要保密时务必加 `permission`。
- 本地格式优先用频道 `format`，再用从上到下首条符合的 `styles`（最多 32 条），最后用根级格式。保留 `%chat_message%`。玩家输入按纯文本显示。
- 冷却和重复检测以毫秒计，重复历史最多 32 条。`burst` 为 1～40 条，`window` 为 1～60 秒，公聊与私聊共用限制。`fcl.chat.bypass` 仅绕过频率限制。过滤词按字面子串匹配，统一全半角、大小写并去除空白等字符，单词最多 64 个字符。先用测试词检查误拦。
- `feedback` 可覆盖 `denied`、`limited`、`filtered`、`unavailable`、`sent`、`received`、`mention`。私聊中 `%chat_target%` 是对方，`%chat_message%` 是正文，提及时 `%chat_target%` 是发言人。

## 跨服频道

1. 按 [Velocity 接入](velocity.md)搭好网络。在代理 `plugins/fancraft/servers.yml` 根级将 `chat-servers` 改为 `[lobby, survival, fabric]`，只列实际参与的节点 ID。`chat-filter: ["示例过滤词"]` 对整个跨服频道生效。
2. 在 **Velocity 权限系统** 给允许收发的玩家授予 `fcl.chat.global`。大厅本地的授权不能代替这一步。执行代理控制台 `fclnet check` 和 `fclnet reload`。
3. 在大厅上述 `channels` 列表末尾追加一行，缩进与 near 一致。保留 `mode: local`。可以再加本地 `permission`，不能设置非零半径。

    `- {id: global, format: "<gold>[%chat_server%] %player_name% › %chat_message%"}`

4. 大厅执行 `fcl reload chat`。大厅玩家用 `/global 你好` 单次发送，或 `/channel global` 切换。子服玩家用代理命令 `/fclglobal 收到`。普通子服聊天保持原样。用没有代理权限的第三个账号确认隔离。

全局格式只允许 `%chat_server%`、`%chat_channel%`、`%player_name%`、`%player_uuid%`、`%chat_message%`。代理限制 256 字、间隔 1.5 秒、连续重复 10 秒。玩家转服后会沿用最近一次大厅同步的禁言、隐身、屏蔽及偏好。全网过滤请配置代理的 `chat-filter`。跨服私聊与公告详见[跨服消息](network.md#跨服消息)。`--local` 无法测试跨服。排查时先查节点 ID 与代理权限，再查大厅频道、`chat` 和 `global` 偏好以及两侧过滤词。

## 轮播和定点公告

将下例放入 `modules/announcement/config.yml`。示例每 5 分钟轮换指南和设置提示，周五 20 点向有活动权限的玩家显示标题，指定日期早上显示重要通知。请把示例日期和文字改成自己的计划。

```yaml
config-version: 1
locale: zh_cn
timezone: Asia/Shanghai
interval: 5m
random: false
rotation: [guide, settings]
schedule:
  - {message: event, at: "20:00", day: friday}
  - {message: update, at: "08:30", date: "2027-01-01"}
messages:
  - id: guide
    type: chat
    text: "<gold>%player_name%，右键指南针选择子服。"
    translations: {en: "<gold>Use the compass to select a server."}
  - id: settings
    type: actionbar
    duration: 3s
    text: "<aqua>输入 /settings 调整大厅偏好。"
  - id: event
    type: title
    condition: {type: permission, permission: fcl.event}
    text: "<gold>周五活动开始了！"
    sound: ui.button.click
  - id: update
    type: bossbar
    priority: 90
    duration: 10s
    important: true
    text: "<yellow>新年活动已开放"
```

- 只保留 `messages` 可手动发送。`interval` 支持 1 秒至 1 天。无人时暂停轮播，重新有人后等待一个间隔。`random: true` 且有多条时不会连续抽到同一条。
- 定点按指定时区的 24 小时制执行。省略 `day` 和 `date` 则每天执行，两者同时写时必须同时匹配。同一分钟命中同一 ID 只定点触发一次，错过不补发。
- `translations` 最多 16 种。以 `en_us` 为例，先找 `en_us`，再找 `en`，再找 `locale` 指定的翻译，最后用必填的 `text`。`important: true` 可越过普通公告开关，仍检查 `condition`。
- 聊天栏立即投递。其他三种显示位置独立排队，`duration` 为 500 毫秒至 60 秒，默认 3 秒。`priority` 为 0～100，默认 10。高优先级可抢占，同级或更低的公告等待。每人每个位置最多等候 6 条，30 秒过期。动作引擎的临时显示优先级为 50。
- 公告可用 `action` 引用现有动作组，按实际收到公告的玩家执行。若只想在点击 NPC 时给该玩家发一条指南，可新建 `modules/shared/notify.yml`，再把下面的动作 ID 绑到 [NPC 或菜单](interactions.md)。被 `notice` 引用的公告不能再挂 `action`。

```yaml
config-version: 1
actions:
  fcl:action/show_guide:
    - {type: notice, id: guide}
```

## 发布与验收

修改前执行 `fcl config backup`。改完执行 `fcl config check` 和 `fcl config diff`。只改公告用 `fcl reload announcement`，只改聊天用 `fcl reload chat`，同时添加共享动作时用 `fcl reload`。

在控制台依次试发 `fcl announce guide`、`fcl announce settings` 和 `fcl announce update`。游戏内使用 `/announce guide` 需要 `fcl.announce`。把普通公告关掉后应仍看到重要通知。若提示已提交却没显示，请检查条件、偏好、队列和[诊断计数](operations.md)。
