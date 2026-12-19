# FanCraftLobby 0.1 性能原型

仅用于隔离测试。服务端绑定 **127.0.0.1**，离线模式，无代理认证和生产保护。不要开公网端口、反向代理或替换正式大厅。两个额外进程分别是 Node 编排器和负载 JVM，它们的内存不计入大厅。

## 最快复现

环境为 x64 Windows 或 Linux、JDK 25、Node.js 22+。JAVA_HOME 指向 JDK 25。以下命令从项目根目录或压测包解压根目录执行。源码构建需联网，已构建的 zip 可以跳过 Gradle。

- Windows 源码构建：`.\gradlew.bat bundle`
- Debian 源码构建：`sh gradlew bundle`
- 生成 `build/poc/lib/` 和 `build/distributions/FanCraftLobby-poc-0.1.0.zip`。运行期间不要清理或重建该目录。

```sh
node works/poc/run.mjs A 3 1800 fullA3
node works/poc/summary.mjs fullA3
```

参数依次为组别、区块视距、50 人稳定窗口秒数和本轮唯一标识。输出位于 `cache/poc/<标识>/`。同一标识不可覆盖，重测请另取名称。可设置 FCL_PORT 改变回环端口，默认 28351。请在隔离机器上串行复测。Ctrl+C 会停止子进程，该轮标为不完整。

| 组 | 初始堆 | 最大堆 | GC |
|---|---:|---:|---|
| A | 64 MiB | 160 MiB | Serial |
| B | 64 MiB | 192 MiB | Serial |
| C | 64 MiB | 192 MiB | G1 |

允许视距 3/4/5。所有组使用 ActiveProcessorCount=4，影响 JVM 并发决策，不是 CPU 配额。实体可视距离为 2 个区块。可选第五参数 compact 仅作额外实验，限制编译层级、编译线程和栈，不用于基准组。默认不触发自动降级。短测例 `node works/poc/run.mjs A 3 15 smoke1`，不满 30 分钟仅作功能检查。

正式窗口之前有空载、10/20/30 人阶梯与预热。主窗口额外 3 秒用于确保相邻采样首尾差覆盖要求。时长参数至少 60 秒时，之后还有分散、返回、退出 20 人再补齐、全退及冷却。1800 秒一轮总用时约 38 分钟。24 小时另跑 `A 3 86400 soakA3`。单轮不代表整个矩阵通过。

## 地图

默认程序化生成石质广场、四种铺砖、灯柱。中心 (8.5,65,8.5)，无完整地图装饰。以下命令生成独立 Anvil 替代世界（需 JDK，并且 cache/poc 已存在），17×17 区块，中央广场、外围建筑。已有目录会报错，不覆盖。

```sh
mkdir -p cache/poc
java --enable-native-access=ALL-UNNAMED -cp "build/poc/lib/*" works/poc/Fixture.java cache/poc/anvil-fixture
FCL_WORLD=cache/poc/anvil-fixture node works/poc/run.mjs A 3 60 anvilA3
node works/poc/summary.mjs anvilA3
```

测试真实地图时，FCL_WORLD 指向包含 `region/r.*.*.mca` 的**离线世界副本**。FCL_X、FCL_Y、FCL_Z 为整型出生坐标，X/Z 自动加 0.5。请选开阔安全的地面。编排器将 region 文件复制到本轮目录、记录 SHA-256 后读入，须预留磁盘容量。不要传运行中的世界。只测试 Minestom 的区块加载，不导入独立 entities 目录、玩家档案或完整世界规则。检查出生区域是否确实命中有效区块，缺失区块可能表现为空。压测路径不会绕障。

## 负载与边界

- 固定候选 Minestom 2026.05.17-1.21.11，协议 774。客户端与服务端运行于不同 JVM，使用本机 TCP、原生握手、协议压缩、KeepAlive、传送确认、区块流与回执。客户端只解析负载需要的字段，不做渲染与寻路。
- 15 个 Mannequin 玩家外观实体、10 个村民、20 组各 4 行 TextDisplay。每秒更新其中 20 行和 Tab、10 行侧边栏中的动态行。5 个共享 54 格菜单、5 个快捷栏物品。未测试签名皮肤、个性化观察者特效或真实假玩家连接。
- 每人约每 50 ms 上报一次位置与朝向，周期跳跃。集中期绕中心 NPC 半径约 2.2 格活动，每 160 步右键、翻 1～4 页、选择并关闭。选择后本地 ActionBar 回执，不执行真实跨服。分散期移动至多个半径、触发区块加载；此时不以 NPC 点击量判定通过。
- 启动、交互、区块卸载与回收是专用原型逻辑。没有完整模块、代理、数据库、访问控制或业务持久化。不能把结果直接用于承诺正式版容量。

## 结果解释

- `run.json` 记录参数与结束状态；`server.log` 和 `client.log` 记录运行日志。Java 25 下 Minestom 可能发出 Unsafe 兼容性警告。
- `samples.csv` 为服务端每约 1.05 秒采样。resident 是 Linux 的 /proc/self/status VmRSS 或 Windows x64 WorkingSetSize，统一以字节保存。heap、committed、meta、direct 是 JVM 分项字节数，direct 仅为 BufferPoolMXBean，不能代表全部原生分配。cpuNs 与 GC 次数及时间是累计量。tickUs 是逐 tick 微秒耗时，首行可能含预热。
- `client.csv` 记录已就绪、异常、传输与区块包数量。下载量按压缩帧有效载荷累计，不含帧长头与 TCP/IP 开销。`summary.json` 生成阶段统计。MSPT 和 TPS 排除各阶段首行之前的 tick；超限时间按采样间隔估算，不捕获瞬时峰值。
- `loadValid` 需完整运行、50 人持续在线并在过去两秒内活跃、没有客户端异常或异常采样间隔，且服务端事件总量达到下限。不是每个玩家每次动作成功率的证明。`fullWindow` 至少 1800 秒，`belowTarget` 对照 P95 ≤380 MiB，`tickTarget` 对照 TPS ≥19.8、平均 MSPT ≤10、P99 ≤40。均需人工复核峰值与回落。
- Windows 工作集与 Debian RSS 不等价。目标机还要测代理、整机、真实地图与原 Leaf 负载对照。没有这些条件时只报告局部结论。
