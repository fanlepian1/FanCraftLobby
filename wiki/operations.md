[配置 Wiki](README.md) · [开服指南](../README.md)

# 日常运维与故障排查

**查默认配置**　[日志详细程度](reference.md#logger) · [玩家数据和停服保存](reference.md#storage) · [转发、指令冷却和扩展信任](reference.md#security) · [可选模块](reference.md#modules)

## 开服前的三项检查

首次安装先运行 `--init`。下列命令均在独立的大厅运行目录执行。

```sh
java -jar FanCraftLobby-1.0.1.jar --check
java -jar FanCraftLobby-1.0.1.jar --doctor --local
java -jar FanCraftLobby-1.0.1.jar --world-check
```

第一条编译核心配置和玩法配置。第二条检查目录、剩余空间和扩展描述。正式部署去掉 `--local`，在与服务进程相同的环境中运行，额外检查转发密钥是否设置、控制地址、节点标识和令牌格式。第三条核对地图。doctor 不加载第三方代码，不连接实际代理，不检测端口是否被占用。

| 提示 | 处理方向 |
| --- | --- |
| missing-forwarding-secret | 检查 security.yml 中 secret-env 指向的环境变量，勿把实际值贴到工单 |
| control-disabled | 如需选服，按 [Velocity 部署](velocity.md)设置控制地址与节点令牌 |
| invalid-control-endpoint | 远程使用 WSS，本机明文仅支持 127.0.0.1。地址不能带账号、查询、片段或百分号编码路径 |
| node-id-mismatch | 核对 FCL_NODE_ID 与大厅 server-id |
| unresolved-extensions | 检查白名单、JAR 命名、入口和强依赖 |
| low-disk、read-only | 检查运行目录的写权限与磁盘，低于 512 MiB 会提示空间不足 |

## 配置缺项或从旧版升级

先保留整个运行目录副本，停服后用新 JAR 预览。

```sh
java -jar FanCraftLobby-1.0.1.jar --plan
java -jar FanCraftLobby-1.0.1.jar --repair
java -jar FanCraftLobby-1.0.1.jar --check
```

`--plan` 只列可能变化的文件。核对清单后再运行 `--repair`，它会补齐缺失的受管文件、核心配置的缺失根键，并把 security v1 迁到 v2。已有键、注释和自定义权限不重写。已有玩法文件不会自动填入示例菜单、NPC 或动作。已有 shared 自定义目录时也不强行加入默认示例。如果版本不明、YAML 有误或跨文件引用无效，会拒绝安装。

写入前会校验候选配置并备份旧文件。输出中的 previous 是备份 ID，unchanged 表示无需写入。损坏或不完整的旧配置可能无法直接通过恢复校验，请保留整目录副本。在线可执行 `fcl config plan` 和 `fcl config repair`，后者只更新磁盘。执行 `fcl config diff` 后再决定重载还是重启。

## 改配置时怎样防止误操作

在大厅控制台操作。先执行 `fcl config backup`，记录输出的 32 位备份 ID。**备份读取磁盘里的文件**，因此先备份再改动。快照位于 `data/backups/config/`。

| 改动 | 如何生效 |
| --- | --- |
| 只改 NPC、聊天、权限或计分板 | 先执行 `fcl config check` 和 `fcl config diff`，再按需执行 `fcl reload npc`、`fcl reload chat`、`fcl reload permissions` 或 `fcl reload scoreboard` |
| 传送点、区域或移动策略 | 分别用 `fcl reload travel`、`fcl reload region`、`fcl reload movement`。一起改动引用时用 `fcl reload`。发布会取消正在等待的传送，玩家需离开再走入传送门 |
| 只改公告或翻译 | 执行 `fcl reload announcement`，用 `fcl announce guide` 试发已有模板。`fcl reload messages` 管理基础欢迎语，聊天反馈用 `fcl reload chat` |
| 只改一个菜单 | `fcl reload menu servers` 只发布选服页。修改多个菜单或入口用 `fcl reload menu` |
| 多个模块相互引用 | 一起修改，检查后执行 `fcl reload changed`，只处理有变化的组。没有变化时直接返回。完整 `fcl reload` 还会通知旧扩展刷新 |
| 已经发布成功但想撤销 | 执行 `fcl reload rollback` 切回上一版活动配置。仅保留一个历史快照，再执行一次会切回。不会改磁盘，重启前请修复源文件 |
| 端口、人数、视距、地图、保护、初始显隐、扩展 JAR | `fcl config diff` 可判断受管配置是否需重启。扩展 JAR 和扩展自己的配置需要单独检查 |
| Velocity 目录或令牌 | 按 [跨服配置](velocity.md) 协调重启对应进程 |

校验失败时先看控制台的文件名和字段名。`REJECTED` 表示本次发布未生效，磁盘中的错误仍需修复。要恢复菜单，执行 `fcl config restore <备份ID> menu`，替换尖括号及其中内容。恢复所有受管配置把 menu 改成 all。出现 `disk-only` 后再做检查、差异比对和重载或重启。若恢复需要删除新文件，先将冲突文件移出受管目录。

执行 `fcl diagnostics`，对比发送前后的 `chats`、`chatBlocked`、`privateMessages`、`globalChats`、`ignored` 和 `notices`。`noticeQueued` 统计进入等待队列的次数，`noticeDropped` 增长时检查同屏竞争、等待超时和接收条件。排查步骤见[聊天与公告](messages.md)。

通过 `fcl diagnostics` 核对 `warps`、`regions`、`regionVisits`、`transfers`、`travelDenied` 和 `launches`。装饰总数、当前加载数与跳过数分别看 `decorations`、`artLoaded`、`artSkipped`。`transfers` 统计大厅内提交的传送，跨服结果看代理日志。

## 升级、备份与回退

1. 执行 `fcl maintenance on`，在代理端确认停止分流并转移玩家。输入 `stop`，等待 `STOPPED`。不要同时启动两个指向同一目录的进程。
2. 停服后备份整个运行目录，尤其是 `config.yml`、`configs/`、`modules/`、`worlds/`、`data/` 和 `extensions/`。另存代理和子服配置，密钥单独安全备份。不要把数据库、日志或备份提交到公开仓库。
3. 在副本上替换同版本组件。升级到 1.0.1 时，若使用官方 GSit 或 IP2Region，请将其 JAR 一并换成 1.0.1 并移走旧 JAR，保留各自配置目录。`--init` 补缺失文件，不覆盖已有自定义配置。旧 security v1 升级可执行 `java -jar FanCraftLobby-1.0.1.jar --migrate`，然后执行 `--check` 和 `--world-check`。迁移命令不导入 Paper 插件数据。
4. 先隔离测试，再用正式入口检查权限、位置、菜单和跨服。核对维护状态，验收通过后恢复分流。若升级失败，先停服并恢复配套的旧程序和数据。地图单独回退见 [换图](world.md)。

## SQLite 备份与恢复

正式服数据库是 `data/fancraft.db`，本机测试是 `data/local-test.db`。两者完全分开，控制台始终操作当前数据库。配置备份和数据库备份分别进行。

### 在线备份

在大厅控制台依次执行，替换下方的 ID。

```text
fcl db check
fcl db backup
fcl db list
fcl db verify <ID>
```

备份前提交在线时长并等待已入队操作完成，再通过独立 SQLite 连接创建一致性副本。备份会占用磁盘和 I/O，建议低峰执行。数据快照不会包含之后发生的变更。不要只复制在线数据库的主文件。

记录 `DB BACKUP id=` 后的 32 位 ID。将 `data/backups/sqlite/fancraft/<ID>/` 整个目录复制到独立存储，测试服用 local-test。目录中的 snapshot.db 和 sha256 必须一起保留。列表只显示最近 20 项，不会自动删除旧备份。校验和可发现意外损坏，恢复时仍应使用可信来源。

### 停服恢复

1. 开维护，转移玩家，正常执行 stop，确认原进程已退出。保留最新数据副本。
2. 将目标备份放回对应目录，先验证，再恢复。命令中把 BACKUP_ID 换成实际值。下面以正式库为例，演练本机库时每行末尾都加 `--local`。

```sh
java -jar FanCraftLobby-1.0.1.jar --db-list
java -jar FanCraftLobby-1.0.1.jar --db-verify BACKUP_ID
java -jar FanCraftLobby-1.0.1.jar --db-restore BACKUP_ID
java -jar FanCraftLobby-1.0.1.jar --db-check
```

3. 确认 schema、玩家数量及抽样档案后再开放。停服状态下也可用 `--db-backup` 制作快照。
4. 恢复时先检查摘要、SQLite 完整性、外键和核心表结构。原库、WAL、SHM 和 journal 如存在会保存在同一备份根下的 previous-* 目录。原库本身可能已损坏，不能将此目录当成已验证快照。
5. 若恢复中途断电，`data/fancraft.restore` 或 `data/local-test.restore` 会阻止下一次启动。先完整复制 data，按标记中的目录名核对旧文件是否全部移入 previous-*。在隔离副本内使用完整、已验证的快照恢复并执行检查，确认一致后再整体替换。切勿将旧 WAL 与新库混用或直接删除生产标记启动。

## 状态、审计和游戏内检查

- `fcl timings` 查看最近 1,200 刻的 P95、P99、最长一刻、超过 40 和 50 毫秒的刻数，以及各类定时任务的耗时峰值。它不会清空采样。至少收集 100 刻后，P99 超过 40 ms 时健康检查会带上 `p99`。详见[性能排查](performance.md)。
- `fcl health` 打印健康原因、TPS、驻留内存、写队列、配置代次和档案缓存统计。Windows 显示工作集，Linux 显示 RSS。刚启动时 TPS 可能显示 n/a。storage 表示出现存储错误，先开维护并保留数据库。pressure 或 queue 持续出现时检查视距、任务和磁盘。
- `fcl extensions` 显示强依赖、软依赖、服务、资源和隔离信息。使用 `fcl diagnostics export` 将运行统计、待发布文件、最近一次重载失败类别与剩余空间导出到 logs/reports。分享前先检查节点名、扩展名等环境信息。
- 给可信管理组授予 `fcl.ops.inspect` 后，可以在游戏里用 `/fcl ops health`、`/fcl ops check`、`/fcl ops diff`、`/fcl ops extensions`。这些入口只读。检查在后台执行，返回前复核在线会话与权限。安全模式不启用游戏内检查。
- `logs/latest.log` 保留普通运行信息，单卷 16 MiB，历史 7 天、128 MiB。警告和错误另写 `logs/warnings.log`，单卷 4 MiB，历史 7 天、32 MiB。`logs/audit.log` 单独记录配置操作、维护切换、数据库操作、部分管理和权限拒绝，单卷 4 MiB，历史 30 天、64 MiB。压缩历史位于 logs/archive，启动时也执行过期清理。诊断导出和数据备份需自行管理保留周期。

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

使用完整发布包和 JDK 25、Node.js 24。在**解压根目录**运行下列命令，脚本在 `cache/acceptance/` 新建独立目录。不要在正式服满载时同时压测。

```sh
node sdk/acceptance/run.mjs --dynamic --seconds=60 --strict
```

有真实地图副本时，再用实际路径与安全出生点替换以下示例。目录指向 region 的父目录。脚本会布置标准交互场景，需确保周围区块完整、地形合适。

```sh
node sdk/acceptance/run.mjs --dynamic --map=/srv/test/lobby-copy --spawn=8.5,65,8.5 --seconds=1800 --strict
```

加上 `--strict` 后，脚本在本地预算超标时以非零状态退出。按[双轮复测教程](performance.md)检查结果是否稳定。查看输出目录的 report.json，重点看 allStagesPeakMiB、steady.memory、steady.tick、badSamples 和 notes。Linux 采样 RSS，Windows 采样工作集。`-Xmx` 只限制 Java 堆，不能当作进程总内存。测试客户端、代理和子服要分开预算。需要长测时用 `--soak` 替换 `--seconds=1800`。详见 [验收方法](../docs/26-第八阶段部署与验收.md)。
