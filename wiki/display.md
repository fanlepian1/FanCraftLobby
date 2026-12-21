[配置 Wiki](README.md) · [开服指南](../README.md)

# 全息文字、计分板与 Tab

**查默认配置**　[空中悬浮文字](reference.md#hologram) · [屏幕右侧计分板](reference.md#scoreboard) · [按 Tab 看到的玩家列表](reference.md#tablist)

下列示例均为完整文件，适合默认测试平台。可以分别试用。修改前保存原配置，修改后先运行 `fcl config check`。所有周期都建议从 1～2 秒起步，只有确实需要动画的行才加快刷新。

## modules/hologram/config.yml

保留默认向导上方的欢迎牌，第二行对每位玩家显示自己的姓名，第三行显示本厅到访排行。执行 `fcl reload hologram`。

```yaml
config-version: 1
holograms:
  fcl:hologram/welcome:
    position: [8.5, 68.4, 11.5]
    personal: true
    distance: 24
    spacing: 0.32
    shadow: true
    lines:
      - {frames: ["<gold>星港", "<yellow>星港"], refresh: 1s}
      - "<white>欢迎 %player_name%"
      - text: "<aqua>到访第一名 %rank_name% · %rank_value% 次"
        rank: {source: visits, position: 1, empty: "等待上榜"}
```

position 是第一行位置，spacing 是行间距。公共牌只允许公共变量，姓名、排行或物品需要 personal。要随向导移动，给牌增加 `follow: fcl:npc/guide`，位置仍以初始坐标为准。玩家可用 `/settings holograms on` 恢复显示。

## modules/scoreboard/config.yml

用 right 显示自定义右栏，show-numbers 控制默认行号。每套方案最多 15 行。改完执行 `fcl reload scoreboard`，玩家可输入 `/scoreboard` 切换。

```yaml
config-version: 1
enabled: true
refresh: 2s
show-numbers: false
titles: ["<gold>星港大厅"]
lines:
  - "%player_title%%player_name%"
  - {text: "大厅人数", right: "%server_online%/%server_max%"}
  - {text: "延迟", right: "%player_ping% ms", refresh: 1s}
  - "<yellow>/servers 选择子服"
```

## modules/tablist/config.yml

页眉页脚按观察者渲染，名字按名单上的玩家渲染。不要将私密变量放进公开名称。执行 `fcl reload tablist`。

```yaml
config-version: 1
enabled: true
follow-visibility: true
show-self: true
headers: ["<gold>星港 · %player_name%"]
footers: ["<gray>大厅在线 %server_online%"]
name: "%player_prefix%%player_title%%player_name%%player_suffix%"
name-refresh: 2s
groups:
  - condition: {type: permission, permission: fcl.staff}
    priority: 100
    prefix: "<gold>[管理] "
  - priority: 0
sort: [-priority, ping, name]
```

groups 按顺序取第一个符合条件的条目，所以兜底组放最后。这里的 priority 控制 Tab 顺序，和权限组 weight 分开设置。排序字段前的减号表示降序。follow-visibility 让玩家隐藏他人时，名单一并更新。

需要左右键翻页、自动轮播、按条件切换整套计分板或接入扩展排行时，见 [展示系统完整示例](../docs/31-展示系统.md)。
