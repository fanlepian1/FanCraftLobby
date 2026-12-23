# FanCraftLobby

**Minecraft Java 群组服的独立主大厅。** 玩家通过 Velocity 登录后先落在这里：看全息和计分板、点 NPC 或指南针、打开菜单，再被送到生存服、模组服等子服。大厅地图可以直接导入已有的 Java 版世界。

[下载 v1.0.1](https://github.com/fanlepian1/FanCraftLobby/releases/tag/v1.0.1)　·　[使用手册](wiki/README.md)　·　[常见问题](wiki/faq.md)　·　[配置速查](wiki/reference.md)　·　[问题反馈](https://github.com/fanlepian1/FanCraftLobby/issues)

| 大厅运行环境 | 原生客户端 | 默认监听 | 单大厅人数 |
| --- | --- | --- | --- |
| Java 25 | Java 版 1.21.11 | `127.0.0.1:25566` | 1～50 人 |

## 先看一张图

```mermaid
flowchart LR
    C["玩家<br/>Java 版 1.21.11"] --> V["Velocity<br/>统一入口、登录与转发身份"]
    V --> L["FanCraftLobby<br/>大厅 127.0.0.1:25566"]
    L -- "NPC / 菜单 / 指南针 / 传送门" --> P["生存服<br/>Paper + 状态桥"]
    L -- "选服菜单" --> F["模组服<br/>Fabric + 状态桥"]
    W["建筑服导出的地图副本"] -. "以只读方式导入" .-> L
```

FanCraftLobby 用 Minestom 编写，只负责群组入口。生存、模组等玩法仍由原来的 Paper 或 Fabric 子服提供。它是一个独立运行的程序，**不装进 Paper/Leaf 的 `plugins/` 目录**，也不加载 Bukkit 插件。

## 它和普通大厅插件有什么不同

- **独立进程**：一个 JAR 加一个运行目录，升级、备份、回退都围绕这个目录进行。
- **大厅功能开箱即用**：NPC、选服菜单、快捷栏、全息牌、计分板、Tab、聊天、公告、区域传送和传送门都有，主要靠 YAML 配置。
- **为群组入口而做**：默认按单大厅 50 人设计，带上 50 人模拟压测、刻耗时诊断和配置回滚工具。
- **可以先离线体验**：`--local` 模式不需要 Velocity、子服或自备地图，启动后客户端直连就能看到默认大厅。

如果你需要运行原版玩法、保留大量现有 Bukkit/Paper 插件，继续使用 [Leaf](https://github.com/Winds-Studio/Leaf) 或 Paper 更合适；FanCraftLobby 只替换群组的“第一站”。

## 下载哪个文件

打开 [Releases 的 Assets 列表](https://github.com/fanlepian1/FanCraftLobby/releases/tag/v1.0.1)，按用途选择。

| 你的目标 | 下载什么 | 从哪里开始 |
| --- | --- | --- |
| 直接开大厅（推荐） | [完整 ZIP](https://github.com/fanlepian1/FanCraftLobby/releases/download/v1.0.1/FanCraftLobby-1.0.1.zip)，内含大厅、代理插件、Paper/Fabric 状态桥、官方扩展、SDK 和离线文档 | [1. 直接开服](#1-直接开服) |
| 只想先跑起来看看 | [核心 JAR](https://github.com/fanlepian1/FanCraftLobby/releases/download/v1.0.1/FanCraftLobby-1.0.1.jar) | [1. 直接开服](#1-直接开服) |
| 测内存、延迟与稳定性 | 完整 ZIP 内的 `sdk/acceptance/`，保留原目录结构 | [2. 性能测试](#2-性能测试) |
| 写扩展 | 完整 ZIP 内的 `sdk/template/`、API JAR 和 `lobby/` | [3. 扩展开发](#3-扩展开发) |
| 修改服务端源码 | Release 底部的 [Source code (zip)](https://github.com/fanlepian1/FanCraftLobby/archive/refs/tags/v1.0.1.zip) 或 [tar.gz](https://github.com/fanlepian1/FanCraftLobby/archive/refs/tags/v1.0.1.tar.gz) | [4. 源码二次开发](#4-源码二次开发) |

完整 ZIP 解压后已经包含可运行的 JAR；GitHub 的 Source code 压缩包只有源码，需要自行编译。下载后用 [SHA256SUMS.txt](https://github.com/fanlepian1/FanCraftLobby/releases/download/v1.0.1/SHA256SUMS.txt) 核对完整 ZIP 和核心 JAR。

## 1. 直接开服

先在终端执行 `java -version`，确认是 Java 25。下面的体验流程不需要安装 Gradle、Node.js、Velocity，也不需要预先准备地图。

1. 把完整 ZIP 解压到一个独立目录，进入其中的 **`lobby/`**。只下载核心 JAR 的话，把它放进一个空目录并进入该目录。
2. 在能看到 `FanCraftLobby-1.0.1.jar` 的目录依次运行三条命令：生成配置、检查配置、以本机体验模式启动。

```sh
java -jar FanCraftLobby-1.0.1.jar --init
java -jar FanCraftLobby-1.0.1.jar --check
java -jar FanCraftLobby-1.0.1.jar --local
```

3. 等控制台出现 `READY`，用同机的 Java 版 1.21.11 客户端直连 `127.0.0.1:25566`。右键指南针打开菜单，点击向导试试交互，输入 `/settings` 调整偏好。默认使用内置广场，不需要地图文件。
4. 体验结束在控制台输入 `stop` 正常保存退出。下次只运行第三条命令即可。想改欢迎语，从 [Wiki 的第一个练习](wiki/README.md#第一次修改配置) 开始。

**正式开服**时玩家只连接 Velocity，大厅再去掉 `--local` 启动。需要先准备代理转发、节点令牌和子服状态桥；本机体验模式不会完成真实跨服登录。已有大厅请先在另一个端口试运行，保留原入口。

| 接下来要做的事 | 看哪里 |
| --- | --- |
| 在面板部署，备份、升级和回退 | [Debian 与 MCSManager](wiki/debian.md) · [日常运维](wiki/operations.md) |
| 导入地图，改出生点、保护和天气 | [地图与保护](wiki/world.md) |
| 改欢迎语、菜单、NPC、计分板、聊天 | [配置 Wiki 首页](wiki/README.md) |
| 用 Velocity 连接 Paper 和 Fabric 子服 | [跨服部署](wiki/velocity.md) · [服务器目录与路由](wiki/network.md) |
| 从旧 Leaf 大厅迁移 | [Leaf 迁移助手](wiki/leaf.md) |
| 遇到报错或概念不清楚 | [常见问题](wiki/faq.md) · [故障排查](wiki/operations.md) |

## 2. 性能测试

[1.0.0 的 Debian 实测](docs/38-正式发布与部署验收.md)使用真实大厅地图副本、视距 3、最大堆 160 MiB，50 个模拟客户端连续交互 30 分钟。大厅进程满载 RSS 峰值为 **232.18 MiB**，P99 刻耗时上界 **4.7 ms**；含预热、重连、诊断和清场的全程峰值为 249.84 MiB。这些数字不含代理、子服和客户端。尚未完成同负载 Leaf 对照或 24 小时长测，实际占用请按自己的地图、机器和配置复测。

用 JDK 25 和 Node.js 24，在**完整 ZIP 的解压根目录**执行。脚本会另起隔离实例，请避开生产高峰。

```sh
node sdk/acceptance/run.mjs --dynamic --seconds=60 --strict
```

打开输出目录里的 `report.json`，查看 `steady.tick`、`allStagesPeakMiB` 和 `localBudget`。线上排查可在大厅控制台执行 `fcl timings`。详见[更换地图、两轮对比与长测](wiki/performance.md)。也可以在 [Actions 手动启动模拟测试](https://github.com/fanlepian1/FanCraftLobby/actions/workflows/performance.yml)。

## 3. 扩展开发

需要 JDK 25 和 Gradle 9。将完整 ZIP 解压，在根目录编译示例，保留相邻的 `lobby/` 目录供模板引用。

```sh
gradle -p sdk/template --offline clean build
```

在 `sdk/template/build/libs/` 找到 WelcomeStats JAR。复制到测试大厅的 `extensions/`，按 [SDK 教程](wiki/sdk.md) 设置扩展信任名单与命令权限，启动后执行 `/welcomestats`。服务端版本为 1.0.1，扩展描述文件仍为 `fclextension.yml`，当前示例使用 API 0.17。

## 4. 源码二次开发

解压 Release 的 Source code，或克隆仓库并切换到 `v1.0.1`。准备 JDK 25、Node.js 24 和 curl。仓库自带 Gradle Wrapper，首次构建需要联网。在源码根目录执行，Windows 使用 `.\gradlew.bat` 替换 `./gradlew`。

```sh
./gradlew check assemble stage
node --test works/acceptance/report.test.mjs works/release100/map.test.mjs
node works/features/release.mjs --current
node works/perf18/verify.mjs --current
```

输出位于 `build/distributions/`。把发布包解压到单独目录后运行，避免把实例数据写进源码树。详见[代码结构、测试与发布](wiki/development.md)和[设计文档](docs/README.md)。

[测试与构建工作流](https://github.com/fanlepian1/FanCraftLobby/actions/workflows/build.yml)默认将结果放在运行页面的 **Artifacts**。仅在主分支手动运行并勾选 `publish` 时才会发布到 Releases。

## 和 Leaf 怎么选

[Leaf](https://github.com/Winds-Studio/Leaf) 是基于 Paper 的 Minecraft 服务端，也能承载大厅。两者的取舍：

| 场景 | FanCraftLobby | Leaf |
| --- | --- | --- |
| 只负责迎接玩家、展示与选服 | 内置 NPC、菜单、快捷栏、全息、计分板、Tab、聊天和区域传送 | 自行组合 Paper 生态的大厅插件 |
| 建筑与世界 | 只读加载已建好的区块副本，适合在建筑服编辑后再导入 | 适合同时运行常规世界、建筑工具和原版玩法 |
| 兼容旧插件 | 使用独立的 Java 扩展 API，旧大厅的权限、NPC、菜单需要迁移 | 现有 Bukkit/Paper 插件按支持版本继续使用 |
| 运维取舍 | 大厅功能集中配置，附带 50 人复测工具，适合单独控制大厅资源 | 需要大量既有插件或原版机制时，迁移成本更低 |

只替换群组入口时，原来的 Leaf、Paper 或 Fabric 子服都可以保留。更细的对比和常见疑问见 [常见问题](wiki/faq.md)。

## 文档地图

| 文档 | 写给谁 | 内容 |
| --- | --- | --- |
| [README.md](README.md) | 第一次来的访客 | 这是什么、怎么下载、怎么跑起来 |
| [wiki/README.md](wiki/README.md) | 服主 | 按任务组织的使用手册，第一次改配置从这里开始 |
| [wiki/faq.md](wiki/faq.md) | 服主 | 安装、客户端、插件、地图、数据位置等常见问题 |
| [wiki/reference.md](wiki/reference.md) | 服主 | 按文件名或字段查默认配置 |
| [wiki/sdk.md](wiki/sdk.md) · [wiki/development.md](wiki/development.md) | 开发者 | 写扩展、构建与测试 |
| [docs/README.md](docs/README.md) | 维护者 | 设计基线、架构决策和各阶段验收记录 |

`docs/00`～`docs/18` 是早期设计基线，`docs/19`～`docs/38` 是各阶段实现与验收记录，供了解设计背景使用。安装、配置和排错请优先查 `wiki/`；两者不一致时以 `wiki/` 和当前版本的实际行为为准。

## 常见问题

**需要准备地图或 Velocity 吗？**
只体验不用。`--init` 后直接 `--local`，大厅会生成默认广场。正式开服需要 Velocity 和子服状态桥，见[跨服部署](wiki/velocity.md)。

**可以把它放进 Leaf 或 Paper 的 `plugins/` 吗？**
它不是 Paper 插件。请单独运行大厅进程，Paper 的 `plugins/` 加载方式不适用。

**能继续用现有的 Bukkit/Paper 插件吗？**
大厅不支持 Bukkit 插件，使用独立的 Java 扩展 API（见 [SDK 教程](wiki/sdk.md)）。子服保持 Paper/Fabric 即可继续使用原有生态。

**支持哪些客户端版本？**
大厅原生按 Java 版 1.21.11 验证，其他版本由 Velocity 侧负责兼容；Fabric 桥的版本范围见 [Fabric 多版本桥](docs/29-Fabric多版本桥.md)。

**数据保存在哪里？**
都在大厅运行目录：`configs/` 和 `modules/` 是配置，`worlds/` 是地图，`data/` 是 SQLite 数据库和备份，`logs/` 是日志。停服后整体复制运行目录即可备份，细节见[日常运维](wiki/operations.md)。

**改坏了配置怎么办？**
先 `fcl config check` 看报错；改前可用 `fcl config backup` 留快照，出问题用 `fcl config restore <备份ID>` 恢复，已发布但未重启时可用 `fcl reload rollback` 切回上一版。完整步骤见[运维手册](wiki/operations.md)。

更多问题见 [wiki/faq.md](wiki/faq.md)。

## 特别鸣谢

感谢 [LeafMC](https://github.com/Winds-Studio/Leaf) 团队及贡献者维护 Leaf。我们最早在 Leaf 上运行大厅，积累的插件配置、地图迁移和开服经验帮助确定了 FanCraftLobby 的功能方向。也感谢 [Minestom](https://github.com/Minestom/Minestom) 提供服务端开发框架。
