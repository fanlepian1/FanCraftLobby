# Debian 与 MCSManager 开服

**查默认配置**　[大厅身份和人数](reference.md#base) · [连接端口](reference.md#network) · [转发、指令冷却和扩展信任](reference.md#security)

[配置索引](README.md) · [地图](world.md) · [Velocity](velocity.md) · [复测与排错](performance.md)

本页按已有 Leaf 大厅、Velocity 及子服都在同一台机器上的情况说明。先建独立实例，在玩家仍能使用原大厅时完成验证。

## 准备新实例

1. 从 [1.0.1 发布页](https://github.com/fanlepian1/FanCraftLobby/releases/tag/v1.0.1) 下载 ZIP 和 `SHA256SUMS.txt`。在下载目录运行下方命令核对 ZIP。只部署大厅时也可单独下载大厅 JAR。
2. 新建独立运行目录，把包内 `lobby/` 的内容放在其下。检查目录中直接有 `FanCraftLobby-1.0.1.jar`。别把原服的 `plugins/`、数据库、启动参数或玩家档案复制进来。
3. 使用 Java 25。若面板内有多套 JDK，把下文的 `java` 换成所选 JDK 的 `bin/java` 绝对路径。建议使用仅对本实例目录有写权限的账户。
4. 在新实例目录执行初始化命令。面板也可把它临时设为启动命令，执行成功后进程会自行退出。不要为一次性命令开启自动重启。

```sh
grep '  FanCraftLobby-1.0.1.zip$' SHA256SUMS.txt | sha256sum -c -
```

```sh
java -version
java -jar FanCraftLobby-1.0.1.jar --init
```

## 与原大厅并行验证

默认端口 25566 可能已被旧大厅占用。用 `ss -ltn` 检查可用端口，例如 25576。在 `configs/network.yml` 改 `port: 25576`，在 `config.yml` 改 `server-id: lobby-test`。保持回环监听，避免登录入口绕过代理。

先按[地图迁移](world.md)导入已保存的地图副本。遇到旧版锁链方块，见[离线转换](world.md#旧版锁链方块)。NPC、菜单、权限和动作需要分别配置。先验证文件和出生区域。

```sh
java -jar FanCraftLobby-1.0.1.jar --check
java -jar FanCraftLobby-1.0.1.jar --world-check
java -jar FanCraftLobby-1.0.1.jar --doctor --local
```

如需运行隔离测试，可在上述命令通过后加 `--local` 启动本机模式。该模式仅用于回环直连测试。正式接入 Velocity 时移除此参数。

## 接入代理

按[跨服配置](velocity.md)使用匹配版本的组件。给测试节点分配独立的后端名称、控制节点 ID 和令牌，在测试入口限制访问。实际环境变量由服务管理器注入。对于上面的 `lobby-test`，代理侧令牌变量为 `FCL_TOKEN_LOBBY_TEST`。大厅配置 `FCL_NODE_ID=lobby-test`、对应的 `FCL_NODE_TOKEN`、`FCL_CONTROL_URI` 和转发密钥 `FCL_FORWARDING_SECRET`。将旧大厅保留在现有分流中，确认测试节点的代理地址、控制目录和本地 ID 一致。

下面的启动命令沿用 Debian 50 人测试的主要 JVM 参数。按实际地图、视距和扩展复测后调整内存。面板若已指定堆参数，避免重复传入。

```sh
java -XX:ActiveProcessorCount=4 -Xms64m -Xmx160m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -XX:CICompilerCount=2 -Xss512k -jar FanCraftLobby-1.0.1.jar
```

面板停止命令填 `stop`。启动后确认 `auth=VELOCITY`，依次执行 `fcl health`、`fcl timings`、`fcl diagnostics`。堆以外还有线程栈、元空间和直接内存，实例总内存限额应留有余量。Linux 可用下面的命令看大厅进程的 RSS 和本次启动峰值，把 PID 换成实际进程号。

```sh
grep -E '^(VmRSS|VmHWM):' /proc/PID/status
```

用真实客户端分别验证正版和第三方皮肤站登录、皮肤、出生点、菜单、NPC、切服、回厅与权限。确认维护窗口和旧配置备份后再调整分流。如有异常，先将代理入口恢复到旧大厅，再停止新实例，保留日志和数据库副本排查。
