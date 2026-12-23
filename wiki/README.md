# FanCraftLobby 使用手册 · v1.0.1

[下载正式版](https://github.com/fanlepian1/FanCraftLobby/releases/tag/v1.0.1) · [开服指南](../README.md) · [常见问题](faq.md) · **[按文件名或字段查默认配置](reference.md)**

这份手册写给服主：已经下载了发布包，准备开大厅、改配置或接子服。只想知道“这是什么、怎么跑起来”，先看根目录的 [README](../README.md)。

## 第一次来，按这个顺序

| 步骤 | 做什么 | 看哪里 | 完成后能验证什么 |
| --- | --- | --- | --- |
| 1 | 解压发布包，在 `lobby/` 跑起本机体验 | [1. 直接开服](../README.md#1-直接开服) | 客户端连上 `127.0.0.1:25566`，右键指南针打开菜单 |
| 2 | 改一句欢迎语，学会检查和重载 | [第一次修改配置](#第一次修改配置) | 重新进厅看到带自己名字的问候 |
| 3 | 换成自己的大厅地图 | [导入地图](world.md) | 出生点、NPC 和全息位置正确 |
| 4 | 接入 Velocity 和 Paper/Fabric 子服 | [跨服部署](velocity.md) · [服务器目录](network.md) | 经代理登录，并从大厅进入子服 |
| 5 | 上线前检查备份、性能和回退方案 | [运维手册](operations.md) · [性能测试](performance.md) | 知道怎么备份、怎么排查、怎么退回去 |

概念不清楚时先查 [常见问题](faq.md)，比如需不需要准备地图、是否兼容 Paper 插件、两种密钥有什么区别。

## 按任务找文档

很多教程假设你已经知道该改哪个文件。下表从“我想改什么”出发，列出对应文件和教程。

| 要修改的内容 | 运行目录中的文件 | 教程 |
| --- | --- | --- |
| 节点名、人数、端口、区块和实体视距 | `config.yml`、`configs/network.yml`、`configs/performance.yml` | [基础配置](basics.md) |
| 模块开关、安全、日志、数据库、欢迎语 | `configs/modules.yml`、`configs/security.yml`、`configs/logger.yml`、`configs/storage.yml`、`configs/messages.yml` | [基础配置](basics.md) |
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
| 备份、回退、排错、升级 | `data/`、`logs/`、`cache/` 和控制台 | [运维手册](operations.md) |
| 核对某个字段的默认值和生效方式 | 上述所有配置文件 | [配置速查](reference.md) |

## 先找对目录

解压完整 ZIP 后，在 `lobby/` 打开终端。这里能看到大厅 JAR，首次执行 `java -jar FanCraftLobby-1.0.1.jar --init` 会生成 27 个 YAML 文件。以后提到的大厅路径都相对于这个启动目录。

```text
FanCraftLobby-1.0.1/       解压后的发布包根目录
├── lobby/                 大厅实例：在这里启动和改配置
│   ├── FanCraftLobby-1.0.1.jar
│   ├── config.yml
│   ├── configs/
│   ├── modules/
│   └── extensions/
├── velocity/              Velocity 插件
├── paper/                 Paper 状态桥
├── fabric/                Fabric 状态桥
├── sdk/                   扩展模板和性能测试工具
├── wiki/                  本手册
└── docs/                  设计文档与验收记录
```

代理文件在 Velocity 的运行目录，官方扩展启用后才会在大厅的 `extensions/` 下生成自己的文件。

## 第一次修改配置

1. 先按开服指南用 `--local` 启动。看到 `READY` 后，用游戏客户端进一次大厅，再退出游戏，保持大厅运行。
2. 在大厅控制台输入 `fcl config backup`，记下备份 ID。打开 `configs/messages.yml`，只替换原来的 `welcome` 那一行。花括号内的内容会自动换成玩家名和进厅次数。

```yaml
welcome: "你好 {name}！这是你第 {visits} 次来星空大厅。"
```

3. 保存为 UTF-8，在大厅控制台逐行输入以下命令。第一条检查格式，第二条列出变化。如果检查报错，先按报错里的文件名修正，再执行第三条。

```text
fcl config check
fcl config diff
fcl reload messages
```

4. 看到 `RELOAD OK` 后重新进厅，默认设置下能看到带自己名字的问候。没变化时先检查是否改了正确的实例、是否启用了欢迎模块，再按 [运维手册](operations.md) 排查。控制台命令不加斜杠，游戏内命令加 `/`。

## 编辑前要知道的规则

- YAML 用空格缩进，建议每层两个。保留 `config-version`，不要混用 Tab。字符串如 `"off"`、`"@next"`、`"#40000000"` 和数字槽位键要加引号。每个受管文件最多 128 KiB，不允许符号链接。
- 除非示例注明完整替换，请只改对应的键。同一文件不要重复定义根键。共享目录下的 YAML 会一起加载，备份请放到目录外。
- 改一个独立模块就按组重载。新增物品再从菜单引用时，先把两边都写好，再执行 `fcl config check` 和 `fcl reload`。若 `fcl config diff` 显示 `restart=true`，需要正常停服并重启。
- 进阶字段和开发接口在 [设计文档](../docs/README.md)。历史章节中的旧 JAR 名仅对应当时版本。

## 遇到问题

- 先看 [常见问题](faq.md)：安装前提、客户端版本、插件兼容、数据位置、两种密钥和回退方式。
- 启动或改配置报错看 [日常运维与故障排查](operations.md)。
- 需要确认某个字段的默认值、取值范围或生效方式，直接查 [配置速查](reference.md)。
- 从旧 Leaf 服迁移，先看 [Leaf 迁移助手](leaf.md)。
