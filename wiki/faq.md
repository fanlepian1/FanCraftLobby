[配置 Wiki](README.md) · [开服指南](../README.md) · [运维手册](operations.md) · [跨服部署](velocity.md)

# 常见问题

## 这是什么，适合我吗？

FanCraftLobby 是 Minecraft Java 群组服的独立主大厅。玩家先通过 Velocity 进入大厅，在大厅里看展示、点 NPC 或菜单，再进入生存服、模组服等子服。大厅用 Minestom 编写，是一个独立进程，不依赖 Paper 或 Leaf 运行。

适合这些情况：

- 已经有 Velocity 和若干子服，想把“进服第一站”单独拆出来管理。
- 只需要选服、展示、传送和简单交互，希望大厅配置集中、占用可控。
- 有现成的 Java 版大厅地图，想只读导进来使用。

如果你需要运行原版玩法、保留大量现有 Bukkit/Paper 插件，继续用 Leaf 或 Paper 更合适。FanCraftLobby 可以和它们并存，只替换群组入口。

## 安装前要准备什么？

| 目标 | 需要准备 |
| --- | --- |
| 本机体验（`--local`） | Java 25、Java 版 1.21.11 客户端。地图由程序生成 |
| 正式开服 | Java 25、Velocity、至少一个 Paper 或 Fabric 子服，以及转发密钥和节点令牌 |
| 编译扩展 | 完整 ZIP、JDK 25、Gradle 9 |
| 修改源码 | 源码、JDK 25、Node.js 24、curl、Gradle Wrapper |

只体验大厅时不需要安装 Gradle、Node.js、Velocity，也不需要自己准备地图。

## 大厅能直接跑在 Paper、Leaf 或 Fabric 上吗？

不可以。大厅核心是独立 JAR，单独启动为一个进程，不放进 `plugins/` 或 `mods/`。大厅也不加载 Bukkit 插件；需要新功能时使用 Java 扩展 API，见 [扩展开发](sdk.md)。

子服不受影响，继续使用原来的 Paper 或 Fabric 服务端即可。

## 需要准备地图吗？

不用。`--init` 后直接用 `--local` 启动，会生成一个默认广场。要换成自己的建筑，先从建筑服导出主世界副本，按 [导入地图](world.md) 的步骤放进 `worlds/<名称>/region/`，再修改 `modules/world/config.yml` 的 `source` 和出生点。

