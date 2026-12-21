[配置 Wiki](README.md) · [开服指南](../README.md)

# 配一个可以走进去的选服大厅

**查默认配置**　[回城、传送点和交互总开关](reference.md#travel) · [区域、限制和传送门](reference.md#region) · [步速、飞行、二段跳与跳板](reference.md#movement) · [自定义玩家指令](reference.md#command)

以下五段配置可在默认石英广场一起试用。玩家从出生点向东走 10 格会看到入口提示，点击确认后开始倒计时。离开入口会取消，停留 3 秒会被送到西侧广场。本机测试无需代理，接入 Velocity 后可将出口改成子服。

**从 0.14 或更早版本升级**　按[运维步骤](operations.md)备份，停服后换用同版本组件，执行 `java -jar FanCraftLobby-1.0.1.jar --init`。已有 YAML 会保留。先检查旧命令与别名是否占用了 `warp`、`warps`、`back`、`setwarp`、`delwarp`、`fly`、`portal`。示例坐标仅适用于新建的测试平台，真实地图请先看[地图与保护](world.md)。

## 1. 传送点和出生策略

编辑 `modules/travel/config.yml`。`warps` 中的 ID 可以给菜单、NPC、传送门和命令共用。常驻 BossBar 与限时公告可以同时显示，删除 `bossbar` 段即可关闭常驻栏。

```yaml
config-version: 1
arrival:
  mode: fixed
  first: west
  returns: {survival: west}
boundary: spawn
cooldown: 1s
back: true
warps:
  west: {position: [5.5, 65, 8.5, -90, 0]}
  lounge:
    position: [10.5, 65, 12.5]
    permission: fcl.lounge
    condition: {type: compare, key: player_visits, op: ge, value: 1}
    cooldown: 3s
interactions: {items: true, blocks: true, npc: true, players: true, pose: true, jump: true}
bossbar:
  color: BLUE
  interval: 2s
  frames: ["<aqua>欢迎 %player_name%", "<yellow>在线 %server_online% / %server_max%"]
```

输入 `/warps` 查看当前能使用的传送点，`/warp west` 传送。`/back` 可以返回上一个安全位置，站在传送门里发起传送不会记录门内坐标。`/spawn` 始终回到 world 中的固定安全点。`boundary: stop` 可以拦住越界移动，掉入虚空仍会救援。

`first` 对首次到访生效，之后 `returns` 按档案记录的最近子服 ID 匹配，重新登录也会使用这条记录。两者使用传送点 ID，不满足传送点条件时再按 `mode` 选择。无需特殊位置时删除这两个字段。

| mode | 选择方式 |
| --- | --- |
| `legacy`、`random` | 沿用 [world 配置](world.md)中的安全备选点随机出生，没有可用备选时回固定点 |
| `fixed` | 总是在固定点出生 |
| `radius` | 配 `radius: 6`，可选 1～64 格。尝试已加载区块中的安全地面，找不到时使用固定点 |
| `weighted` | 配 `weights: {west: 3, lounge: 1}`。只在当前玩家可使用的点之间抽取，每项权重 1～1000 |
| `last` | 退出时保存安全位置，重进时检查地图标识、边界、地面、空间和区域权限。旧地图坐标无效时回固定点 |

最多 128 个传送点，冷却 250ms～5m。坐标为 `[x, y, z]` 或 `[x, y, z, yaw, pitch]`。传送点和区域 ID 用小写字母开头，允许小写字母、数字、下划线、短横线，总长最多 32。常驻栏支持 1～32 帧，刷新间隔 500ms～60s，颜色支持 BLUE、GREEN、PINK、PURPLE、RED、WHITE、YELLOW。

## 2. 区域与传送门

编辑 `modules/region/config.yml`。默认 `regions: {}`。下例需要第 4 步的动作。传送门与受限区域不能包含固定出生点，传送点不要放在任何门内。

```yaml
config-version: 1
regions:
  east:
    type: cylinder
    center: [18.5, 64, 8.5]
    radius: 2
    height: 4
    priority: 100
    enter: fcl:action/east_enter
    leave: fcl:action/east_leave
    flight: false
    jump: false
    pose: false
    bossbar: {color: GREEN, frames: ["<green>西广场入口", "<yellow>离开可取消"]}
    portal: {type: warp, target: west, confirm: true, countdown: 3s, cooldown: 5s}
  west_square:
    type: cuboid
    min: [3, 64, 6]
    max: [7, 69, 11]
    priority: 10
    bossbar: {frames: ["<gold>西广场 · 输入 /servers 选服"]}
```

- `cuboid` 用最小、最大坐标。`cylinder` 的 center 是底面中心，另需半径和高度。`sphere` 用中心和半径。`polygon` 用 `points: [[0,0],[6,0],[2,4]]` 这一类 X、Z 顶点列表，加 `min-y` 和 `max-y`。按边缘顺序填写 3～32 个顶点，避免自交。
- 可选 `stay` 和 `interval: 5s` 让停留的玩家循环触发动作，最短 1 秒。重叠区域按优先级从高到低，其次按 ID 升序。进出与停留按区域分别触发，各开关取第一个明确值，常驻栏和传送门各取首个已配置项。最多 256 个区域，按覆盖的区块累计最多 16384 条索引。
- 区域 `permission` 限制进入，重叠时需满足全部准入权限。`fcl.region.bypass` 可绕过准入。只限制转服时把 `permission` 写在 `portal` 内。`hide-players: true` 暂时隐藏其他玩家，离开后恢复自己的偏好。
- `items` 控制快捷栏动作，`blocks` 控制扩展方块交互，`players` 控制玩家间交互，`npc` 控制 NPC 与全息点击，`pose` 控制姿态，`jump` 控制二段跳和跳板。默认值来自 travel 的 interactions。可单独授权 `fcl.interact.items` 等对应节点。地图只读与物品保护始终有效。
- 开启 `confirm` 后可以点击提示或输入 `/portal confirm`，有效期 15 秒。`/portal cancel` 或走出入口可取消。倒计时支持 100ms～60s，省略立即触发。冷却 500ms～5m，在冷却期间进入需离开再进。

### 改为进入子服

只替换 `portal` 这一项。跨服需要先接入 [Velocity](velocity.md)。

| 目标 | 写法 |
| --- | --- |
| 直达某个子服 | `portal: {type: server, target: survival, countdown: 3s}` |
| 按[代理策略](network.md)选择可用节点，默认优先人数少的服 | `portal: {type: group, target: survival, cooldown: 5s}` |
| 打开默认选服菜单 | `portal: {type: action, target: fcl:action/servers}` |

## 3. 玩家移动

编辑 `modules/movement/config.yml`。示例开启二段跳，并在出生点附近设置一个按玩家朝向弹出的跳板。若不需要，关闭 enabled 并删掉 pads 列表。

```yaml
config-version: 1
walk-speed: 0.1
fly-speed: 0.05
double-jump:
  enabled: true
  forward: 9
  up: 9
  cooldown: 1200ms
pads:
  - {position: [12, 64, 8], forward: 12, up: 14, cooldown: 2s}
```

- `walk-speed` 范围 0.01～0.5，`fly-speed` 范围 0.01～0.3。`/fly` 仅在允许飞行的地方生效。全局开关在 protection，区域 `flight` 可以覆盖。若再设根级 `permission: fcl.flight`，普通玩家还需这个权限。
- 飞行优先于二段跳。双击跳跃触发二段跳后需落地并结束冷却。跳板位置填写脚下方块。`forward` 范围 0～40，`up` 范围 1～30，单位为格每秒。两者共用发射冷却，范围 500ms～60s。可在 double-jump 或单个跳板上添加 permission。

## 4. 共享动作

新建 `modules/shared/travel_demo.yml`。已有[菜单和 NPC](interactions.md)可以直接绑定 `fcl:action/to_west`。`warp:west` 的完整形式为 `{type: warp, id: west}`，支持 `on-success` 和 `on-rejected`。远端区块需要异步加载时成功表示请求已提交。

```yaml
config-version: 1
actions:
  fcl:action/to_west:
    - "warp:west"
  fcl:action/east_enter:
    - "message:<aqua>已进入 %region%，点击确认前往西广场。"
  fcl:action/east_leave:
    - "message:<gray>已离开入口。"
```

模板支持 `%region%`、`%regions%`、`%warp%`、`%flying%`、`%weather%`、`%world_time%`。依次表示首个区域、全部命中区域、最近的传送目标、是否正在飞行、天气和游戏时间。`{type: region, id: east}` 可用于已有条件系统，包括计分板方案和菜单显示条件。

## 5. 自定义子命令

`modules/command/config.yml` 示例保留默认回城和选服入口。已有自定义命令时仅合并 tour 那一项。`/tour` 打开主菜单，`/tour west` 执行传送，`/tour servers` 打开选服页。子命令共用父命令的权限、条件、冷却和延迟，最多 32 个，不能与 argument 同时配置。

```yaml
config-version: 1
routes:
  - {name: hub, aliases: [lobby], action: fcl:action/home, cooldown-ms: 1500, delay-ms: 1000, cancel-on-move: true}
  - {name: servers, aliases: [listservers], action: fcl:action/servers, cooldown-ms: 500, delay-ms: 0}
  - name: tour
    action: fcl:action/main
    cooldown-ms: 500
    delay-ms: 0
    subcommands: {west: fcl:action/to_west, servers: fcl:action/servers}
```

## 发布与验收

改动前执行 `fcl config backup`。五个文件都保存后，控制台依次输入 `fcl config check`、`fcl config diff`、`fcl reload`。首次部署先停服执行 `--check` 和 `--world-check`，再以 `--local` 启动。用 `/spawn` 回到中央，从东门确认传送一次，再试一次中途离开。只改一项时可分别重载 travel、region、movement 或 command。

| 管理操作 | 权限 |
| --- | --- |
| 在安全位置执行 `/setwarp west` 新增或移动，`/delwarp west confirm` 删除 | `fcl.warp.edit` |
| 站在第一角执行 `/fcl region pos1`，走到对角执行 `/fcl region create plaza` 创建长方体，`/fcl region delete plaza confirm` 删除 | `fcl.region.edit` |
| `/fcl region list`、`/fcl region info`、`/fcl region preview plaza`，粒子轮廓仅自己可见，持续 10 秒 | `fcl.region.inspect` |
| `/fcl world info` 查看区块、边界、时间和天气 | `fcl.world.inspect` |

游戏内编辑会备份并重新序列化相应 YAML，可能改变注释和排版。磁盘上有未发布改动时会拒绝编辑。修改前后都请检查引用，尤其是删除传送点、改名和换图。
