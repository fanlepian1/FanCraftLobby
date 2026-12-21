[配置 Wiki](README.md) · [开服指南](../README.md)

# 玩家、权限与聊天

**查默认配置**　[管理员、权限组和称号](reference.md#permissions) · [默认能看见谁](reference.md#visibility) · [聊天、私聊和防刷屏](reference.md#chat)

## configs/permissions.yml

下面是一份完整示例。先把示例 UUID 换成代理认证后的真实 UUID，或将 administrators 改成空列表。测试服的离线 UUID 不能当作正式身份。普通玩家默认可用「探索者」称号，赞助组继承普通组并解锁「星光」。

```yaml
config-version: 1
administrators: ["00000000-0000-0000-0000-000000000001"]
default-permissions: []
default-groups: [member]
groups:
  member:
    weight: 1
    allow: [fcl.badge.explorer]
  supporter:
    weight: 20
    inherits: [member]
    proxy: true
    prefix: "[赞助] "
    allow: [fcl.badge.star]
members: {}
titles:
  explorer: {text: "[探索者] ", permission: fcl.badge.explorer}
  star: {text: "[星光] ", permission: fcl.badge.star}
```

1. 保存后执行 `fcl config check` 和 `fcl reload permissions`。在 `--local` 下输入 `/badge explorer`，然后打开 Tab 检查称号。本机模式只应用默认组和默认节点，忽略管理员、成员 UUID 与代理授权。
2. 指定成员可将 members 改为 `members: {"00000000-0000-0000-0000-000000000002": [supporter]}`，替换为目标玩家的 UUID。也可用 [代理同步](velocity.md)，按需选一种即可。单设 proxy 并不会自动授予组。
3. 管理员 UUID 获得全部节点。其他玩家合并所有组的精确节点，deny 优先于 allow 和 default-permissions。不支持通配符。主组按直接所属组的 weight 取最高值。不要给默认组管理权限。
4. 使用 `/playerctl check 玩家名 fcl.badge.star` 核对权限，需要 `fcl.players.manage`。取消授权后称号会停止展示，之前的选择仍保留。

## modules/chat/config.yml

以下完整示例启用本地聊天与入厅广播。提示只发给有权看见该玩家且开启进出提示的其他人。单人测试欢迎消息请改 [configs/messages.yml](basics.md)。

```yaml
config-version: 1
mode: local
first-join: "<gold>欢迎新玩家 %player_name%"
join: "<green>+ %player_name%"
quit: "<red>- %player_name%"
max-length: 120
cooldown-ms: 1500
repeat-ms: 10000
format: "<gray>[大厅] <yellow>%player_prefix%%player_title%%player_name%%player_suffix% <gray>› <white>%chat_message%"
hover: "<gold>%player_name% · 到访 %player_visits% 次"
```

- `format` 必须包含 `%chat_message%`。max-length 为 1～256，cooldown-ms 为 0～60000，repeat-ms 为 0～300000。改完执行 `fcl reload chat`。
- `mode: proxy` 用于代理已接管聊天的网络。`mode: "off"` 关闭大厅本地聊天。默认 `suggest` 点击名字后预填内置 `/msg`。同大厅私聊需要 `mode: local` 和 `direct: true`。更多设置见[聊天与公告](messages.md)。
- `fcl.chat.silent` 免进出广播，`fcl.chat.bypass` 绕过聊天频率限制。`/playerctl mute 玩家名` 限制本次会话从大厅发出的聊天、私聊和跨服消息，需 fcl.players.manage 和 fcl.players.mute。

## 玩家自己改什么

`/settings` 打开可点击的设置列表。`/settings sounds off` 关闭动作音效，`/settings visibility admins` 只看管理员，`/badge none` 清空称号。`/profile` 查看档案。偏好和称号跨重连保存，隐身与禁言在断开后解除。

全部管理命令、首次加入动作、称号变量和菜单开关写法见 [玩家管理与权限](../docs/32-玩家管理与权限.md)。
