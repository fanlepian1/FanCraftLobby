[配置 Wiki](README.md) · [开服指南](../README.md)

# 用 Velocity 接入 Paper 和 Fabric

**查默认配置**　[连接端口](reference.md#network) · [转发、指令冷却和扩展信任](reference.md#security) · [Velocity 服务器目录](reference.md#proxy)

本例按同机部署编写，所有进程共享回环网络。玩家只连接 Velocity。大厅固定绑定 127.0.0.1，在不同容器中这个地址通常指向各自容器。若代理和大厅不能共享回环网络，请先解决私有网络连通性，避免把后端直接暴露到公网。

| 实例 | 示例地址 | 从发布包复制什么 |
| --- | --- | --- |
| Velocity 入口 | 公网游戏端口 25565 | `velocity/plugins/FanCraftVelocity-1.0.1.jar` 放到代理 plugins |
| lobby | 127.0.0.1:25566 | 独立启动 `lobby/FanCraftLobby-1.0.1.jar` |
| survival | 127.0.0.1:25567 | `paper/plugins/FanCraftBridge-Paper-1.0.1.jar` 放到 Paper plugins |
| fabric | 127.0.0.1:25568 | `fabric/mods/FanCraftBridge-Fabric-1.0.1.jar` 放到 Fabric 服务端 mods |
| 节点控制连接 | 127.0.0.1:25580 | 由 FanCraftVelocity 提供，禁止对公网开放 |

发布包不附带 Velocity、Paper 或 Fabric 服务端本体。先准备各端运行环境，按各项目要求完成初始化，再停服配置。大厅、代理插件与 Paper 桥使用 Java 25。首次联调建议所有游戏端先使用 Minecraft 1.21.11。仅有一个子服时删掉下面两份配置中不用的节点，并同步移除选服菜单相应按钮。

## 1. 代理登记地址

在已有的 `velocity.toml` 中**修改对应字段**，不要重复粘贴同名节。前面三项属于顶层，放在第一个方括号节之前。保留本机其他端口、安全及性能配置。清理默认 forced-hosts 中指向不存在服务器的示例。

```toml
online-mode = true
player-info-forwarding-mode = "modern"
forwarding-secret-file = "forwarding.secret"

[servers]
lobby = "127.0.0.1:25566"
survival = "127.0.0.1:25567"
fabric = "127.0.0.1:25568"
try = ["lobby"]

[advanced]
bungee-plugin-message-channel = false
```

这是正版登录示例。认证在代理完成，第三方认证或皮肤站需另配代理侧方案。`forwarding.secret` 中的值用于验证代理转发的玩家身份，下文称为**转发密钥**。按 [Velocity 转发指南](https://docs.papermc.io/velocity/player-information-forwarding/) 和 [后端安全指南](https://docs.papermc.io/velocity/security/) 配置防火墙和入口限制。

要把门内玩家送到可用的子服，可按[传送门示例](travel.md)指定节点或服务器组。组传送由代理按权限和可用性筛选，再按[路由策略](network.md)分配。大厅 `--local` 模式不能转服。

## 2. 代理配置节点目录

创建或编辑代理目录 `plugins/fancraft/servers.yml`。这里配置名称、顺序和接入策略。实际游戏地址仍从 velocity.toml 读取。以下完整示例用 LOCAL 明确列出允许参与的节点，启用两个状态桥。

```yaml
port: 25580
mode: LOCAL
lobby: lobby
waiting: []
wait-seconds: 60
recovery-batch: 5
routing: {survival: LEAST}
permission-groups: []
chat-servers: []
chat-filter: []
groups: {}
servers:
  lobby: {name: 主大厅, visible: false, bridge: REQUIRED}
  survival: {name: 生存服, group: survival, order: 1, bridge: REQUIRED}
  fabric: {name: 模组服, group: survival, order: 2, bridge: REQUIRED}
```

| 选项 | 作用 |
| --- | --- |
| `mode` | LOCAL 只用手写目录。默认 MERGE 在代理注册表基础上叠加 YAML。DISCOVERY 用注册表发现节点 |
| `bridge` | REQUIRED 要求控制连接健康。AUTO 允许桥失联时继续依据基本探测判断。DISABLED 关闭增强采集。大厅和等待节点必须用 REQUIRED |
| `visible`、`permission` | 前者控制公开目录，后者要求代理上的转服权限节点。请同时限制代理自带的转服命令及其他插件入口 |
| `group`、`groups` | 前者指定子服类别，后者可按类别设置代理权限，如 `groups: {survival: fcl.play.survival}` |
| `waiting` | 备用大厅 ID 列表，最多四个。每个都要单独部署并登记。无备用时保持 []。wait-seconds 为 5～600 秒 |
| `chat-servers` 和 `chat-filter` | 跨服聊天节点和过滤词，默认均为空。启用时还需配置大厅频道并在代理授予 fcl.chat.global，详见[跨服频道](messages.md#跨服频道) |
| `permission-groups` | 仅用于同步玩家权限。如填写 [supporter]，代理检查 fcl.group.supporter，大厅对应组也要设置 proxy 为 true。见 [权限组](players.md) |

若暂不装子服桥，可将对应子服的 bridge 改为 DISABLED，省去该子服的节点令牌和控制变量。身份转发仍须配置。不要把 `last` 用作子服 ID。目录修改可在代理控制台运行 `fclnet check` 和 `fclnet reload`。端口、大厅、等待链、环境变量与 Velocity 本体配置变更请安排重启。

## 3. 分清两种密钥并注入环境变量

**转发密钥**由 Velocity 与游戏后端共享。**节点令牌**只在代理和对应节点之间共享，用于上报状态。每个节点用独立的随机令牌，不能互相复用，也不能用转发密钥代替。令牌为 32～128 位字母、数字、下划线或连字符。Linux 可每次执行 `openssl rand -hex 32` 生成一个。

在面板或服务管理器中按进程分别设置环境变量。下表的 A、B、C 代表三份不同的随机值，不能直接填单个字母。程序读取的是进程环境，单独创建 .env 文件不会自动生效。

| 进程 | 需要设置的环境变量 |
| --- | --- |
| Velocity | `FCL_TOKEN_LOBBY` = A，`FCL_TOKEN_SURVIVAL` = B，`FCL_TOKEN_FABRIC` = C |
| 大厅 | `FCL_NODE_ID` = lobby，`FCL_NODE_TOKEN` = A，`FCL_FORWARDING_SECRET` = forwarding.secret 的实际内容 |
| Paper 状态桥 | `FCL_NODE_ID` = survival，`FCL_NODE_TOKEN` = B |
| Fabric 状态桥 | `FCL_NODE_ID` = fabric，`FCL_NODE_TOKEN` = C |

在大厅和每个装桥的子服上另设 `FCL_CONTROL_URI=ws://127.0.0.1:25580`。换端口须同时改 servers.yml。代理侧令牌名由节点 ID 转大写并将连字符改成下划线。不要在日志、截图、公开仓库中放实际密钥。

### Linux 上临时启动一个正式大厅

如果使用 Bash 且没有管理面板，先让代理和子服带着各自的环境变量运行。然后进入大厅 JAR 目录，按下面方式设置**当前终端**的变量。把路径替换成大厅进程有权读取的转发密钥文件。提示输入时粘贴与代理 FCL_TOKEN_LOBBY 配对的令牌。不要在同一个终端继续启动其他节点。

```bash
export FCL_NODE_ID=lobby
export FCL_CONTROL_URI=ws://127.0.0.1:25580
FCL_FORWARDING_SECRET="$(cat /srv/velocity/forwarding.secret)"
export FCL_FORWARDING_SECRET
read -rsp '大厅节点令牌 ' FCL_NODE_TOKEN
echo
export FCL_NODE_TOKEN
java -jar FanCraftLobby-1.0.1.jar
```

这个例子对应第 5 步的大厅启动命令，只需启动一次。长期运行时建议通过服务管理器为每个进程注入独立的变量，避免终端断开后丢失配置。

## 4. 配置子服身份转发

只对已经限制为代理可访问的后端操作。两端的 `server.properties` 分别设置 `server-ip=127.0.0.1`、对应的 server-port 和 `online-mode=false`。代理继续负责身份验证。

- **Paper 1.21.11**　在 `spigot.yml` 关闭 settings.bungeecord。在 `config/paper-global.yml` 设置 `proxies.velocity.enabled` 为 true、`proxies.velocity.online-mode` 与代理一致、`proxies.velocity.secret` 为转发密钥的实际内容。不要把节点令牌填在这里。
- **Fabric**　安装与游戏版本匹配的 Fabric API，并另外安装兼容的 FabricProxy-Lite，在 `config/FabricProxy-Lite.toml` 的 secret 中填入转发密钥。FanCraftBridge 只提供状态，不负责转发登录。Fabric 桥在 [25 个版本的单服验证](../docs/results/fabric-1.0.1.json) 中使用同一 JAR。[版本与 Java 对照](../docs/29-Fabric多版本桥.md)列出了具体范围。26.x 子服与 1.21.11 大厅间的客户端协议兼容需另外解决。

## 5. 启动与验收

1. 确认大厅已初始化且本机测试实例已停止。先启动代理，观察 `CONTROL ready`。再启动子服和大厅。大厅目录执行 `java -jar FanCraftLobby-1.0.1.jar`，正式启动不加 `--local`。
2. 大厅应显示 `auth=VELOCITY`。等待两个探测周期，再在大厅控制台执行 `fcl diagnostics`。启用 REQUIRED 时检查 survival、fabric 是否为 `READY/AUTHENTICATED`。只看到代理登录成功不代表控制连接已就绪。
3. 客户端连接代理的 25565，用 `/servers` 分别进入两台子服。更改 ID 后别忘了调整 [选服动作和变量](interactions.md)。若仅有大厅在线而选服数据未知，先看 `network=disabled` 或 `network=stale`，再查令牌和控制地址。
4. 已装桥的子服可创建空文件 `plugins/FanCraftBridge/maintenance`（Paper）或 `config/fancraft/maintenance`（Fabric）通知代理维护。结束后移除该标记，等待探测恢复。

跨机子服需要 WSS 反向代理和单独的游戏网络访问控制。控制通道只接受回环地址上的明文 ws。详见 [控制链路与等待服说明](../docs/23-第五阶段跨服.md)。
