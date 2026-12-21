[配置 Wiki](README.md) · [开服指南](../README.md)

# 基础配置

**查默认配置**　[大厅身份和人数](reference.md#base) · [连接端口](reference.md#network) · [玩家能看多远](reference.md#performance) · [欢迎语和系统提示](reference.md#messages) · [可选模块](reference.md#modules) · [转发、指令冷却和扩展信任](reference.md#security) · [玩家数据和停服保存](reference.md#storage) · [日志详细程度](reference.md#logger)

下面列出新目录执行 `--init` 后的默认值。想快速试改，只需修改已有文件里的值。`config.yml` 和 `configs/` 是两个不同位置。

## 端口、容量与内存

| 文件 | 字段及默认值 | 服主如何选择 |
| --- | --- | --- |
| `config.yml` | `server-id: lobby` | 小写字母开头，最多 32 位，允许小写字母、数字、连字符。建议与 Velocity 注册名、节点 ID 保持一致 |
| `config.yml` | `max-players: 50` | 1～50，控制该大厅实例的容量 |
| `configs/network.yml` | `port: 25566` | 1024～65535，固定监听 127.0.0.1。修改后一起改代理后端地址 |
| `configs/performance.yml` | `chunk-view-distance: 3` | 区块半径 2～10。优先用 3 验证出生区，远景不足再逐格增加 |
| 同上 | `entity-view-distance: 2` | 实体追踪半径 1～10 个区块。NPC 或全息牌在远处消失时先检查此项 |

以上修改均需重启。同机开第二个大厅时使用独立运行目录、端口、节点 ID 和令牌。降低视距可以减少同时加载的区块，但也会缩短建筑和实体的可见距离。调整后按 [内存复测步骤](operations.md) 对照。

## 欢迎语与日志

`configs/messages.yml` 完整示例。每条 1～256 个字符，默认欢迎动作从此处读取纯文本。彩色欢迎标题或声音请在 [共享动作](interactions.md) 中配置。

```yaml
config-version: 1
welcome: "欢迎 {name}，这是你第 {visits} 次来到星港。"
denied: "你没有执行此操作的权限。"
maintenance: "大厅维护中，请稍后再试。"
```

控制台执行 `fcl reload messages`。想给其他玩家显示进出提示，另改 [聊天模块](players.md)。

`configs/logger.yml` 的 `level` 支持 TRACE、DEBUG、INFO、WARN、ERROR。日常保持 INFO。排错时临时改 DEBUG 并执行 `fcl reload logger`，完成后调回。对外分享日志前移除地址、身份信息和密钥。

## 可选模块与安全

- `configs/modules.yml` 默认 `welcome`、`monitor`、`status` 均为 true，分别控制入厅欢迎、监测和状态查询。status 依赖 monitor。`failure-limit: 3` 是模块失败阈值，可设 1～100。修改文件后重启。运行时用 `fcl modules` 查看实际状态。
- `configs/security.yml` 当前为 `config-version: 2`。`secret-env: FCL_FORWARDING_SECRET` 填环境变量名，密钥值由进程环境注入。`command-cooldown-ms: 150` 允许 0～60000 毫秒，改冷却可用 `fcl reload security`。`trusted-extensions: []` 只列已审查的第三方扩展。改名单或密钥环境变量名后重启。
- 管理员与权限节点集中在 [configs/permissions.yml](players.md)。不要把密码、转发密钥或节点令牌放入此文件。

## 数据存储

`configs/storage.yml` 只调整写入与停服策略，修改需重启。SQLite 随大厅提供。

| 字段 | 默认值 | 范围与作用 |
| --- | --- | --- |
| `queue-size` | 512 | 128～8192，等待处理的存储任务容量 |
| `checkpoint-seconds` | 30 | 5～600 秒，在线时长等数据的检查点间隔 |
| `shutdown-seconds` | 15 | 5～120 秒，正常关闭时等待存储收尾的时间 |

使用 `stop` 停服后再复制 `data/`。`fcl config backup` 只备份受管配置，不会备份数据库或地图。