大厅只读加载地图副本，不会写回来源世界。旧版锁链方块的转换工具也在发布包里，步骤见 [导入地图](world.md#旧版锁链方块)。

## 大厅支持哪些客户端版本？

大厅原生按 Java 版 **1.21.11** 验证。其他客户端版本由 Velocity 层和对应子服负责兼容，具体看代理与 ViaVersion 的配置。Fabric 状态桥在 25 个版本上做过单服验证，范围见 [Fabric 多版本桥](../docs/29-Fabric多版本桥.md)。目前没有基岩版适配。

登录认证由 Velocity 完成，大厅不处理玩家密码。使用正版、第三方皮肤站或离线登录，取决于代理侧配置。

## 支持多少人和占用多少内存？

默认单大厅上限 50 人，可在 `config.yml` 的 `max-players` 调整。官方 1.0.0 的 Debian 实测中，真实地图、视距 3、最大堆 160 MiB、50 个模拟客户端连续交互 30 分钟，大厅进程满载 RSS 峰值为 232.18 MiB，P99 刻耗时上界 4.7 ms，含预热和清场的全程峰值为 249.84 MiB。

这些数字不含 Velocity、子服和客户端。地图大小、视距、实体数量和机器差异都会影响结果，升级前请按 [性能测试](performance.md) 在自己的环境复测。

## 本机体验和正式开服有什么区别？

| | `--local` 本机体验 | 正式开服 |
| --- | --- | --- |
| 谁负责登录 | 客户端直连大厅 | 玩家只连 Velocity，由代理转发身份 |
| 监听地址 | 默认 `127.0.0.1:25566` | 默认仍绑定回环地址，由代理访问 |
| 选服转服 | 不会真正转到子服 | 通过代理和状态桥选择子服 |
| 配置文件 | 读取 `data/local-test.db` | 读取 `data/fancraft.db` |
| 适用场景 | 试菜单、调展示、验证地图 | 生产入口 |

正式开服按 [Velocity 部署](velocity.md) 配置转发密钥、节点令牌和服务器目录。上线前建议在另一个端口启动新实例试运行，保留原入口。

## 配置、地图和数据分别放在哪里？

都在大厅运行目录。执行一次 `--init` 后会生成初始文件。

| 路径 | 内容 |
| --- | --- |
| `config.yml`、`configs/` | 大厅身份、端口、视距、欢迎语、安全、存储等核心配置 |
| `modules/` | 各玩法模块配置：世界、NPC、菜单、聊天、计分板、传送等 |
| `worlds/` | 大厅地图副本与来源地图 |
| `data/` | SQLite 数据库、配置备份和运行数据 |
| `logs/` | 运行日志 |
| `cache/` | 地图缓存等可重新生成的文件 |
| `extensions/` | 官方与第三方扩展及其配置 |

正式服数据库是 `data/fancraft.db`，本机体验使用 `data/local-test.db`。`fcl config backup` 只备份受管配置，不包含数据库和地图；停服后整体复制运行目录才是完整备份。

## 改配置后怎么生效？

改完先在大厅控制台检查：

```text
fcl config check
fcl config diff
```

`diff` 显示可以热重载时，按模块执行 `fcl reload`（例如 `fcl reload messages`、`fcl reload npc`）；显示需要重启时，正常 `stop` 后再启动。改前执行 `fcl config backup` 留下的快照可用 `fcl config restore <备份ID>` 恢复。详细规则见 [运维手册](operations.md) 和 [编辑前要知道的规则](README.md#编辑前要知道的规则)。

## 配置改坏了怎么回退？

1. 先看 `fcl config check` 报错中的文件名和字段名。
2. 用 `fcl config restore <备份ID>` 恢复某个文件或全部受管配置。
3. 已经发布但还没重启时，可用 `fcl reload rollback` 切回上一版活动配置。
4. 停服并恢复整个运行目录副本，是最稳妥的回退方式。

旧版本升级前还要备份数据库、地图、代理和子服配置，步骤见 [升级、备份与回退](operations.md#升级备份与回退)。

## 两种密钥有什么区别？

- **转发密钥**：Velocity 与后端共享，用来证明玩家身份确实由代理转发。大厅通过 `FCL_FORWARDING_SECRET` 读取，Paper/Fabric 在各自配置中填写。
- **节点令牌**：代理与每个节点单独共享，用来上报大厅和子服的健康状态。每个节点一个随机值，大厅是 `FCL_NODE_TOKEN`，代理侧用 `FCL_TOKEN_<节点ID大写>` 配对。

两个值用途不同，不要互相代用。具体进程该设哪些环境变量见 [跨服部署](velocity.md)。

## 出问题先看哪里？

| 现象 | 先做什么 |
| --- | --- |
| 启动前想确认配置和目录 | 执行 `java -jar FanCraftLobby-1.0.1.jar --check`、`--doctor` 和 `--world-check` |
| 改过配置后功能没变化 | 执行 `fcl config check`、`fcl config diff`，确认改的是当前实例并已重载或重启 |
| 进不了子服或选服列表为空 | 执行 `fcl diagnostics`，检查 `network=` 状态、节点令牌和控制地址 |
| 地图加载报错 | 执行 `--world-check`，核对 `modules/world/config.yml` 的 `source` 和地图目录 |
| 延迟或内存异常 | 执行 `fcl timings`，按 [性能测试](performance.md) 排查 |
| 需要回退到升级前 | 停服，恢复整个运行目录和配套组件版本，见 [运维手册](operations.md) |

控制台命令不加斜杠，游戏内命令加 `/`。更多排查项见 [日常运维与故障排查](operations.md)。

## 升级时要注意什么？

先停服并备份运行目录，再替换同版本的配套组件（大厅、Velocity 插件、Paper/Fabric 状态桥、官方扩展）。相同组件只保留一个版本，保留自己的 `configs/`、`modules/`、`worlds/`、`data/` 和扩展配置。不要同时启动两个指向同一运行目录的进程。完整步骤见 [升级、备份与回退](operations.md#升级备份与回退)。

## 在哪里反馈问题？

在 [GitHub Issues](https://github.com/fanlepian1/FanCraftLobby/issues) 提交，附上大厅版本、Java 版本、启动方式（`--local` 或正式服）、报错日志和相关配置片段。日志和截图里的转发密钥、节点令牌、地址和玩家信息请先移除。
