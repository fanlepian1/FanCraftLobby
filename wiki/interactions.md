[配置 Wiki](README.md) · [开服指南](../README.md)

# 让 NPC、指南针和命令打开同一张菜单

**查默认配置**　[共用动作、条件与变量](reference.md#engine) · [共用菜单动作和物品](reference.md#lobby) · [可点击的向导](reference.md#npc) · [箱子菜单和选服页](reference.md#menu) · [底部九格快捷栏](reference.md#hotbar) · [自定义玩家指令](reference.md#command)

本例给默认大厅增加一张「旅行站」菜单。玩家可通过 NPC、快捷栏第三格或 `/travel` 打开，再进入原有选服页或切换计分板。**不需要接入代理就能测试打开菜单和切换计分板。** 真正转服时再配置 [Velocity](velocity.md)。

先在控制台执行 `fcl config backup`。保留默认的 `modules/shared/engine.yml` 和 `modules/shared/lobby.yml`。以下五步是一组修改，写完再统一重载。

## 1. 定义动作和物品

新建 `modules/shared/travel.yml`，写入以下完整内容。`actions` 定义做什么，`items` 定义物品及其右键行为。自定义 ID 建议使用小写英文和下划线，沿用 `fcl:类型/名字` 的格式。

```yaml
config-version: 1
actions:
  fcl:action/travel:
    - "open-menu:fcl:menu/travel"
  fcl:action/board_switch:
    - {type: preference, key: sidebar, value: toggle}
items:
  fcl:item/travel:
    material: COMPASS
    name: "<gold>旅行站"
    lore: ["<gray>%player_name%，右键选择目的地"]
    use: fcl:action/travel
  fcl:item/board_switch:
    material: PAPER
    name: "<yellow>切换计分板"
```

- `engine.yml` 的 timezone 影响日期变量。保留 `fcl:action/join` 作为入厅动作。`lobby.yml` 提供默认菜单、回城、显隐、转服动作和物品。共享目录可拆分多个文件，ID 须唯一。
- 想点击就转服，在对应动作中用 `"connect:survival"`。survival 必须与代理登记的子服 ID 一致。`connect:last` 返回上次成功进入的子服。用 `"connect:group:survival"` 按[服务器组](network.md)选服。若改为 games，记得一起改物品里的 `%server_games_status%` 等变量。
- 例如要限制权限，可把 travel 动作的列表改为含 `permission: fcl.travel` 和 `steps` 的对象，将原列表移入 steps，再给玩家 [授予节点](players.md)。入口都引用同一动作时，只改一处即可。
- [进阶动作、嵌套条件与变量](../docs/30-动作条件与变量.md) 中有可运行的条件判断、变量计算和参数传递示例。

## 2. 增加菜单

将下面的内容合并到 `modules/menu/config.yml` **已有的 menus 下面**，与 `fcl:menu/main` 平级。不要再添加 menus，也不要删除原入口。示例保留了这一级需要的两个前导空格。

```yaml
  fcl:menu/travel:
    title: "<dark_aqua>旅行站"
    rows: 1
    slots:
      "2": {item: fcl:item/servers, click: fcl:action/servers}
      "4": {item: fcl:item/board_switch, click: fcl:action/board_switch}
      "6": {item: fcl:item/close, click: fcl:action/close}
```

普通箱子每排 9 格，rows 为 1～6。**菜单槽位从 0 开始**，因此上面三个按钮在第 3、5、7 格。也可用默认主菜单的 layout 和 icons 方式排列，空格算一个格子。`main` 指定 `/menu` 入口。[分页、搜索、表单和动态物品](../docs/28-GUI菜单与物品.md)

## 3. 绑定快捷栏

`modules/hotbar/config.yml` 完整替换示例。**快捷栏从 1 开始**，selected 为进服选中的位置。右键物品执行第一步的 use 动作。

```yaml
config-version: 1
selected: 1
slots:
  "1": fcl:item/navigator
  "3": fcl:item/travel
  "5": fcl:item/visibility
  "9": fcl:item/home
```

## 4. 放置 NPC

将下面的条目加入 `modules/npc/config.yml` 的 npcs 下。坐标按测试平台设置，实图请先调整。右键进入旅行站，左键直接进入选服页。

```yaml
  fcl:npc/station:
    type: mannequin
    name: "<gold>旅行站向导"
    position: [5.5, 65, 10.5, 180, 0]
    distance: 5
    cooldown: 350ms
    look: viewer
    range: 8
    right: fcl:action/travel
    left: fcl:action/servers
```

name 使用静态文字，个性化文字可另配 [跟随全息牌](display.md)。distance 是交互距离，必须大于 0 且最多 8 格。range 是注视等行为的范围。可用 click 统一绑定，也支持 shift-left、shift-right。只有 mannequin 可配置 skin。更多类型、皮肤、巡逻与接近事件见 [NPC 配置](../docs/27-NPC系统.md)。

## 5. 注册命令并验证

把下面的列表项加入 `modules/command/config.yml` 的 routes 下。name 不带斜杠，不得覆盖内置命令或其他别名。冷却和延迟单位均为毫秒，范围 0～60000。

```yaml
  - name: travel
    aliases: [trip]
    action: fcl:action/travel
    cooldown-ms: 500
    delay-ms: 0
```

控制台依次执行 `fcl config check`、`fcl config diff`、`fcl reload`。进服后分别测试 `/travel`、右键第三格和右键向导。若校验提示未知动作，先核对前缀和缩进，再确认 travel.yml 在 shared 目录且无重复 ID。只改现有菜单时可用 `fcl reload menu travel`。
