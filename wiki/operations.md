[配置 Wiki](README.md) · [开服指南](../README.md)

# 日常运维与故障排查

## 改配置时怎样防止误操作

在大厅控制台操作。先执行 `fcl config backup`，记录输出的 32 位备份 ID。**备份读取磁盘里的文件**，因此先备份再改动。快照位于 `data/backups/config/`。

| 改动 | 如何生效 |
| --- | --- |
| 只改 NPC、聊天、权限或计分板 | 先执行 `fcl config check` 和 `fcl config diff`，再按需执行 `fcl reload npc`、`fcl reload chat`、`fcl reload permissions` 或 `fcl reload scoreboard` |
| 传送点、区域或移动策略 | 分别用 `fcl reload travel`、`fcl reload region`、`fcl reload movement`。一起改动引用时用 `fcl reload`。发布会取消正在等待的传送，玩家需离开再走入传送门 |
| 只改公告或翻译 | 执行 `fcl reload announcement`，用 `fcl announce guide` 试发已有模板。`fcl reload messages` 管理基础欢迎语，聊天反馈用 `fcl reload chat` |
| 只改一个菜单 | `fcl reload menu servers` 只发布选服页。修改多个菜单或入口用 `fcl reload menu` |
| 多个模块相互引用 | 同时写完所有文件，检查后执行 `fcl reload`。只重载单组时其他模块仍使用旧快照 |
| 端口、人数、视距、地图、保护、初始显隐、扩展 JAR | `fcl config diff` 可判断受管配置是否需重启。扩展 JAR 和扩展自己的配置需要单独检查 |
| Velocity 目录或令牌 | 按 [跨服配置](velocity.md) 协调重启对应进程 |

校验失败时先看控制台的文件名和字段名。`REJECTED` 表示本次发布未生效，磁盘中的错误仍需修复。要恢复菜单，执行 `fcl config restore <备份ID> menu`，替换尖括号及其中内容。恢复所有受管配置把 menu 改成 all。出现 `disk-only` 后再做检查、差异比对和重载或重启。若恢复需要删除新文件，先将冲突文件移出受管目录。

执行 `fcl diagnostics`，对比发送前后的 `chats`、`chatBlocked`、`privateMessages`、`globalChats`、`ignored` 和 `notices`。`noticeQueued` 统计进入等待队列的次数，`noticeDropped` 增长时检查同屏竞争、等待超时和接收条件。排查步骤见[聊天与公告](messages.md)。

通过 `fcl diagnostics` 核对 `warps`、`regions`、`regionVisits`、`transfers`、`travelDenied` 和 `launches`。装饰总数、当前加载数与跳过数分别看 `decorations`、`artLoaded`、`artSkipped`。`transfers` 统计大厅内提交的传送，跨服结果看代理日志。

## 升级、备份与回退

1. 执行 `fcl maintenance on`，在代理端确认停止分流并转移玩家。输入 `stop`，等待 `STOPPED`。不要同时启动两个指向同一目录的进程。
2. 停服后备份整个运行目录，尤其是 `config.yml`、`configs/`、`modules/`、`worlds/`、`data/` 和 `extensions/`。另存代理和子服配置，密钥单独安全备份。不要把数据库、日志或备份提交到公开仓库。
3. 在副本上替换同版本组件。`--init` 补缺失文件，不覆盖已有自定义配置。旧 security v1 升级可执行 `java -jar FanCraftLobby-0.15.0.jar --migrate`，然后执行 `--check` 和 `--world-check`。迁移命令不导入 Paper 插件数据。
4. 先隔离测试，再用正式入口检查权限、位置、菜单和跨服。核对维护状态，验收通过后恢复分流。若升级失败，先停服并恢复配套的旧程序和数据。地图单独回退见 [换图](world.md)。

## 先看哪些指标

- `fcl modules` 查看模块状态。`fcl diagnostics` 查看 online、engineUsers、pending、boards、holoViews、dbHealthy 和 network。`fcl sample` 查看一段时间内的 tick 与进程资源数据。
- `fcl diagnostics export` 导出诊断信息。分享前检查隐私。正式服玩家数据库为 `data/fancraft.db`，本机测试数据库为 `data/local-test.db`。按 UUID 查档案可在控制台运行 `fcl profile <UUID>`。

## 常见问题

| 现象 | 先检查 |
| --- | --- |
| Java 提示无法加载类或找不到 JAR | 运行 `java -version` 确认 Java 25。确认终端位于实际 JAR 目录，文件名和版本一致 |
| 缺少 Velocity 密钥 | 本机试用加 `--local`。正式服向大厅进程注入 FCL_FORWARDING_SECRET 的实际值，重启后检查 auth |
| 远程玩家连不上 25566 | 这是大厅的回环端口，远程玩家要连接代理的游戏端口。检查 velocity.toml 与代理到后端的连通性 |
| 目录被占用 | 先确认旧进程已退出。不要删除正在使用的实例锁来绕过检查 |
| 欢迎语改了没变化 | 检查 welcome 模块、`/settings welcome on` 和 `modules/shared/engine.yml` 里的 join 动作是否使用 `%welcome%`。首访专属动作可能覆盖默认欢迎 |
| YAML 报错、找不到物品或动作 | 检查全角标点、缩进、重复键、版本号、引用 ID 和意外留在 shared 下的备份。`"off"`、数字槽位与以 # 开头的颜色值加引号 |
| 选服菜单出现问号或无法转服 | `--local` 不连接控制端。正式服检查节点名、令牌、代理注册表、目标维护状态和服务器权限。桥未连接时 TPS 等增强指标可能缺失 |
| NPC 看不到或玩家掉入虚空 | 对照地图实际坐标检查出生点、边界、区块和实体视距。停服运行 `--world-check`，不要靠手动删除地图数据排错 |
| 权限没生效 | 本机模式忽略管理员 UUID。正式服检查 `/playerctl check`、deny、代理 permission-groups 和大厅 proxy 开关 |

## 复测自己的内存预算

使用完整开发包和 JDK 25、Node.js 24。在**解压根目录**运行下列命令，脚本在 `cache/acceptance/` 新建独立目录。不要在正式服满载时同时压测。

```sh
node sdk/acceptance/run.mjs --dynamic --seconds=60
```

有真实地图副本时，再用实际路径与安全出生点替换以下示例。目录指向 region 的父目录。脚本会布置标准交互场景，需确保周围区块完整、地形合适。

```sh
node sdk/acceptance/run.mjs --dynamic --map=/srv/test/lobby-copy --spawn=8.5,65,8.5 --seconds=1800
```

查看输出目录的 report.json，重点看 allStagesPeakMiB、steady.memory、steady.tick、badSamples 和 notes。Linux 采样 RSS，Windows 采样工作集。`-Xmx` 只限制 Java 堆，不能当作进程总内存。测试客户端、代理和子服要分开预算。需要长测时用 `--soak` 替换 `--seconds=1800`。详见 [验收方法](../docs/26-第八阶段部署与验收.md)。
