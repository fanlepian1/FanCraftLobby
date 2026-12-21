# FanCraftLobby

一个面向 Minecraft Java 群组服的独立主大厅，基于 Minestom。玩家在 Velocity 登录后进入大厅，点击 NPC 或右键指南针选择生存服、模组服等子服。建筑可以从已有的 Java 版世界导入。

**[下载 v1.0.1](https://github.com/fanlepian1/FanCraftLobby/releases/tag/v1.0.1)**　·　[配置 Wiki](wiki/README.md)　·　[问题反馈](https://github.com/fanlepian1/FanCraftLobby/issues)　·　[全部 Releases](https://github.com/fanlepian1/FanCraftLobby/releases)

| 大厅运行环境 | 原生客户端 | 默认地址 | 单大厅人数 |
| --- | --- | --- | --- |
| Java 25 | Java 版 1.21.11 | `127.0.0.1:25566` | 1～50 人 |

## 你想做什么？

打开 [Releases 的 Assets 列表](https://github.com/fanlepian1/FanCraftLobby/releases/tag/v1.0.1)，按用途选择文件。

| 用途 | 下载什么 | 从哪里开始 |
| --- | --- | --- |
| 直接开服 | [完整 ZIP](https://github.com/fanlepian1/FanCraftLobby/releases/download/v1.0.1/FanCraftLobby-1.0.1.zip)，只体验大厅也可以下[核心 JAR](https://github.com/fanlepian1/FanCraftLobby/releases/download/v1.0.1/FanCraftLobby-1.0.1.jar) | [第一次启动](#1-直接开服) |
| 测内存、延迟与稳定性 | 完整 ZIP 内的 `sdk/acceptance/`，保留原目录结构 | [性能复测](#2-性能测试) |
| 写扩展 | 完整 ZIP 内的 `sdk/template/`、API JAR 和 `lobby/` | [扩展开发](#3-扩展开发) |
| 修改或二次开发服务端 | Release 底部的 [Source code (zip)](https://github.com/fanlepian1/FanCraftLobby/archive/refs/tags/v1.0.1.zip) 或 [tar.gz](https://github.com/fanlepian1/FanCraftLobby/archive/refs/tags/v1.0.1.tar.gz) | [源码构建](#4-源码二次开发) |

`FanCraftLobby-1.0.1.zip` 内有可运行的 JAR。GitHub 的 Source code 压缩包需要自行编译。通过 [SHA256SUMS.txt](https://github.com/fanlepian1/FanCraftLobby/releases/download/v1.0.1/SHA256SUMS.txt) 可核对完整 ZIP 和核心 JAR。

## 1. 直接开服

先在终端执行 `java -version` 确认使用 Java 25。无需安装 Gradle 或 Node.js。

1. 将完整 ZIP 解压到独立目录，进入其中的 **`lobby/`**。只下载核心 JAR 的用户把它放进空目录，再进入该目录。
2. 在能看到 `FanCraftLobby-1.0.1.jar` 的目录运行下面三条命令。它们依次生成配置、检查配置、启动本机体验模式。

```sh
java -jar FanCraftLobby-1.0.1.jar --init
java -jar FanCraftLobby-1.0.1.jar --check
java -jar FanCraftLobby-1.0.1.jar --local
```

3. 等控制台出现 `READY`。用同机的 Java 版 1.21.11 直连 `127.0.0.1:25566`。右键指南针打开菜单，点击向导试试交互。输入 `/settings` 调整偏好。默认使用内置平台，不需要预先准备地图。
4. 在控制台输入 `stop` 保存退出。下一次直接运行第三条命令。试改欢迎语可从 [Wiki 的第一个练习](wiki/README.md#第一次修改配置) 开始。

**正式开服**时让玩家连接 Velocity。先配置代理转发、节点令牌和后端，再去掉 `--local`。本机体验模式无法完成真实跨服登录。已有大厅请先在另一个端口试运行，保留原入口。

| 要做的事 | 具体步骤 |
| --- | --- |
| 在面板部署，备份、升级和回退 | [Debian 与 MCSManager](wiki/debian.md) · [运维手册](wiki/operations.md) |
| 迁移大厅和旧配置 | [地图与出生点](wiki/world.md) · [Leaf 迁移助手](wiki/leaf.md) |
| 添加选服入口，改计分板或聊天 | [菜单、NPC 和物品](wiki/interactions.md) · [展示](wiki/display.md) · [聊天与公告](wiki/messages.md) |
| 连接 Paper 和 Fabric 子服 | [Velocity 部署](wiki/velocity.md) · [服务器目录](wiki/network.md) |
| 安装 GSit、IP2Region | [扩展配置](wiki/extensions.md) |

## FanCraftLobby 与 Leaf 如何选择？

[Leaf](https://github.com/Winds-Studio/Leaf) 是基于 Paper 的 Minecraft 服务端。两者都能承载大厅，区别在于需要保留哪些玩法、工具和插件。

| 场景 | FanCraftLobby | Leaf |
| --- | --- | --- |
| 只负责迎接玩家、展示与选服 | 内置 NPC、菜单、快捷栏、全息、计分板、Tab、聊天和区域传送 | 可自行组合 Paper 生态的大厅插件 |
| 建筑与世界 | 载入已建好的区块副本。建议在建筑服编辑后再导入 | 适合同时运行常规世界、建筑工具和原版玩法 |
| 兼容已有插件 | 使用专用扩展 API。旧大厅的权限、NPC、菜单需要迁移和验证 | 已有 Bukkit/Paper 插件可按其支持版本继续使用 |
| 运维取舍 | 大厅功能集中配置，附带 50 人复测工具，适合希望单独控制大厅资源的群组服 | 需要保留大量既有插件、原版机制或在线编辑地图时，迁移成本较低 |

如果只需要替换群组的入口，原来的 Leaf、Paper 或 Fabric 子服可以保留。**不要将大厅核心 JAR 放进 Leaf 的 `plugins/`。**

## 2. 性能测试

[1.0.0 的 Debian 实测](docs/38-正式发布与部署验收.md)使用真实大厅地图副本、视距 3、最大堆 160 MiB，50 个模拟客户端连续交互 30 分钟。大厅进程满载 RSS 峰值为 **232.18 MiB**，P99 刻耗时上界 **4.7 ms**。含预热、重连、诊断和清场的全程峰值为 249.84 MiB。这个数字不含代理、子服和客户端。未完成同负载 Leaf 对照或 24 小时长测，不能据此推算节省比例或承诺其他环境的内存上限。

用 JDK 25 和 Node.js 24，在**完整 ZIP 的解压根目录**执行。脚本会另起隔离实例，请避开生产高峰。

```sh
node sdk/acceptance/run.mjs --dynamic --seconds=60 --strict
```

打开输出目录里的 `report.json`，查看 `steady.tick`、`allStagesPeakMiB` 和 `localBudget`。线上排查可在大厅控制台执行 `fcl timings`。详见[更换地图、两轮对比与长测](wiki/performance.md)。也可在 [Actions 手动启动模拟测试](https://github.com/fanlepian1/FanCraftLobby/actions/workflows/performance.yml)。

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

## 特别鸣谢

感谢 [LeafMC](https://github.com/Winds-Studio/Leaf) 团队及贡献者维护 Leaf。我们最早在 Leaf 上运行大厅，积累的插件配置、地图迁移和开服经验帮助确定了 FanCraftLobby 的功能方向。也感谢 [Minestom](https://github.com/Minestom/Minestom) 提供服务端开发框架。
