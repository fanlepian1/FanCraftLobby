[配置索引](README.md) · [Velocity 部署](velocity.md) · [传送门](travel.md)

# 群组服选服与跨服消息

**查默认配置**　[Velocity 服务器目录](reference.md#proxy) · [箱子菜单和选服页](reference.md#menu) · [聊天、私聊和防刷屏](reference.md#chat)

先按 [Velocity 部署](velocity.md)完成地址注册、身份转发和节点认证。升级时先备份，停服后一起替换大厅、代理插件与子服桥。旧代理无法处理新组请求。服务器目录会拒绝未知配置键，先在副本上检查旧配置。未经配置的跨服消息默认关闭。

## 让两个子服共用一个入口

下面是代理的 `plugins/fancraft/servers.yml` 示例。假设两个子服提供相同玩法，玩家可以任选一台。若存档或模组要求不同，建议使用不同组或直接指定子服。组分配不会同步背包、地图或存档。

```yaml
port: 25580
mode: LOCAL
lobby: lobby
waiting: []
wait-seconds: 60
recovery-batch: 5
routing: {survival: BALANCED}
groups: {}
servers:
  lobby: {visible: false, bridge: REQUIRED}
  survival: {name: 生存一服, group: survival, order: 1, weight: 2, limit: 40, bridge: REQUIRED}
  fabric: {name: 生存二服, group: survival, order: 2, weight: 1, limit: 20, bridge: REQUIRED}
permission-groups: []
chat-servers: []
chat-filter: []
```

在大厅的 `modules/shared/lobby.yml` 已有的 `actions` 下加入一行。将菜单按钮或 NPC 点击操作指向这个动作，再执行大厅控制台 `fcl reload`。

```yaml
  fcl:action/play: ["connect:group:survival"]
```

[区域传送门](travel.md)可以直接用 `portal: {type: group, target: survival, countdown: 2s}`。固定目的地用 `connect:fabric`。上次成功到达的子服用 `connect:last`。指定节点不可用时会提示失败，避免把玩家送到另一个存档。

| 路由策略 | 适合场景 | 选择规则 |
| --- | --- | --- |
| LEAST | 容量接近的多个分服，默认策略 | 优先人数少的节点 |
| ORDERED | 优先填充一服 | 按 order 从小到大选择 |
| BALANCED | 容量或性能差异明显 | 优先选择 `(当前人数 + 在途人数 + 1) / (有效容量 × weight)` 最低的节点，容量未知时分母中的容量取 1 |

- 先排除不可见、无权限、协议不符、维护、离线、已满或未就绪的节点。代理在实际连接前复查。平分时按 order、节点 ID 排序。同一代理统计在途转服，当前人数取在线探测与代理实际连接人数中的较大值。后端拒绝登录后不会自动换服重试。
- `weight` 可填 1～100，默认 1。容量差异已经参与 BALANCED 计算，只想按容量分配时保持相同权重。`limit` 是代理人数上限，0 表示不额外限制，最大 100000。桥报告容量为 20 时配 40 仍按 20。
- 组权限可填 `groups: {survival: fcl.play.survival}`。节点可另加 `permission: fcl.play.fabric`，两项都在代理检查。仅允许某些客户端时加 `protocols: [774, 775]`。省略表示不限制。协议号无法判断时不放行有限制的节点。
- `maintenance: true` 禁止新连接。桥报告启用白名单时默认拒绝。节点可加 `whitelist-permission: fcl.play.whitelisted` 让有权限的人尝试登录，最终仍须通过子服自己的白名单。依赖白名单或维护标记时请用 REQUIRED，AUTO 在桥断开后会回退到游戏端口探测。

## 代理运维

以下命令只在 **Velocity 控制台** 执行。先保存旧文件，再修改目录。

| 命令 | 预期结果 |
| --- | --- |
| `fclnet check` | 检查 YAML、节点密钥和是否需要重启，不更改运行状态 |
| `fclnet reload` | 重新读取目录与已注册节点，更新权限、聊天、路由和维护策略。失败时继续使用旧配置 |
| `fclnet status` | 查看节点人数、平台、访问和桥状态、等待及转服人数、在线玩家协议号分布 |

重载不会修改 Velocity 本身的地址注册。更换端口、主大厅、等待列表、密钥或插件时重启。故障时可按顺序配置最多 4 个独立等待大厅。玩家可用 `/fclretry` 手动重试。恢复时每秒自动尝试回厅的批量由 `recovery-batch` 控制，范围 1～50。每个等待节点的超时由 `wait-seconds` 控制，耗尽可用节点后断开并提示。

在 [LuckPerms](https://luckperms.net/download) 等 Velocity 权限提供者中授予代理节点。要把代理权限映射成大厅组，按[玩家与权限](players.md)配置 `permission-groups: [supporter]` 和大厅组 `proxy: true`。用 `lpv user 玩家名 permission set fcl.group.supporter true` 测试，再用 `lpv user 玩家名 permission unset fcl.group.supporter` 撤销测试授权。等下一次权限快照，在大厅执行 `fcl diagnostics` 检查 proxyRoles。代理转服权限和大厅组授权分别配置。

## 展示节点状态

| 占位符 | 含义 |
| --- | --- |
| `%network_online%`、`%network_ready%` | 代理在线玩家数、公开目录中 READY 的节点数 |
| `%group_survival_ready%`、`%group_survival_slots%` | 可用节点数及这些节点的剩余位置总数，不按个人权限扣减 |
| `%group_survival_online%`、`%group_survival_max%` | 组内公开节点人数及有效容量之和，有未知值时显示问号 |
| `%server_fabric_access%`、`%server_fabric_bridge%` | 访问状态与控制连接状态 |
| `%server_fabric_platform%`、`%server_fabric_players%`、`%server_fabric_whitelist%` | 桥报告的平台、在线人数、白名单开关 |
| `%server_fabric_memory%`、`%server_fabric_heaplimit%`、`%server_fabric_age%` | 已用及最大 Java 堆内存，单位 MiB，和采样距今秒数 |

替换示例中的组或节点 ID。桥缺失或心跳过期时增强字段显示问号。堆内存不等于进程 RSS。模板显示的是最近一次目录快照，最终选服会额外检查玩家权限和正在连接的人数。

## 跨服消息

将 `chat-servers` 改成 `[lobby, survival, fabric]`，用 `chat-filter: ["测试过滤词"]` 设置全网过滤。执行 `fclnet check` 和 `fclnet reload`。在大厅启用本地聊天和私聊，按[全局频道](messages.md#跨服频道)设置 global。代理统一限制每条 256 个字符、间隔 1.5 秒、连续重复 10 秒。

| 命令 | 代理授权与效果 |
| --- | --- |
| 大厅 `/global 内容`、子服 `/fclglobal 内容` | 双方需要 `fcl.chat.global` |
| `/fclmsg 玩家名 内容`、`/fclreply 内容` | 双方需要 `fcl.chat.private`，只能联系在线玩家 |
| `/fclprivacy off`、`/fclprivacy on` | 本次连接关闭或重新允许跨服私聊，仍受大厅私聊偏好限制 |
| `/fclignore 玩家名`、`/fclunignore 玩家名` | 额外屏蔽或解除本次连接的跨服消息，最多 32 人。不带名字查看列表 |
| `/fclnotice 内容` | 仅授予管理员 `fcl.chat.announce`。接收方需有 `fcl.chat.global`，遵守公告偏好与屏蔽 |

玩家先进入大厅同步偏好。转服后沿用最近的大厅禁言、隐身、屏蔽和偏好，回厅会重新同步。大厅控制连接不可用时，缺少有效快照的大厅玩家暂停跨服收发。普通子服聊天、原有私聊命令和子服自带禁言插件仍由各服管理。全网敏感词请写到代理，避免只在大厅过滤。

## 多版本客户端

大厅原生版本是 1.21.11。需要协议转换时按 [ViaVersion 安装说明](https://viaversion.com/setup)在代理安装 ViaVersion 和 ViaBackwards。停代理，在 `plugins/viaversion/config.yml` 已有的 `velocity-servers` 中显式加入大厅及等待服协议号，保留其他节点的真实映射，避免首次自动探测前使用错误的默认值。

```yaml
velocity-servers:
  lobby: 774
```

在 5.13.2 组合下测试了 1.20.1、1.20.4、1.21.1、1.21.8、1.21.11 和 26.1 的登录与打开选服菜单。用 `fclnet status` 确认原始协议号，26.1 应显示 775。出现 -1 时检查 ViaVersion API 兼容性。不同协议的物品、对话框、模组握手及实际转服请分别测试。详见[验收记录](../docs/35-群组服与跨服.md)。
