# FanCraftLobby

**为 Minecraft Java 群组服准备的轻量主大厅。** 玩家在 Velocity 完成登录，进入大厅后可以点击 NPC、右键指南针或输入 `/servers` 选择子服。生存、红石、模组等玩法留在原来的 Paper 或 Fabric 子服。

[开服步骤](#第一次开服) · [配置 Wiki](wiki/README.md) · [区域与传送](wiki/travel.md) · [聊天与公告](wiki/messages.md) · [Velocity 接入](wiki/velocity.md) · [迁移已有大厅](wiki/world.md) · [故障排查](wiki/operations.md)

| 当前版本 | 大厅运行环境 | 直连测试客户端 | 默认监听 | 人数上限 |
| --- | --- | --- | --- | --- |
| 1.0.0 | Java 25 | Java 版 1.21.11 | `127.0.0.1:25566` | 50 人 |

FanCraftLobby 基于 Minestom，是独立运行的服务端。**不要把大厅 JAR 放进 Paper 的 plugins 目录。** 只想先看看效果的话，一份大厅 JAR 就能在本机启动，无需代理、外部数据库或自备地图。

**1.0.0 正式版**　[下载发布包](https://github.com/fanlepian1/FanCraftLobby/releases/download/v1.0.0/FanCraftLobby-1.0.0.zip) · [校验文件](https://github.com/fanlepian1/FanCraftLobby/releases/download/v1.0.0/SHA256SUMS.txt) · [旧地图转换](wiki/world.md#旧版锁链方块) · [性能排查](wiki/performance.md)

[升级与数据库恢复](wiki/operations.md) · [Leaf 配置迁移](wiki/leaf.md) · [扩展 SDK](wiki/sdk.md) · [本版验收记录](docs/38-正式发布与部署验收.md)

大厅原生支持 1.21.11。通过 ViaVersion 和 ViaBackwards 已验证 6 个客户端版本进厅并打开选服菜单，包括 26.1。Fabric 桥另有 [25 个服务端版本的实测记录](docs/results/fabric-1.0.0.json)。[查看验证范围与限制](docs/35-群组服与跨服.md)。

从旧版升级时先备份并停服，换用同版本组件，再运行 `--init` 补齐配置。既有 YAML 会保留。区域、跳板、二段跳和装饰实体导入默认关闭。旧命令如占用 `/warp` 或 `/fly` 等名称，请先按 [Wiki](wiki/travel.md) 消除冲突。

## 和 Paper 做大厅有什么区别？

| 你关心的事 | FanCraftLobby | Paper |
| --- | --- | --- |
| 服主需要维护什么 | NPC、GUI、快捷栏、全息牌、计分板和 Tab 共用一套动作、条件和变量。一个选服动作可以同时绑到 NPC、物品和菜单 | 可以分别挑选 Bukkit、Spigot 或 Paper 插件，适合已有成熟插件组合的服主 |
| 大厅地图 | 从建筑服导入只读 Anvil 副本，支持换图预检和配置回退。适合长期固定的展示地图 | 适合需要在服内持续建造、保存世界或运行生存玩法的场景 |
| 内存与展示 | 面向小视距大厅，复用全息实体，只下发变化的展示内容。坐姿、地域查询可按需安装 | 支持更完整的游戏机制，实际开销取决于世界、模拟范围、插件与负载 |
| 接入群组 | 配套 Velocity 插件、Paper 和 Fabric 状态桥，选服菜单可显示人数、状态和 TPS | 可自由选用代理插件、菜单插件与数据源 |
| 迁移成本 | 需要把旧插件的 NPC、菜单和权限规则重新配置，不能直接加载 Bukkit 插件 | 依赖现有插件 API、原版机制或在线编辑地图时，继续用 Paper 更合适 |

Paper 兼容性及安装方式见 [Paper 入门](https://docs.papermc.io/paper/getting-started/) 和 [插件管理](https://docs.papermc.io/paper/adding-plugins/)。

### 50 人需要多少内存？

在 Debian 13 上，50 个模拟客户端持续满载 30 分钟，**大厅进程 RSS 峰值 232.18 MiB，P99 刻耗时上界 4.7 ms，平均 TPS 20**。计入预热、重连、额外 GC 诊断和清场，全程峰值为 249.84 MiB，低于项目的 400 MB 目标。

这次测试使用真实大厅的区块副本，配置了 25 个 NPC、20 块个人全息牌、5 套菜单、100 个区域、计分板、Tab、BossBar、聊天与公告。测量中 RSS 有增长，尚未完成 24 小时长测。

测试视距为 3，堆上限 160 MiB。数字仅统计大厅进程，不含代理、子服和模拟客户端。同条件 Paper 或 Leaf 对照尚未完成。实际用量受建筑、视距和扩展影响，请在切流前复测。[完整验收记录](docs/38-正式发布与部署验收.md) · [如何复测](wiki/performance.md)

## 第一次开服

已有 Debian 群组服请先看 [MCSManager 并行部署与回退](wiki/debian.md)。

### 1. 准备文件

先运行 `java -version` 确认是 Java 25。下面两种方式任选其一。

- **已有发布包**　解压 `FanCraftLobby-1.0.0.zip`，进入解压后的 `lobby/`。从 [GitHub Releases](https://github.com/fanlepian1/FanCraftLobby/releases) 获取时先核对版本，可按 [校验步骤](wiki/debian.md#准备新实例)检查下载文件。
- **要运行仓库当前版本**　如果 Releases 没有对应版本，下载[源码 ZIP](https://github.com/fanlepian1/FanCraftLobby/archive/refs/heads/main.zip) 并解压。在包含 `gradlew` 的目录中，用 JDK 25、curl 和 Node.js 24 构建。首次构建要联网，无需单独安装 Gradle。

Linux / macOS

```sh
sh gradlew check assemble stage
node works/features/release.mjs --v100
```

Windows PowerShell

```powershell
.\gradlew.bat check assemble stage
node works/features/release.mjs --v100
```

发布包生成在 `build/distributions/`。解压到独立的运行目录，**不要在源码的 lobby/ 里开服**。只需大厅核心时，执行完 Gradle 命令就可以直接把 `build/distributions/FanCraftLobby-1.0.0.jar` 复制到空目录，跳过 Node.js 打包。

### 2. 在本机启动

打开终端，进入能看到 `FanCraftLobby-1.0.0.jar` 的目录。后续命令都从这个目录执行。

```sh
java -jar FanCraftLobby-1.0.0.jar --init
java -jar FanCraftLobby-1.0.0.jar --check
java -jar FanCraftLobby-1.0.0.jar --doctor --local
java -jar FanCraftLobby-1.0.0.jar --world-check
java -jar FanCraftLobby-1.0.0.jar --local
```

依次生成缺失配置、检查配置引用、检查地图、启动本机大厅。前三步应看到 `CONFIG OK` 或 `WORLD OK`。最后等控制台出现 `READY FanCraftLobby` 和 `auth=LOCAL-TEST`。

> **`--local` 只用于隔离测试。** 它跳过正版身份验证，使用 `data/local-test.db`。请勿将该端口映射到公网。正式玩家数据在 `data/fancraft.db`。

### 3. 进服验收

用同一台电脑上的 Minecraft Java 1.21.11 直连 `127.0.0.1:25566`。默认出生在测试平台，没有导入地图也能验证以下功能。

1. 右键指南针或点击大厅向导，确认主菜单打开。输入 `/servers` 查看选服页。本机模式没有跨服连接，暂时无法转服属于正常现象。
2. 输入 `/profile` 查看档案，输入 `/settings` 关闭计分板，重新进服检查设置是否保留。
3. 输入 `/channel` 查看频道。在控制台执行 `fcl announce guide`，确认收到指南。游戏内输入 `/language en_us` 后再发一次，检查英文版本。输入 `/language auto` 恢复跟随客户端。
4. 输入 `/warps` 查看可用传送点。新服默认为空。按[区域与传送教程](wiki/travel.md)配置后，试用 `/tour west`、`/back` 和 `/spawn`。
5. 在服务端控制台输入 `fcl diagnostics` 查看在线人数和模块状态。输入 `stop` 正常保存并退出。

## 第一次维护

下列命令在运行中的大厅控制台执行。游戏内只读入口见[管理权限](wiki/operations.md#状态审计和游戏内检查)。

| 要做的事 | 顺序 |
| --- | --- |
| 确认运行状态 | `fcl health` 查看 TPS、驻留内存与写入队列，`fcl extensions` 检查扩展 |
| 安全地修改配置 | 修改前 `fcl config backup`。保存后执行 `fcl config check`、`fcl config diff`。无需重启时执行 `fcl reload changed` |
| 临时撤销刚发布的改动 | `fcl reload rollback` 只回退内存。随后修正磁盘文件，避免重启后又加载错误配置 |
| 留一份玩家数据快照 | `fcl db backup` 后用 `fcl db verify <ID>` 核对。另存到独立存储，恢复前停服 |
| 定位故障 | 看 `logs/warnings.log` 和 `logs/audit.log`，运行 `fcl diagnostics export` 生成报告。分享前检查隐私 |

## 从测试平台到自己的大厅

| 我要做什么 | 从哪里开始 |
| --- | --- |
| 改欢迎语、人数、端口或视距 | [基础配置](wiki/basics.md) |
| 导入原大厅建筑，设置出生点、防掉落和时间 | [世界与保护](wiki/world.md) |
| 设置多出生点、Warp、区域传送门、常驻 BossBar 和二段跳 | [大厅场景实战](wiki/travel.md) |
| 让 NPC、指南针和菜单打开同一选服页 | [交互配置实战](wiki/interactions.md) |
| 做全息排行榜、计分板和 Tab | [展示系统](wiki/display.md) |
| 设置管理员、权限组、称号和玩家命令 | [玩家与权限](wiki/players.md) |
| 在多个子服之间分配玩家、按协议选服、重载代理目录 | [群组服与跨服](wiki/network.md) |
| 配置附近聊天、跨服频道、过滤词、私聊、翻译和定时公告 | [聊天与公告](wiki/messages.md) |
| 接入 Velocity、Paper、Fabric，开放玩家入口 | [代理和子服部署](wiki/velocity.md) |
| 从 Leaf 提取可迁移的配置字段 | [迁移步骤](wiki/leaf.md) |
| 自己编写扩展、订阅事件和提供服务 | [SDK 示例与构建](wiki/sdk.md) |
| 安装坐姿、地域查询或第三方扩展 | [扩展管理](wiki/extensions.md) |
| 热重载、备份、回退、压测 | [日常运维](wiki/operations.md) |

正式部署时，入口只开放 Velocity。大厅固定监听回环地址，建议让代理与大厅共用主机及网络命名空间。**先配置 modern 转发密钥和节点令牌，再去掉 `--local`**。子服桥提供状态数据，不能转换客户端协议。Fabric 桥支持多个版本，包括已验证的 26.x 版本，大厅客户端协议仍为 1.21.11。

[服主 Wiki](wiki/README.md) · [开发设计与各版本验收记录](docs/README.md) · [反馈问题](https://github.com/fanlepian1/FanCraftLobby/issues)
