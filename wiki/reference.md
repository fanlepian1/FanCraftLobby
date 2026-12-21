# 按文件查配置

[返回 Wiki 首页](README.md) · [第一次改配置](README.md#第一次修改配置) · [报错与回退](operations.md)

表中路径从你启动大厅的目录算起。用浏览器查找文件名或字段名，点路径查看含义和默认文件。表格中的斜线分隔并列字段，点号表示下一层。例如 `double-jump.enabled` 表示在 `double-jump:` 下缩进两个空格写 `enabled: true`。以「可选」标出的项目默认文件里可能没有。

- 前 27 份由大厅 `--init` 生成。保留各自的 `config-version`，它标明配置格式，安全配置为 2，其余为 1。不要填服务端版本号。
- 最后 6 份属于代理、扩展和开发示例。只安装核心 JAR 时无需创建它们。Paper 和 Fabric 桥通过[环境变量与维护标记](velocity.md)设置，子服不用复制代理目录。
- 示例中的玩家名、坐标、节点名应换成自己的。展开的默认文件用来对照，请先备份再改动。字母大小写、缩进和引号都要保留。多处联动时先一起检查再重载。

<a id="files"></a>

| 文件 | 改什么 | 如何生效 |
| --- | --- | --- |
| [`config.yml`](#base) | 大厅身份和人数 | 重启 |
| [`configs/network.yml`](#network) | 连接端口 | 重启 |
| [`configs/performance.yml`](#performance) | 玩家能看多远 | 重启 |
| [`configs/messages.yml`](#messages) | 欢迎语和系统提示 | fcl reload messages |
| [`configs/logger.yml`](#logger) | 日志详细程度 | fcl reload logger |
| [`configs/modules.yml`](#modules) | 可选模块 | 重启 |
| [`configs/security.yml`](#security) | 转发、指令冷却和扩展信任 | 修改密钥变量名或信任名单后重启。仅改冷却用 fcl reload security |
| [`configs/storage.yml`](#storage) | 玩家数据和停服保存 | 重启 |
| [`configs/permissions.yml`](#permissions) | 管理员、权限组和称号 | fcl reload permissions |
| [`modules/world/config.yml`](#world) | 地图和出生点 | 重启。更换地图先执行 --world-check |
| [`modules/protection/config.yml`](#protection) | 进厅状态和保护 | 重启 |
| [`modules/visibility/config.yml`](#visibility) | 默认能看见谁 | 重启 |
| [`modules/time/config.yml`](#time) | 时间和天气 | fcl reload changed |
| [`modules/shared/engine.yml`](#engine) | 共用动作、条件与变量 | fcl reload changed |
| [`modules/shared/lobby.yml`](#lobby) | 共用菜单动作和物品 | fcl reload changed |
| [`modules/npc/config.yml`](#npc) | 可点击的向导 | fcl reload changed |
| [`modules/menu/config.yml`](#menu) | 箱子菜单和选服页 | fcl reload changed |
| [`modules/hotbar/config.yml`](#hotbar) | 底部九格快捷栏 | fcl reload changed |
| [`modules/command/config.yml`](#command) | 自定义玩家指令 | fcl reload changed |
| [`modules/hologram/config.yml`](#hologram) | 空中悬浮文字 | fcl reload hologram |
| [`modules/scoreboard/config.yml`](#scoreboard) | 屏幕右侧计分板 | fcl reload scoreboard |
| [`modules/tablist/config.yml`](#tablist) | 按 Tab 看到的玩家列表 | fcl reload tablist |
| [`modules/travel/config.yml`](#travel) | 回城、传送点和交互总开关 | fcl reload changed |
| [`modules/region/config.yml`](#region) | 区域、限制和传送门 | fcl reload changed |
| [`modules/movement/config.yml`](#movement) | 步速、飞行、二段跳与跳板 | fcl reload changed |
| [`modules/chat/config.yml`](#chat) | 聊天、私聊和防刷屏 | fcl reload chat |
| [`modules/announcement/config.yml`](#announcement) | 公告、轮播与定时通知 | fcl reload announcement |
| [`Velocity · plugins/fancraft/servers.yml`](#proxy) | Velocity 服务器目录 | 在 Velocity 控制台执行 fclnet check，再按提示重启或 fclnet reload |
| [`extensions/FCL-GSit/config.yml`](#gsit) | GSit 坐姿与叠坐 | 重启大厅 |
| [`extensions/FCL-IP2Region/config.yml`](#ip2region) | IP2Region 归属地 | 改 YAML 后重启。只换 XDB 可用 fcl reload |
| [`SDK · sdk/template/src/main/resources/fclextension.yml`](#descriptor) | 扩展描述文件 | 重新编译扩展并停服替换 JAR |
| [`extensions/WelcomeStats/config.yml`](#sample) | WelcomeStats 示例扩展 | 安装并启用示例后修改，重启大厅 |
| [`extensions/Greeter/config.yml`](#greeter) | Greeter 旧接口示例 | 安装后修改，重启大厅 |

<a id="base"></a>

## 大厅身份和人数

`config.yml`　·　[操作教程](basics.md)　·　[返回目录](#files)

想让大厅同时容纳 30 人，只改 max-players，别改服务端口。

**生效方式**　重启

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `server-id` | `lobby` | 本实例在群组内的名字。1～32 位小写字母、数字或连字符，首位是字母。同机多大厅各用不同名字，和代理目录、FCL_NODE_ID 对齐。 |
| `max-players` | `50` | 单个大厅人数上限，填 1～50 的整数。它与代理总人数及每个子服上限分别计算。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# 大厅标识。小写英文开头，最多 32 个字母、数字或连字符。默认 lobby，重启生效。
server-id: lobby
# 并发上限。整数 1～50，默认 50，重启生效。
max-players: 50
```

</details>

<a id="network"></a>

## 连接端口

`configs/network.yml`　·　[操作教程](velocity.md)　·　[返回目录](#files)

端口被占用时可改为 25576，再同步修改客户端测试地址和代理后端地址。

**生效方式**　重启

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `port` | `25566` | 只监听本机 127.0.0.1，范围 1024～65535。公网入口是 Velocity 的游戏端口，代理控制通道另有端口。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# 本阶段仅限同机部署，固定监听 127.0.0.1。整数 1024～65535，默认 25566，重启生效。
port: 25566
```

</details>

<a id="performance"></a>

## 玩家能看多远

`configs/performance.yml`　·　[操作教程](performance.md)　·　[返回目录](#files)

先用默认值进入大厅。建筑看不全先增加区块视距，NPC 太晚出现再检查实体视距和 NPC 自身距离。

**生效方式**　重启

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `chunk-view-distance` | `3` | 以区块为单位，2～10。调大会增加同时载入的建筑和网络流量。 |
| `entity-view-distance` | `2` | 以区块为单位，1～10。影响 NPC、玩家和显示实体的可见范围。不会改变右键点击距离。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# 加载区块半径，整数 2～10。默认 3，重启生效。
chunk-view-distance: 3
# 实体可视半径（区块），整数 1～10。默认 2，重启生效。
entity-view-distance: 2
```

</details>

<a id="messages"></a>

## 欢迎语和系统提示

`configs/messages.yml`　·　[操作教程](basics.md)　·　[返回目录](#files)

每条消息 1～256 个字符。新玩家本人看到的欢迎语与其他玩家看到的入厅广播分开配置。

**生效方式**　fcl reload messages

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `welcome` | `中文欢迎语` | 可写「你好，{name}！这是第 {visits} 次见面。」默认入厅动作通过 %welcome% 使用它。保留两个大括号变量。 |
| `denied` | `无权操作提示` | 用于权限不足时的通用反馈。修改文字不会授予权限。 |
| `maintenance` | `维护提示` | 维护期间拒绝连接时的说明。是否维护由控制台 fcl maintenance on 或 off 控制。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# 纯文本 1～256 字符，可用 {name}、{visits}，控制台 fcl reload 生效。
welcome: "欢迎 {name}，这是你第 {visits} 次进入大厅。"
denied: "你没有执行此操作的权限。"
maintenance: "大厅正在维护，请稍后重试。"
```

</details>

<a id="logger"></a>

## 日志详细程度

`configs/logger.yml`　·　[操作教程](operations.md)　·　[返回目录](#files)

需要定位故障时改为 DEBUG，问题重现后恢复 INFO。

**生效方式**　fcl reload logger

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `level` | `INFO` | 可选 TRACE、DEBUG、INFO、WARN、ERROR，越靠后内容越少。日志在运行目录 logs/。分享前检查玩家身份、地址等信息。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# 全局日志级别 TRACE、DEBUG、INFO、WARN、ERROR，默认 INFO，控制台 fcl reload 生效。
level: INFO
```

</details>

<a id="modules"></a>

## 可选模块

`configs/modules.yml`　·　[操作教程](operations.md)　·　[返回目录](#files)

只关欢迎功能可改 welcome 为 false。要关闭监测则同时关闭依赖它的 status。

**生效方式**　重启

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `welcome` | `true` | 是否启用入厅欢迎模块。只想改欢迎内容时保留开启。 |
| `monitor` | `true` | 是否采集刻耗时、TPS 和压力状态。关闭后不能用滚动读数判断性能。 |
| `status` | `true` | 是否启用状态查询模块。依赖 monitor。 |
| `failure-limit` | `3` | 模块失败阈值，整数 1～100。反复报错时先查日志和扩展配置。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# 以下均为布尔值，重启生效。运行中可用 fcl module enable/disable 临时覆盖。
# 默认开启欢迎消息，读取入厅次数。
welcome: true
# 默认开启统计。关闭后诊断不再提供 tick 样本。
monitor: true
# 默认开启管理员状态命令，依赖 monitor。
status: true
# 可选模块事件连续失败的熔断阈值，1～100，默认 3，重启生效。
failure-limit: 3
```

</details>

<a id="security"></a>

## 转发、指令冷却和扩展信任

`configs/security.yml`　·　[操作教程](extensions.md)　·　[返回目录](#files)

本文件版本是 2。正式服从进程环境读取转发密钥。不要把密钥写进 YAML。

**生效方式**　修改密钥变量名或信任名单后重启。仅改冷却用 fcl reload security

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `secret-env` | `FCL_FORWARDING_SECRET` | 保存密钥的环境变量名。变量的值和 Velocity 使用的转发密钥一致。它和桥的节点令牌是两项独立设置。 |
| `command-cooldown-ms` | `150` | 同一玩家两条指令间的最短毫秒数，0～60000。0 关闭全局间隔，各命令仍可有单独冷却。 |
| `trusted-extensions` | `[]` | 可信第三方扩展的名称列表，取自 fclextension.yml 的 name，如 [WelcomeStats]。仅加入已审查的代码。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 2
# Velocity 转发密钥的环境变量名称。请勿在本文件写入密钥本身。重启生效。
secret-env: FCL_FORWARDING_SECRET
# 玩家命令全局冷却毫秒数，0～60000，热重载。
command-cooldown-ms: 150
# 允许加载的第三方扩展名，最多 16 个，重启生效。只允许已审核的 JAR。
trusted-extensions: []
```

</details>

<a id="storage"></a>

## 玩家数据和停服保存

`configs/storage.yml`　·　[操作教程](operations.md)　·　[返回目录](#files)

SQLite 随核心提供，无需另装数据库。维护前使用 fcl db backup 并校验备份。

**生效方式**　重启

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `queue-size` | `512` | 等待处理的存储任务上限，128～8192。队列持续积压时先排查磁盘和写入量。 |
| `checkpoint-seconds` | `30` | 定期保存在线时长等数据的间隔，5～600 秒。间隔越短，写入越频繁。 |
| `shutdown-seconds` | `15` | 正常停服等待存储收尾的时间，5～120 秒。面板强制结束超时应留出足够时间。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# SQLite 单写队列容量，整数 128～8192。默认 512，重启生效。
queue-size: 512
# 在线时长增量落盘间隔，整秒 5～600。默认 30，重启生效。
checkpoint-seconds: 30
# 停服排空等待上限，整秒 5～120。默认 15，重启生效。
shutdown-seconds: 15
```

</details>

<a id="permissions"></a>

## 管理员、权限组和称号

`configs/permissions.yml`　·　[操作教程](players.md)　·　[返回目录](#files)

初始没有管理员。正式服用代理认证后的 UUID。本机模式忽略管理员和 UUID 成员授权，用默认组测试。

**生效方式**　fcl reload permissions

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `administrators` | `[]` | 管理员 UUID 字符串列表，拥有全部节点。不填昵称，不使用离线测试 UUID。 |
| `default-permissions` | `[]` | 所有玩家获得的精确权限节点。如 [example.stats]。不要放管理节点。 |
| `default-groups` | `可选` | 所有玩家自动加入的组，例如 [member]。组名须预先定义。 |
| `groups` | `可选` | 用组名建立条目。allow 和 deny 列出允许或拒绝的节点，拒绝优先。inherits 继承组，weight 决定主组，prefix 和 suffix 装饰名字。proxy 允许代理同步此组。 |
| `members` | `可选` | 以带引号的 UUID 为键，值为所属组列表。适合固定成员。 |
| `titles` | `可选` | 用称号 ID 作键，text 是显示文字，permission 控制选择权。用 /badge 称号ID 选择。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# 管理员 UUID 字符串列表。默认空，例 ["00000000-0000-0000-0000-000000000001"]。
# 控制台 fcl reload 可重载。本机离线测试模式不授予管理员权限。
administrators: []
# 默认精确授权的节点列表，例 ["fcl.status"]。不支持通配符。可重载。
default-permissions: []
# 可选字段 groups、default-groups、members 和 titles 见 docs/32-玩家管理与权限.md。
```

</details>

<a id="world"></a>

## 地图和出生点

`modules/world/config.yml`　·　[操作教程](world.md)　·　[返回目录](#files)

示例坐标用于默认平台。换地图先在建筑服记下安全落脚点，同时移动 NPC 和全息牌。

**生效方式**　重启。更换地图先执行 --world-check

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `source` | `generated` | 自动生成平台。导入自己的建筑时填 worlds 下的目录名，如 summer，对应 worlds/summer/region/。不要填绝对路径。 |
| `spawn` | `[8.5,65,8.5,0,0]` | 依次是 X、Y、Z、水平朝向和俯仰角。可只写前三项。脚下要有安全实心方块，身体和头部要留空。 |
| `alternatives` | `可选` | 最多 16 组备用坐标，入厅如何选择由 travel 的 arrival 决定。 |
| `radius` | `56` | 大厅水平边界半径，4～1000000 格，围绕出生点。确保场景元素在界内。 |
| `min-y / max-y` | `0 / 140` | 活动区高度下限和上限，分别为 -64～317、-62～319，必须为出生点留出空间。 |
| `rescue-y` | `36` | 掉落救援高度，-64～317。应低于正常活动区，玩家跌至该高度或更低时会被救回。 |
| `warmup` | `1` | 以出生区块为中心常驻的预加载半径，0～4 区块。1 对应 3×3 共 9 个区块。 |
| `idle-seconds` | `15` | 空闲区块等待卸载的时间，5～600 秒。固定场景区块可能仍会保留。 |
| `time` | `6000` | 初始世界时刻 0～23999，6000 为正午。另见 time 模块的运行方式。 |
| `decoration-limit` | `0` | 允许导入的装饰实体数上限，0～512。0 不导入。只支持文档列出的装饰类型。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# generated 创建石英广场，其他名称对应 worlds/<名称>/region。世界和场景重启生效。
source: generated
# 固定出生点为 x,y,z,yaw,pitch。可选 alternatives 为额外安全随机出生点列表。
spawn: [8.5, 65, 8.5, 0, 0]
# alternatives: [[10.5, 65, 8.5], [6.5, 65, 8.5]]
# 相对出生点的正方形活动半径，4～1000000 格。触及救援高度或越界返回固定点。
radius: 56
min-y: 0
max-y: 140
rescue-y: 36
# 核心预热半径 0～4 区块，外围无观察者 5～600 秒后回收。
warmup: 1
idle-seconds: 15
# 固定游戏时间，0～23999 刻。
time: 6000
# 0 关闭。配置 1～512 时从同一世界 entities/ 读取静态装饰。
decoration-limit: 0
```

</details>

<a id="protection"></a>

## 进厅状态和保护

`modules/protection/config.yml`　·　[操作教程](world.md)　·　[返回目录](#files)

保留冒险模式作日常大厅。修改游戏模式不会自动恢复生存玩法或获得建筑权限。

**生效方式**　重启

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `game-mode` | `ADVENTURE` | 可选 ADVENTURE、SURVIVAL、CREATIVE、SPECTATOR。使用大写名称。 |
| `allow-flight` | `false` | 是否允许飞行。飞行速度由 movement 管理。 |
| `collision` | `false` | 是否启用玩家碰撞。出生点拥挤时通常关闭。 |
| `health / food / level` | `20 / 20 / 0` | 生命值 1～20、饥饿值 0～20、经验等级 0～10000。 |
| `extinguish` | `true` | 进厅时是否清除着火状态。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# 可选 ADVENTURE / SURVIVAL / CREATIVE / SPECTATOR。方块和物品保护独立生效。
game-mode: ADVENTURE
# 默认关闭全员飞行和玩家互撞，重启生效。
allow-flight: false
collision: false
# 入厅状态
health: 20
food: 20
level: 0
extinguish: true
```

</details>

<a id="visibility"></a>

## 默认能看见谁

`modules/visibility/config.yml`　·　[操作教程](players.md)　·　[返回目录](#files)

默认值用于没有个人选择的玩家。已保存的显隐偏好可能优先。

**生效方式**　重启

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `default` | `all` | all 显示可见的其他玩家，hidden 隐藏其他玩家，admins 仅显示管理员名单中的玩家。admins 在本机模式下不识别管理员。Tab 是否同步隐藏另看 follow-visibility。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# 首次默认可见范围 all、hidden 或 admins，重启生效。玩家切换结果按 UUID 保存。
default: all
```

</details>

<a id="time"></a>

## 时间和天气

`modules/time/config.yml`　·　[操作教程](world.md)　·　[返回目录](#files)

常亮大厅用 fixed。要跟现实同步改 real 并确认时区。

**生效方式**　fcl reload changed

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `mode` | `fixed` | fixed 固定在世界时间，real 跟随现实，vanilla 按游戏自然流逝，cycle 自定义一昼夜长度。 |
| `timezone` | `Asia/Shanghai` | Java 时区名，用于现实时间和天气排程。公告和文本变量各有自己的时区。 |
| `offset-ticks` | `0` | 时间偏移，-24000～24000 个游戏刻，24000 为一昼夜。 |
| `cycle-seconds` | `1200` | cycle 模式一昼夜的现实秒数，10～86400。其他模式也保留此键。 |
| `weather` | `clear` | clear 晴、rain 雨、thunder 雷雨。 |
| `weather-schedule` | `可选` | 按时刻列出 at 和 weather，例如 [{at: "18:00", weather: rain}]。跨午夜沿用最近一次设定。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# fixed 采用 world.time，real 跟随当地时间，vanilla 为原版速度，cycle 自定义周期。
mode: fixed
timezone: Asia/Shanghai
offset-ticks: 0
cycle-seconds: 1200
weather: clear
# 按 timezone 每天重复，跨午夜继承前一时段
# weather-schedule:
#   - {at: "06:00", weather: clear}
#   - {at: "21:00", weather: rain}
```

</details>

<a id="engine"></a>

## 共用动作、条件与变量

`modules/shared/engine.yml`　·　[操作教程](interactions.md)　·　[返回目录](#files)

先看入厅动作。想让玩家进厅时收到第二条消息，在 fcl:action/join 现有列表末尾另加一行消息即可。

**生效方式**　fcl reload changed

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `timezone` | `Asia/Shanghai` | 决定时间、日期类变量使用的时区。例如 %date_yyyy-MM-dd%。不控制世界昼夜或定时公告。 |
| `actions` | `动作表` | 动作 ID 是键。值可以是顺序执行的列表，也可以含 permission 和 steps。入厅使用 fcl:action/join。示例 demo 需要 fcl.demo。 |
| `conditions` | `条件表` | 写可复用的判断。示例 eligible 检查背包中的指南针数量。then 是满足时执行的动作，else 是不满足时执行的动作。 |
| `items` | `物品表` | 示例 base 定义材料与名称，compass 用 extends 继承它。不要与其他共享文件使用相同 ID。 |
| `derived` | `可选` | 以名字保存计算表达式，文本中用 %calc_名字% 读取。复杂条件可先在测试服验证。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# 时区使用 Java ZoneId。仅在变更配置并成功执行 fcl reload 后生效。
timezone: Asia/Shanghai
# 默认入厅沿用 configs/messages.yml 的纯文本。演示需同时授予 fcl.demo 和 fcl.action.give。
actions:
  fcl:action/join:
    - "message:%welcome%"
  fcl:action/demo:
    permission: fcl.demo
    steps:
      - {type: cooldown, key: demo, duration: 2s}
      - type: condition
        condition: fcl:condition/eligible
        then:
          - "give:fcl:item/compass"
          - "message:<green>已发放指南针，右键查看大厅状态。"
        else:
          - "message:<gray>你已经有指南针了。"
  fcl:action/inspect:
    permission: fcl.demo
    steps:
      - {type: cooldown, key: inspect, duration: 1s}
      - count
      - {type: add, key: player.inspections, value: 1}
      - "sound:UI_BUTTON_CLICK"
      - "particle:happy_villager"
      - "bossbar:<aqua>欢迎 %player_name%"
      - "delay:2t"
      - "call:fcl:action/summary"
  fcl:action/summary:
    - type: actionbar
      text: "<gold>大厅 %server_online%/%server_max% <gray>· 已查看 %var_player_inspections% 次"
conditions:
  fcl:condition/eligible: {type: inventory, item: "fcl:item/compass", op: eq, value: 0}
items:
  fcl:item/base:
    material: COMPASS
    glow: true
    name: "<aqua>大厅指南针"
  fcl:item/compass:
    extends: fcl:item/base
    lore:
      - "<gray>属于 %player_name%"
      - "<yellow>右键查看大厅状态"
    use: fcl:action/inspect
```

</details>

<a id="lobby"></a>

## 共用菜单动作和物品

`modules/shared/lobby.yml`　·　[操作教程](interactions.md)　·　[返回目录](#files)

修改向导点开后的内容要改菜单。修改指南针的名字或右键动作则改本文件。

**生效方式**　fcl reload changed

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `actions` | `内置动作引用` | main、servers 打开菜单，home 回出生点，visibility 切换显隐，close、back 关闭或返回。survival 和 fabric 的 connect 目标必须与代理登记一致，last 表示上次成功到达的子服。 |
| `items` | `默认大厅物品` | 每个 fcl:item/名字 定义一个物品。material 指材料，name 是显示名，lore 是说明行列表。显示的 %server_节点_status% 也需要改成真实节点。 |
| `use / shift-right` | `见物品` | 右键、潜行右键触发的动作 ID。快捷栏引用此物品。菜单图标可另配 click。 |
| `glow / head / dye` | `可选` | 发光、人头资料、染色。更多物品样式见物品教程，注意材料类型必须支持相应效果。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# 独立于 0.3 的 engine.yml，不覆盖已有欢迎配置。
actions:
  fcl:action/main: ["open-menu:fcl:menu/main"]
  fcl:action/servers: ["open-menu:fcl:menu/servers"]
  fcl:action/home: ["spawn"]
  fcl:action/visibility: ["visibility"]
  fcl:action/close: ["close-menu"]
  fcl:action/back: ["menu-back"]
  fcl:action/offline: ["message:<yellow>跨服服务尚未接入，请稍后再试。"]
  fcl:action/survival: ["connect:survival"]
  fcl:action/fabric: ["connect:fabric"]
  fcl:action/last: ["connect:last"]
items:
  fcl:item/navigator:
    material: COMPASS
    name: "<gold>大厅菜单 <gray>· 右键"
    lore: ["<gray>欢迎，%player_name%"]
    use: fcl:action/main
    # 可增设 left、shift-left 和 shift-right，未指定的潜行点击继承普通点击。
    shift-right: fcl:action/servers
  fcl:item/servers:
    material: GRASS_BLOCK
    name: "<green>选择子服"
    lore: ["<gray>当前大厅 %server_online%/%server_max% · 全网 %network_online%"]
  fcl:item/visibility:
    material: ENDER_EYE
    name: "<aqua>玩家显隐"
    lore: ["<gray>当前 %visibility%", "<yellow>点击切换"]
    use: fcl:action/visibility
  fcl:item/home:
    material: NETHER_STAR
    name: "<gold>返回出生点"
    use: fcl:action/home
  fcl:item/survival:
    material: GRASS_BLOCK
    name: "<green>生存服 · %server_survival_status%"
    lore: ["<gray>在线 %server_survival_online%/%server_survival_max% · 剩余 %server_survival_slots%", "<aqua>TPS %server_survival_tps%"]
  fcl:item/fabric:
    material: REDSTONE
    name: "<gold>模组服 · %server_fabric_status%"
    lore: ["<gray>在线 %server_fabric_online%/%server_fabric_max% · 剩余 %server_fabric_slots%", "<aqua>TPS %server_fabric_tps%"]
  fcl:item/last:
    material: CLOCK
    name: "<yellow>上次进入 · %last_server%"
  fcl:item/back: {material: ARROW, name: "<yellow>返回"}
  fcl:item/close: {material: BARRIER, name: "<red>关闭"}
```

</details>

<a id="npc"></a>

## 可点击的向导

`modules/npc/config.yml`　·　[操作教程](interactions.md)　·　[返回目录](#files)

默认平台有两个 NPC。将 guide 的 right 改为 fcl:action/servers，就能右键直接开选服菜单。

**生效方式**　fcl reload changed

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `npcs` | `guide 和 travel` | 按 fcl:npc/名字 建表，最多 128 个。每个 NPC 至少要有 type、name、position、distance 和 cooldown。 |
| `type / name` | `示例为 mannequin 和 villager` | 人形、村民，还支持 armor_stand、allay、cat、interaction、item_display、block_display、text_display。名字可上色但不支持动态变量。 |
| `position` | `三或五个数` | 与世界出生点相同的坐标格式。实图要换成自己的坐标，不能越过边界。 |
| `distance / cooldown` | `5 或 4 格，350ms` | 点击距离大于 0 且不超过 8 格。cooldown 限制重复点击，global-cooldown 可让玩家共享冷却。 |
| `click / left / right / shift-left / shift-right` | `动作 ID` | 依次是通用、左键、右键、潜行左键、潜行右键。引用已存在的 fcl:action/名字。 |
| `look / range` | `off / 6` | off 不跟随，nearest 朝最近玩家，viewer 分别朝向每位观察者。range 为 1～24 格的行为范围。 |
| `skin / equipment / poses` | `可选` | 仅人形支持皮肤与姿势。装备也可用于盔甲架。姿势可选 stand、sneak、sit、sleep、wave。 |
| `route / speed / interval` | `无 / 1.5 / 2s` | 巡逻路径另加最多 15 个坐标，距原点水平不超过 32 格、垂直不超过 16 格。速度 0.1～6，行为间隔 250ms～1h。 |
| `permission / held / chance` | `可选` | 按权限、手持物品和概率限制交互。chance 为 0～1，1 表示每次都通过。 |
| `enter / leave / first / gaze / stay / touch` | `可选` | 进入、离开、首次进入、注视、停留、触碰范围时执行动作。persistent-first 记录已触发的首次事件。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# 原生静态实体。距离为格，冷却用 ms 或 s。可绑定 left、right、shift-left、shift-right、click。
npcs:
  fcl:npc/guide:
    type: mannequin
    # 可选 skin: {name: "玩家名"}，或 uuid，或配对的 textures 和 signature。
    name: "<gold>大厅向导"
    position: [8.5, 65, 11.5, 180, 0]
    distance: 5
    cooldown: 350ms
    right: fcl:action/main
    left: fcl:action/main
  fcl:npc/travel:
    type: villager
    name: "<aqua>旅行商人"
    position: [12.5, 65, 9.5, 90, 0]
    distance: 4
    cooldown: 350ms
    click: fcl:action/servers
```

</details>

<a id="menu"></a>

## 箱子菜单和选服页

`modules/menu/config.yml`　·　[操作教程](interactions.md)　·　[返回目录](#files)

先改主菜单 title，保存检查后在游戏输入 /menu。想改选服目标要去共享动作文件修改 connect。

**生效方式**　fcl reload changed

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `main` | `fcl:menu/main` | 输入 /menu 时打开的菜单 ID，必须在 menus 中存在。 |
| `menus` | `菜单表` | 每个 fcl:menu/名字 下配置一页。title 为窗口标题，permission 可限制打开权限。 |
| `type / rows` | `chest / 示例 3` | chest 每排 9 格，rows 为 1～6。hopper 有 5 格，dispenser 有 9 格。输入类还支持 anvil、sign、book、dialog。 |
| `timeout-seconds` | `60` | 窗口超时秒数，5～600。 |
| `layout / icons` | `字符布局` | 每个空格占一格。每行长度要等于窗口宽度，非空字符必须有同名图标。保留两侧引号和空格。 |
| `slots` | `格子表` | 也可直接指定位置，从 "0" 开始。默认选服页为漏斗，最右边是 "4"。 |
| `item / click` | `资源 ID` | 图标引用共享物品，点击引用共享动作。只改物品外观不会改变选服目标。 |
| `pages / fill / condition` | `可选` | 分页、填充空位和条件显示。输入菜单不要和容器布局混用。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# 主菜单通过 /menu、NPC、快捷栏打开。可用 fcl reload 重载。
main: fcl:menu/main
menus:
  fcl:menu/main:
    title: "<dark_aqua>FanCraft <dark_gray>· 大厅菜单"
    rows: 3
    timeout-seconds: 60
    layout:
      - "         "
      - "  S V H  "
      - "    X    "
    icons:
      S: {item: fcl:item/servers, click: fcl:action/servers}
      V: {item: fcl:item/visibility, click: fcl:action/visibility}
      H: {item: fcl:item/home, click: fcl:action/home}
      X: {item: fcl:item/close, click: fcl:action/close}
  fcl:menu/servers:
    title: "<dark_aqua>选择子服"
    type: hopper
    slots:
      "0": {item: fcl:item/back, click: fcl:action/back}
      "1": {item: fcl:item/last, click: fcl:action/last}
      "2": {item: fcl:item/survival, click: fcl:action/survival}
      "3": {item: fcl:item/fabric, click: fcl:action/fabric}
      "4": {item: fcl:item/close, click: fcl:action/close}
```

</details>

<a id="hotbar"></a>

## 底部九格快捷栏

`modules/hotbar/config.yml`　·　[操作教程](interactions.md)　·　[返回目录](#files)

把指南针移到第二格，要把 slots 的键从 1 移到 2。想让玩家进厅时拿着它，再改 selected。

**生效方式**　fcl reload changed

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `selected` | `1` | 玩家进厅选中哪一格，填 1～9 的整数。 |
| `slots` | `1、5、9` | 键写带引号的数字 "1"～"9"，值为共享物品 ID。默认是指南针、显隐和回城。这里与从 0 开始的菜单不同。 |
| `profiles` | `可选` | 最多 16 套条件方案。每套必须写 condition，按需配置独立的 slots。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# 槽位 1～9 或 offhand，带引号。默认选中 1。仅绑定的物品会按当前模板补发。
selected: 1
slots:
  "1": fcl:item/navigator
  "5": fcl:item/visibility
  "9": fcl:item/home
```

</details>

<a id="command"></a>

## 自定义玩家指令

`modules/command/config.yml`　·　[操作教程](travel.md)　·　[返回目录](#files)

玩家输入 /hub 会执行回城动作。想增加短命令可在 aliases 列表中追加未被占用的名称。

**生效方式**　fcl reload changed

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `routes` | `两条命令` | 列表中一项注册一条命令。不要覆盖已有指令、别名或扩展指令。 |
| `name / aliases` | `hub、servers 等` | 名称和别名都不带斜杠，aliases 为列表。游戏里输入时加斜杠。 |
| `action` | `动作 ID` | 默认 hub 调用 home，servers 调用 servers。先定义共享动作再引用。 |
| `cooldown-ms / delay-ms` | `见各项` | 同一命令的冷却和执行前等待，0～60000 毫秒。0 表示无该项等待，全局指令冷却仍适用。 |
| `cancel-on-move / hidden` | `默认 false` | 前者控制移动时取消延迟执行，后者控制隐藏命令。权限仍要用 permission 控制。 |
| `permission / condition` | `可选` | 需要的权限节点及额外执行条件。 |
| `argument / subcommands` | `可选` | 参数支持 string、number、player。子命令按名字绑定动作，最多 32 个。两者不能同时配置。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
routes:
  - name: hub
    aliases: [lobby]
    action: fcl:action/home
    cooldown-ms: 1500
    delay-ms: 1000
    cancel-on-move: true
  - name: servers
    aliases: [listservers]
    action: fcl:action/servers
    cooldown-ms: 500
    delay-ms: 0
```

</details>

<a id="hologram"></a>

## 空中悬浮文字

`modules/hologram/config.yml`　·　[操作教程](display.md)　·　[返回目录](#files)

想显示个人名字或排名先开 personal，再在 lines 里写相应变量。

**生效方式**　fcl reload hologram

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `holograms` | `一块欢迎牌` | 以 fcl:hologram/名字 作键，最多 128 块。position 是第一行的位置。follow 可绑定现有 NPC。 |
| `lines / pages` | `默认三行` | 普通文字一行一个字符串。多页用 pages，每页含 lines，最多 16 页，同一行的展示类型要一致。 |
| `personal / condition` | `false / 无` | 默认共享内容。个人变量、排行或物品用 personal: true。condition 决定哪些玩家能看到。 |
| `text / frames / refresh` | `静态或多帧` | 一行可写 text，动画则用 frames 列表，refresh 指刷新周期，100ms～1h。整牌默认 1s。 |
| `distance / spacing / scale` | `64 / 0.29 / 1` | 最大可见距离 1～128 格，行距 0.1～3，缩放 0.1～5。实际追踪范围也受实体视距限制。 |
| `background / opacity / width` | `#40000000 / 255 / 200` | 背景颜色按 #AARRGGBB 填并加引号。文字不透明度 0～255，行宽 1～2048。 |
| `facing / align` | `center / center` | 朝向可选 center、horizontal、vertical、fixed。对齐可选 left、center、right。 |
| `shadow / see-through` | `false / false` | 分别开启阴影或透视显示。rotate 设置多页轮换周期。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# 位置是第一行中心。默认每秒刷新公共数据，个人变量与排行榜需开启 personal。详见 docs/31-展示系统.md。
holograms:
  fcl:hologram/welcome:
    position: [8.5, 68.4, 11.5]
    lines:
      - "<gradient:#fbc77e:#f6efff><bold>FanCraft</bold></gradient>"
      - "<white>大厅在线 <aqua>%server_online%<gray> / %server_max%"
      - "<yellow>点击向导打开菜单"
```

</details>

<a id="scoreboard"></a>

## 屏幕右侧计分板

`modules/scoreboard/config.yml`　·　[操作教程](display.md)　·　[返回目录](#files)

默认每两秒更新。想关掉全服计分板，把 enabled 改为 false。只关自己可用 /scoreboard。

**生效方式**　fcl reload scoreboard

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `enabled` | `true` | 是否向玩家提供计分板。个人偏好和条件仍会控制可见性。 |
| `interval-seconds / refresh` | `2 秒` | 前者是 1～300 的整数，后者为 100ms～1h 的时长字符串，二选一。 |
| `titles` | `标题列表` | 一个标题常驻，多个轮播。写一个时仍使用列表。 |
| `lines` | `示例十行` | 最多 15 行。留白写带引号的空格。每行可写 text、right、condition、refresh，或用 frames 轮播。 |
| `show-numbers` | `false` | 显示默认的行号。自定义右侧文本用行内的 right。 |
| `profiles / rotate` | `可选` | 不同条件选择不同版面，rotate 指定自动轮换间隔。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
enabled: true
interval-seconds: 2
show-numbers: false
titles: ["<gold><bold>FanCraft <white>大厅", "<yellow><bold>FanCraft <white>大厅"]
lines:
  - "<gray>%date_yyyy-MM-dd%"
  - " "
  - "<white>%player_name%"
  - "<gray>到访 <aqua>%player_visits% 次"
  - "<gray>延迟 <green>%player_ping% ms"
  - "  "
  - "<gray>大厅 <aqua>%server_online% / %server_max%"
  - "<gray>全网 <aqua>%network_online%"
  - "   "
  - "<yellow>/menu <gray>选择子服"
```

</details>

<a id="tablist"></a>

## 按 Tab 看到的玩家列表

`modules/tablist/config.yml`　·　[操作教程](display.md)　·　[返回目录](#files)

改本人看到的页眉用 headers。改别人看到的玩家名用 name，注意不要公开敏感信息。

**生效方式**　fcl reload tablist

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `enabled` | `true` | 是否启用自定义列表。 |
| `interval-seconds / refresh` | `2 秒` | 更新时间，整数秒与时长写法二选一。name-refresh 可单设名称刷新间隔。 |
| `follow-visibility / show-self` | `true / true` | 是否跟随显隐偏好隐藏其他玩家，是否显示自己。 |
| `headers / footers` | `各一组` | 页眉和页脚内容列表，按查看者替换变量。 |
| `name / show-hat` | `名称模板 / true` | name 按被显示的玩家替换变量，show-hat 控制帽子图层。 |
| `groups / sort` | `可选` | 按顺序匹配第一组，用 prefix、suffix 加前后缀，priority 为排序权重。sort 默认 [-priority, name]，负号表示降序。 |
| `profiles / rotate` | `可选` | 按条件选择页眉、页脚方案并按周期轮换。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
enabled: true
interval-seconds: 2
follow-visibility: true
show-self: true
headers: ["<gold><bold>FanCraft</bold> <white>· 主大厅"]
footers: ["<gray>大厅 <aqua>%server_online%/%server_max% <dark_gray>│ <gray>全网 <aqua>%network_online%"]
name: "<white>%player_prefix%%player_title%%player_name%%player_suffix% <gray>· %player_ping%ms"
```

</details>

<a id="travel"></a>

## 回城、传送点和交互总开关

`modules/travel/config.yml`　·　[操作教程](travel.md)　·　[返回目录](#files)

空的 warps 表示还没有自定义传送点。出生点在 world，回城和上次位置的选择在这里。

**生效方式**　fcl reload changed

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `arrival` | `{mode: legacy}` | legacy 使用原有出生选择。fixed 固定，random 随机，weighted 按 weights 权重，radius 在范围内选点，last 使用上次安全位置。 |
| `arrival.first / returns` | `可选` | first 指定首次进厅传送点。returns 把来源服务器映射到传送点。目标须先在 warps 中定义。 |
| `arrival.radius / weights` | `6 / 可选` | 半径 1～64。加权模式每个传送点的整数权重为 1～1000，权重越大越常出现。 |
| `boundary` | `spawn` | 越界时 spawn 回到出生点，stop 阻止继续越界。掉落救援高度另见 world。 |
| `cooldown / back` | `1s / true` | 传送冷却 250ms～5m。back 控制返回上一地点的能力。 |
| `warps` | `{}` | 命名传送点，最多 128 个。每项用 position 写坐标，permission 可限制使用。配置后用 /warps 检查。 |
| `interactions` | `六项均 true` | items 物品、npc 向导、players 玩家交互、blocks 方块、pose 姿态、jump 跳跃。某个操作失效时同时检查区域覆盖和扩展开关。 |
| `bossbar` | `可选` | 顶部提示条。frames 设置文字，color 设置颜色，interval 控制动画间隔。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# legacy 沿用 world 备选出生点。其他模式和玩家条件见 wiki/travel.md
arrival: {mode: legacy}
boundary: spawn
cooldown: 1s
back: true
warps: {}
interactions: {items: true, npc: true, players: true, blocks: true, pose: true, jump: true}
```

</details>

<a id="region"></a>

## 区域、限制和传送门

`modules/region/config.yml`　·　[操作教程](travel.md)　·　[返回目录](#files)

先从不含出生点的小区域开始。想让玩家走进门去子服，先完成 Velocity 的服务器登记。

**生效方式**　fcl reload changed

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `regions` | `{}` | 以区域名作键。空表表示没有局部规则。重叠时用 priority 区分优先级。 |
| `type / min / max` | `可选` | 长方体用 min 和 max 写两个对角的 [X,Y,Z]。圆柱体用 type: cylinder，另填 center、radius、height。 |
| `enter / leave` | `可选` | 进入和离开时执行的共享动作 ID。站在区域中间不会每刻重复进入。 |
| `flight / jump / pose` | `可选` | 局部飞行、跳跃和姿态规则。未指定时沿用全局设置。 |
| `portal` | `可选` | type 表示目的地类型，target 指向已有的传送点、子服、组或动作。可加 confirm 要求确认，countdown 设置倒计时。 |
| `bossbar` | `可选` | 区域内的顶部提示条。可写 frames 和 color，向玩家解释将要传送到哪里。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# 空映射关闭所有区域与传送门。
regions: {}
```

</details>

<a id="movement"></a>

## 步速、飞行、二段跳与跳板

`modules/movement/config.yml`　·　[操作教程](travel.md)　·　[返回目录](#files)

只想启用二段跳时把 double-jump 下的 enabled 改为 true。先在空旷处测试，避免落点越界。

**生效方式**　fcl reload changed

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `walk-speed / fly-speed` | `0.1 / 0.05` | 步行速度 0.01～0.5，飞行速度 0.01～0.3。只改飞行速度不会开启飞行。 |
| `double-jump.enabled` | `false` | 控制二段跳。还要检查 travel 和当前区域的 jump。 |
| `double-jump.forward / up` | `9 / 9` | 向前和向上的力度，分别允许 0～40 和 1～30。 |
| `double-jump.cooldown` | `1200ms` | 触发间隔，500ms～60s。permission 可指定所需权限。 |
| `pads` | `可选` | 跳板列表。每项写 position，可另设 forward、up、cooldown、permission。默认力度均为 12，间隔 1500ms。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
walk-speed: 0.1
fly-speed: 0.05
# permission: fcl.flight
double-jump: {enabled: false, forward: 9, up: 9, cooldown: 1200ms}
# pads:
#   - {position: [10, 64, 10], forward: 12, up: 14, cooldown: 2s}
```

</details>

<a id="chat"></a>

## 聊天、私聊和防刷屏

`modules/chat/config.yml`　·　[操作教程](messages.md)　·　[返回目录](#files)

两名玩家先在本地测试聊天和私聊。修改群组消息时还需检查代理的 chat-servers。

**生效方式**　fcl reload chat

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `mode` | `local` | local 在大厅处理，off 关闭，proxy 交给代理。先确定哪一端负责，避免重复广播。 |
| `max-length` | `120` | 单条消息长度，1～256。 |
| `cooldown-ms / repeat-ms` | `1500 / 10000` | 相邻消息冷却 0～60000 毫秒，同内容重复限制 0～300000 毫秒。 |
| `format / hover / suggest` | `见下方原文` | 发言格式必须保留 %chat_message%。hover 是悬停文字，suggest 是点名字后填入输入框的建议，末尾留空格便于接着打字。 |
| `burst / window` | `5 / 5s` | 在时间窗口内允许的消息量，1～40 条，窗口 1～60 秒。仍受单条冷却限制。 |
| `direct` | `true` | 启用私聊。个人设置、忽略名单和权限仍可阻止接收。 |
| `channels` | `near、staff` | 附加频道列表。id 是频道名，radius 为范围，permission 为所需节点，format 可覆盖发言格式。global 跨服频道不能限定半径。 |
| `first-join / join / quit` | `可选` | 首次加入、普通加入和退出时发给旁人的提示。本人欢迎语见 messages。 |
| `styles / blocked-words / feedback` | `可选` | 条件聊天样式、过滤词和操作反馈翻译。详细格式见聊天教程。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
# proxy 表示已由代理广播，大厅不再广播。
mode: local
# 取消注释可开启大厅进出提示。fcl.chat.silent 免广播。
# first-join: "<gold>欢迎新玩家 %player_name%"
# join: "<green>+ <white>%player_name%"
# quit: "<red>- <white>%player_name%"
# condition: {type: compare, key: player_visits, op: ge, value: 1}
max-length: 120
cooldown-ms: 1500
repeat-ms: 10000
format: "<dark_gray>[<aqua>大厅<dark_gray>] <yellow>%player_prefix%%player_title%%player_name%%player_suffix% <gray>› <white>%chat_message%"
hover: "<gold>%player_name% <gray>· 到访 %player_visits% 次"
suggest: "/msg %player_name% "
# 可选设置见 wiki/messages.md。频道 global 须同时配置 Velocity。
burst: 5
window: 5s
direct: true
channels:
  - {id: near, radius: 24, format: "<green>[附近] <white>%player_name% <gray>› <white>%chat_message%"}
  - {id: staff, permission: fcl.chat.staff, format: "<gold>[管理] %player_name% › %chat_message%"}
# blocked-words: ["示例过滤词"]
```

</details>

<a id="announcement"></a>

## 公告、轮播与定时通知

`modules/announcement/config.yml`　·　[操作教程](messages.md)　·　[返回目录](#files)

刚安装时先在大厅控制台输入 fcl announce guide。需要自动轮播时在文件顶层加 rotation: [guide, settings]。

**生效方式**　fcl reload announcement

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `locale / timezone` | `zh_cn / Asia/Shanghai` | 翻译回退语言与定时任务时区。玩家可调整自己的语言。 |
| `interval / random` | `5m / false` | 轮播间隔 1 秒～1 天。random 为 true 时随机选择。未配置 rotation 时不会自动轮播。 |
| `messages` | `guide 和 settings` | 每项 id 必须唯一。text 是正文，translations 可按语言提供替代文字，例如 en。type 可选 chat、actionbar、title、bossbar。 |
| `duration / priority` | `3s / 10` | 显示时长 500ms～60s，优先级 0～100。聊天历史不会因时长到期被删除。 |
| `condition / important / action / sound` | `可选` | 接收条件、重要通知、关联动作和声音。重要通知可越过普通公告偏好，请慎用。 |
| `rotation` | `可选` | 轮播使用的消息 ID 列表，不可重复。写在 messages 同级。 |
| `schedule` | `可选` | 定时项目列表，每项写 message 和带引号的 at，如 "20:30"。day 可限定星期，date 可限定日期。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
config-version: 1
locale: zh_cn
timezone: Asia/Shanghai
interval: 5m
random: false
# 去掉下一行注释启用轮播。只配置 messages 不会主动推送。
# rotation: [guide, settings]
messages:
  - id: guide
    text: "<gold>右键指南针或输入 /servers 选择子服。"
    translations: {en: "<gold>Use the compass or /servers to choose a server."}
  - id: settings
    type: actionbar
    duration: 3s
    text: "<aqua>输入 /settings 调整你的大厅偏好。"
    translations: {en: "<aqua>Use /settings to customize your lobby."}
```

</details>

<a id="proxy"></a>

## Velocity 服务器目录

`Velocity · plugins/fancraft/servers.yml`　·　[操作教程](network.md)　·　[返回目录](#files)

先在 velocity.toml 注册游戏地址，再在这里设分组、接入策略和等待服。改完目录后检查选服菜单使用的 ID。

**生效方式**　在 Velocity 控制台执行 fclnet check，再按提示重启或 fclnet reload

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `port` | `25580` | 代理控制通道端口，1024～65535。各节点 FCL_CONTROL_URI 的端口须一致，与玩家连接的游戏端口分开。 |
| `mode` | `MERGE` | MERGE 合并代理发现与本地目录，LOCAL 依照本地清单，DISCOVERY 依照代理发现。游戏地址由代理提供。 |
| `lobby / waiting` | `lobby / []` | 主大厅节点 ID 和等待服顺序列表。没有备用实例就保持空列表。 |
| `wait-seconds / recovery-batch` | `60 / 5` | 等待时限 5～600 秒，每批回送 1～50 人。控制大厅恢复时的集中回流。 |
| `servers` | `survival 和 fabric` | 以代理注册的 ID 作键。name 是展示名，group 指分组，order 是排序值。不同玩法建议分组。 |
| `bridge` | `示例 AUTO` | AUTO 尝试桥并可降级探测，REQUIRED 要求桥就绪。依赖维护或白名单状态时选 REQUIRED。 |
| `routing / groups` | `survival 用 LEAST / {}` | routing 指定各组分配策略。LEAST 优先在线少的节点。groups 可为每个组指定权限节点。 |
| `permission-groups` | `[]` | 允许同步给大厅的组名。还要在大厅权限配置中声明相应代理组。 |
| `chat-servers / chat-filter` | `[] / []` | 可参与跨服消息的节点与代理过滤词。按需开启，另检查大厅 global 频道。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
port: 25580
mode: MERGE
lobby: lobby
waiting: []
wait-seconds: 60
recovery-batch: 5
routing: {survival: LEAST}
groups: {}
servers:
  survival: {name: 生存服, group: survival, order: 1, bridge: AUTO}
  fabric: {name: 模组服, group: survival, order: 2, bridge: AUTO}
# 可选，同步当前大厅玩家的 fcl.group.<组名> 节点，最多 8 个。
permission-groups: []
# 配置参与全局聊天的节点，如 [lobby, survival, fabric]，并在代理授予 fcl.chat.global。
chat-servers: []
chat-filter: []
```

</details>

<a id="gsit"></a>

## GSit 坐姿与叠坐

`extensions/FCL-GSit/config.yml`　·　[操作教程](extensions.md)　·　[返回目录](#files)

第一次只试 /sit，按 Shift 起身。关闭整个功能时停服移出扩展 JAR。

**生效方式**　重启大厅

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `sit / lay / crawl / spin` | `均为 true` | 分别启用 /sit 坐下、/lay 躺下、/crawl 爬行、/spin 旋转。关闭 sit 也会阻止点击方块入座。 |
| `stairs / slabs` | `均为 true` | 允许坐在楼梯或半砖上。座位上方要有空气，不要潜行点击。 |
| `chairs` | `[]` | 自定义座位列表，每项为 [X,Y,Z,高度偏移,水平朝向]。偏移 -1～1，同一方块不能重复。 |
| `empty-hand` | `false` | 设为 true 后必须主手为空才能点击座位。测试时避开有其他右键动作的物品。 |
| `ride` | `true` | 总开关。设为 false 才是全服关闭叠坐。 |
| `policy` | `consent` | consent 要对方确认。direct 和 allow 直接尝试。deny 默认拒绝，玩家仍能用 /ride on 改偏好。 |
| `max-layers` | `3` | 叠坐总层数 2～8，包含底层玩家。 |
| `cooldown-ms / request-seconds` | `600 / 15` | 动作冷却 0～30000 毫秒，骑乘请求有效期 3～60 秒。 |
| `require-permission` | `false` | 开启后要授予对应的 fcl.gsit.动作名，例如 fcl.gsit.sit。具体权限见扩展教程。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
sit: true
lay: true
crawl: true
spin: true
stairs: true
slabs: true
ride: true
# consent 逐次征求同意，allow / deny 按偏好决定，direct 直接骑乘，仍尊重明确拒绝。
policy: consent
max-layers: 3
cooldown-ms: 600
# [x, y, z, 高度偏移, yaw]，按所点击的方块定位。
chairs: []
# 仅在需要按姿态授权、空手点座位时开启
require-permission: false
empty-hand: false
request-seconds: 15
```

</details>

<a id="ip2region"></a>

## IP2Region 归属地

`extensions/FCL-IP2Region/config.yml`　·　[操作教程](extensions.md)　·　[返回目录](#files)

需自行提供合法的 IPv4 XDB 文件，放入同目录并命名为 ip2region_v4.xdb。没有数据库也能开大厅。

**生效方式**　改 YAML 后重启。只换 XDB 可用 fcl reload

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `public-country` | `true` | 是否允许 %player_country% 显示国家。 |
| `public-province` | `true` | 是否允许 %player_province% 显示省份。 |
| `public-city` | `false` | 是否允许 %player_city% 显示城市。建议保持关闭，三个开关彼此独立。 |
| `cache-entries` | `0` | 跨会话内存缓存上限，0 关闭，最多 4096 条。打开后会暂存 IP 与查询结果。 |
| `cache-seconds` | `300` | 缓存有效时间，1～3600 秒。只在开启缓存时有用。管理指令 /ipinfo 另有权限要求。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
# 默认最多公开到省，运营商仅在 /ipinfo 管理查询中显示。
public-city: false
public-country: true
public-province: true
# 缓存仅在内存中，0 关闭
cache-entries: 0
cache-seconds: 300
```

</details>

<a id="descriptor"></a>

## 扩展描述文件

`SDK · sdk/template/src/main/resources/fclextension.yml`　·　[操作教程](sdk.md)　·　[返回目录](#files)

这是开发者放入 JAR 根目录的描述文件。服主调整信任名单时用其中的 name，不要编辑已安装的 JAR。

**生效方式**　重新编译扩展并停服替换 JAR

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `name` | `WelcomeStats` | 扩展名称，与 JAR 文件命名和可信扩展列表匹配。 |
| `version` | `1.0.0` | 示例扩展自身的版本，和大厅版本独立。 |
| `api-version` | `"0.17"` | 扩展接口版本，须作为字符串填写。当前可识别 "0.7" 和 "0.17"。 |
| `main` | `example.WelcomeStats` | 实现 FCLExtension 的入口类，含完整包名。 |
| `dependencies / soft-dependencies` | `[] / [Greeter]` | 强依赖缺失时跳过加载。软依赖存在时优先加载，缺少时示例仍可运行。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
name: WelcomeStats
version: 1.0.0
api-version: "0.17"
main: example.WelcomeStats
dependencies: []
soft-dependencies: [Greeter]
```

</details>

<a id="sample"></a>

## WelcomeStats 示例扩展

`extensions/WelcomeStats/config.yml`　·　[操作教程](sdk.md)　·　[返回目录](#files)

先编译示例并授予 example.stats，再执行 /welcomestats。

**生效方式**　安装并启用示例后修改，重启大厅

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `message` | `本次启动累计进厅次数` | 指令输出的标签，必须是非空字符串，最多 64 个字符。后面由扩展自动追加本次启动以来的进厅次数。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
message: "本次启动累计进厅次数"
```

</details>

<a id="greeter"></a>

## Greeter 旧接口示例

`extensions/Greeter/config.yml`　·　[操作教程](sdk.md)　·　[返回目录](#files)

发布包中的 sdk/example/ 是 API 0.7 的源码示例，默认不安装。新开发建议用 sdk/template/。

**生效方式**　安装后修改，重启大厅

| 字段 | 默认值或示例 | 怎么填 |
| --- | --- | --- |
| `greeting` | `欢迎来到 FanCraft，` | 发给玩家的问候前缀，非空且最多 80 个字符。授予 example.greet 后执行 /greetme，前缀后会自动追加玩家名。 |

<details>
<summary>展开查看完整的默认文件</summary>

```yaml
greeting: "欢迎来到 FanCraft，"
```

</details>
