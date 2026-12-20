# FanCraftBridge Fabric 0.10.1 Dev

所有下列 Fabric 独立服务端使用同一份 `FanCraftBridge-Fabric-0.10.1.jar`。无需选择映射或单独编译。只升级子服桥时可保留原有协议 v1 的节点配置。主大厅、Velocity 和 Paper 仍使用原有 Java 25 构建目标。

## 已验证的正式版

| Minecraft Java 版 | 实测 Java | 版本数 | 采样方式 |
|---|---:|---:|---|
| 26.1、26.1.1、26.1.2、26.2、26.3、26.4、26.4.1 | 25 | 7 | 官方方法，平均 Tick 纳秒数换算为毫秒 |
| 1.21、1.21.1～1.21.11 | 21 | 12 | Intermediary，平滑 Tick 毫秒数 |
| 1.20.5、1.20.6 | 21 | 2 | 同上 |
| 1.20.3、1.20.4 | 17 | 2 | 同上 |
| 1.20.1、1.20.2 | 17 | 2 | 早期 Intermediary，Tick 毫秒数 |

版本矩阵使用 Loader 0.20.1 和各游戏版本对应的 Fabric API。详见[逐版本测试结果](results/fabric-0.10.1.json)。另在 1.21.11、Loader 0.18.4 上做了 Velocity 联调。桥本身声明的 Loader 下限为 0.18.4，具体游戏与 Fabric API 可能要求更高的版本。未验证快照、预发布版、未来版本及开发环境的自定义映射。

## 部署

1. 停止 Fabric 子服。备份并移出旧桥，将新 JAR 放进该服的 `mods/`，只保留一份。客户端不需要安装桥。
2. 安装与游戏版本匹配的 Fabric API，桥依赖其中的 `fabric-lifecycle-events-v1`。例如 26.4.1 测试使用 `0.170.0+26.4.1`，26.1 使用 `0.145.1+26.1`。按表选择子服 Java。
3. 按[跨服配置](23-第五阶段跨服.md)设置 `FCL_CONTROL_URI`、`FCL_NODE_ID` 和 `FCL_NODE_TOKEN`。节点 ID 与代理登记的子服名一致。远程连接使用 WSS，令牌由运行环境注入。
4. 启动后检查日志中的 `FanCraftBridge MC` 与采样方法。在大厅运行 `fcl diagnostics`，确认节点为 `AUTHENTICATED` 并收到 TPS。子服每 20 Tick 采样，控制连接每 5 秒发送心跳，超过 12 秒未采样时省略过期数据。空服自动暂停时需留意这一点。
5. 维护标记仍是 `config/fancraft/maintenance`。测试时创建此文件并检查代理看到维护状态，恢复时移除。白名单状态读取实际开关，不读取强制踢出策略。

**玩家登录和转服单独验证。** 桥只上报 TPS、MSPT、堆内存、运行时长、白名单和维护状态。它不转换 Minecraft 协议，也不提供 Velocity 身份转发。跨版本客户端、转发模组及整合包需要分别匹配。1.21.11 大厅连接 26.x 子服的玩家登录链路未在本轮验证。

## 复测

在仓库根目录使用 JDK 25 构建。准备 Node.js 24 和 curl，按需设置 `JAVA17_HOME`、`JAVA21_HOME`、`JAVA25_HOME`。脚本默认使用本机 Windows 的 Zulu 路径。测试前须自行接受 Minecraft EULA，脚本只复用已确认的隔离环境 `cache/network/fabric/eula.txt`。各版本在 `cache/fabric/<版本>/` 生成各自的临时世界，禁止指向生产目录。

```sh
./gradlew --offline check assemble stage
node works/fabric/prepare.mjs
node works/fabric/verify.mjs
node works/fabric/report.mjs
node works/network/verify.mjs --v101 --load
```

首次构建如果本机没有 Gradle 依赖，去掉 `--offline`。prepare 和 verify 也接受空格分隔的游戏版本列表。prepare 下载并校验 Mojang 服务端、Fabric 依赖和固定的 API 文件。verify 最多同时启动四个回环地址上的专用服，使用项目的 Wire 解码心跳，检查实时采样、白名单切换、维护标记及正常关闭。report 核对 25 个结果中的桥 SHA-256 与实际产物。网络测试另需[第五阶段的隔离环境](23-第五阶段跨服.md)。

矩阵使用本地控制通道接收器，无玩家登录。独立网络测试在 1.21.11 覆盖代理认证、重连、50 个客户端、维护拦截、Paper 与 Fabric 转服和等待服恢复。空载采样仅用于验证数据链路，不用于比较各版本的游戏性能。
