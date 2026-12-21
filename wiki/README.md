# FanCraftLobby 服主配置 Wiki

适用于 **1.0.0**。第一次使用先按 [README 开服](../README.md)，生成配置再对照本手册。所有大厅路径均从 **实际启动 JAR 的目录** 算起。压缩包中还有源码参考文件，修改它们不会改变运行中的大厅。

## 第一次动手

先改欢迎语熟悉发布流程。在大厅控制台输入 `fcl config backup`，记下返回的备份 ID。打开 `configs/messages.yml`，只改 `welcome` 的值，保留 `{name}` 和 `{visits}`。保存 UTF-8 后在控制台依次执行以下命令。

```text
fcl config check
fcl config diff
fcl reload messages
```

看到 `RELOAD OK` 后退出并重新进入大厅。使用默认欢迎动作时就会看到新消息。若没有变化，查看 [欢迎语排查](operations.md)。控制台命令不加斜杠，游戏内命令加 `/`。

已有群组服可先阅读 [Debian 与 MCSManager 开服](debian.md)，了解如何使用独立端口验证新大厅。

## 按文件查配置

| 要修改的内容 | 运行目录中的文件 | 说明 |
| --- | --- | --- |
| 节点名、人数、端口、区块和实体视距 | `config.yml`、`configs/network.yml`、`configs/performance.yml` | [基础配置](basics.md) |
| 模块、安全、日志、数据库、欢迎语 | `configs/modules.yml`、`configs/security.yml`、`configs/logger.yml`、`configs/storage.yml`、`configs/messages.yml` | [基础配置](basics.md) |
| 地图、出生点、保护、天气、默认显隐 | `modules/world/config.yml`、`modules/protection/config.yml`、`modules/time/config.yml`、`modules/visibility/config.yml` | [地图与保护](world.md) |
| 出生策略、Warp、区域、传送门、移动和常驻 BossBar | `modules/travel/config.yml`、`modules/region/config.yml`、`modules/movement/config.yml` | [大厅场景实战](travel.md) |
| 动作、条件、物品、变量 | `modules/shared/engine.yml`、`modules/shared/lobby.yml`、自建共享 YAML | [动作与交互](interactions.md) |
| NPC、选服菜单、快捷栏、命令 | `modules/npc/config.yml`、`modules/menu/config.yml`、`modules/hotbar/config.yml`、`modules/command/config.yml` | [动作与交互](interactions.md) |
| 全息牌、计分板、Tab | `modules/hologram/config.yml`、`modules/scoreboard/config.yml`、`modules/tablist/config.yml` | [展示系统](display.md) |
| 管理员、权限组、称号、聊天与进出提示 | `configs/permissions.yml`、`modules/chat/config.yml` | [玩家与权限](players.md) |
| 频道、私聊、提及、过滤、跨服、定时公告与翻译 | `modules/chat/config.yml`、`modules/announcement/config.yml`、`modules/shared/notify.yml`（自建） | [聊天与公告](messages.md) |
| 服务器组分配、协议过滤、跨服私聊、目录重载 | 代理的 `plugins/fancraft/servers.yml` 和 ViaVersion 配置 | [群组服配置](network.md) |
| 转发、选服、维护、等待服、节点令牌 | 代理的 `velocity.toml`、`plugins/fancraft/servers.yml` 和各进程的环境变量 | [跨服部署](velocity.md) |
| 坐姿、地域查询、扩展信任 | `extensions/FCL-GSit/config.yml`、`extensions/FCL-IP2Region/config.yml` | [扩展管理](extensions.md) |
| 迁移 Leaf 的出生点、NPC、菜单、跳板和时区 | `data/imports/` 下的只读迁移结果 | [Leaf 迁移](leaf.md) |
| 编译自定义扩展、订阅事件、查询服务 | 发布包的 `sdk/template/` | [开发教程](sdk.md) |
| 50 人压测、长刻排查与上线检查 | `fcl timings`、`sdk/acceptance/` | [性能与验收](performance.md) |
| 备份、回退、排错、升级、内存测试 | `data/`、`logs/`、`cache/` 和控制台 | [运维手册](operations.md) |

## 编辑前要知道的规则

- YAML 用空格缩进，建议每层两个。保留 `config-version`，不要混用 Tab。字符串如 `"off"`、`"@next"`、`"#40000000"` 和数字槽位键要加引号。每个受管文件最多 128 KiB，不允许符号链接。
- 除非示例注明完整替换，请只改对应的键。同一文件不能重复定义根键。共享目录下的 YAML 会一起加载，备份请放到目录外。
- 改一个独立模块就按组重载。新增物品再从菜单引用时，先把两边都写好，再执行 `fcl config check` 和 `fcl reload`。若 `fcl config diff` 显示 `restart=true`，需要正常停服并重启。
- 进阶字段和开发接口在 [设计文档](../docs/README.md)。历史章节中的旧 JAR 名仅对应当时版本。
