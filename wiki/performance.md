# 性能排查与发布前验收

**查默认配置**　[玩家能看多远](reference.md#performance)

[Wiki 首页](README.md) · [运维与回退](operations.md) · [1.0.0 Debian 实测基线](../docs/38-正式发布与部署验收.md)

## 玩家反馈卡顿时

在大厅控制台连续执行以下命令，不带斜线。

```text
fcl health
fcl timings
fcl diagnostics
```

`rollingTicks` 最多 1,200 刻，在 20 TPS 下约为最近一分钟。P99 表示按耗时从小到大排序后，至少 99% 的刻在该时间内完成。至少收集 100 刻且 P99 超过 40 ms 时，健康检查显示 `WARN` 和原因 `p99`。监控刚启动或重新启用时会重新积累样本。没有样本时显示 `n/a`。留意 `rollingMaxMs`、`over40` 和 `over50`，个别卡顿可能不会推高 P99。

| 指标 | 排查方向 |
| --- | --- |
| npcInputMaxMs | NPC 注视、交互、菜单与玩家输入 |
| hologramMaxMs | 个人全息牌数量、动态行、排行榜、刷新间隔 |
| displayMaxMs | 计分板刷新、Tab 名称排序与可见性 |
| secondMaxMs | 每秒执行的任务、区域和周期更新 |

这四项是上次 `fcl sample` 后各任务单次执行的最大毫秒数，包含等待大厅锁的时间。它们可能来自不同刻，不能相加。想看接下来 10 秒的峰值，可先执行一次 `fcl sample`，等 10 秒后执行 `fcl timings`。前者清空分桶与任务峰值，保留滚动统计。后者只读。压测脚本在运行时，请勿手动插入 `fcl sample`。

如果各项峰值都很低但仍有长刻，请同时检查 GC 暂停、CPU 争用、地图区块加载和外部扩展。单独更改一项配置，然后用相同输入复测。个人全息动画按玩家错开刷新，同一玩家同周期的行保持同步，不同玩家看到的动画帧可能不同。

## 没有测试机时用 GitHub Actions

在自己有运行权限的仓库打开 Actions，选择 **50-player benchmark**，点 Run workflow。先选择 60 秒，保留 `strict` 关闭。结束后下载页面底部的 `performance-运行编号` 工件，打开 `report.json`，检查 `localBudget.passed` 和 `localBudget.issues`。默认绿色只表示脚本完成。勾选 `strict` 才会因超出预算而失败。

测试使用生成的地图和共享运行器，不需要生产环境密钥。若要判断自己的机器能否承载 50 人，请在目标机器的隔离目录用地图副本按下面的方法复测。

## 复现 50 人动态场景

使用 JDK 25 和 Node.js 24。在发布包解压根目录操作。使用源码时先构建并执行 Gradle 的 `stage` 任务。源码中的 Node.js 脚本在 `works/acceptance/`，Java 分析器在 `works/perf18/Hotspots.java`。测试在当前目录的 `cache/acceptance/trial-*` 下启动隔离实例。避免与正式服或其他压测争抢 CPU。

1. 执行第一轮，记下首行打印的实际目录。
2. 用第一轮的 `worlds/candidate` 作为第二轮地图。将下面的 `trial-ONE`、`trial-TWO` 替换为实际目录名，等上一轮退出后再运行下一条命令。
3. 用两个报告做一致性检查。

```sh
node sdk/acceptance/run.mjs --dynamic --seconds=60 --strict
node sdk/acceptance/run.mjs --dynamic --seconds=60 --strict --fixture=cache/acceptance/trial-ONE/worlds/candidate
node sdk/acceptance/gate.mjs cache/acceptance/trial-ONE/report.json cache/acceptance/trial-TWO/report.json
```

`--strict` 在单轮本地预算失败时返回非零退出码。查看 `report.json` 的 `localBudget.issues`，执行中断还需检查原始日志。门槛为满载 P99 上界 ≤40 ms、平均刻耗时 ≤10 ms、TPS ≥19、全程采样峰值 ≤380 MiB。验收还检查交互、降级、错误、采样间隔和资源回收。报告采用每刻向上取整的 0.1 ms 直方图，最后一桶以实际最大耗时为上界，数值可能略高于控制台的滚动读数。

`gate.mjs` 至少需要两次独立、串行、各满载 60 秒以上的动态测试。保留 GSit 和 IP2Region 两个扩展。若工作目录有 `cache/features/test.xdb`，各轮必须保持内容一致。工具比对地图、程序、负载、平台与 JVM 参数，并检查重连和清场。任何一轮失败均返回非零退出码。不要用不同轮次的平均数掩盖超标。即使输出 `localPassed: true`，仍须逐项确认 `caveats`。

## 深入分析长刻

单独复测时加 `--profile`，将录制限制在测试环境。采样本身有开销，带 JFR 的报告无法通过本地预算检查。以下命令从采样记录取出满载期起止时间，只汇总这部分数据。把 `trial-PROFILE` 替换成实际目录名。

```sh
node sdk/acceptance/run.mjs --dynamic --seconds=45 --profile
node -e "const rows=require('node:fs').readFileSync(process.argv[1],'utf8').trim().split('\n').map(JSON.parse);console.log(rows.find(x=>x.phase==='steady-start').time,rows.filter(x=>x.phase==='steady').at(-1).time)" cache/acceptance/trial-PROFILE/samples.jsonl
java sdk/acceptance/Hotspots.java cache/acceptance/trial-PROFILE/server.jfr START_MS END_MS
```

最后一条命令的两个时间参数使用上一条输出的数字。执行样本会统计调用栈上的方法，分配量按最近的大厅方法估算。只分享已检查的汇总结果。原始录制和日志可能包含运行环境、路径或玩家信息。

## 核验代理服的滚动日志

从本次启动开始保留含 `READY` 的主日志。通过已有的控制台管理工具每秒发送一次 `fcl sample`，不要同时运行其他采样任务。结束后按时间从早到晚传入同一次启动的主日志文件，避免混入审计、告警日志或重复的分卷。示例中的归档文件名需要按实际替换。

```sh
node sdk/acceptance/audit.mjs --strict lobby/logs/archive/2026-12-21.0.log.gz lobby/logs/latest.log
```

只查看汇总可以省略 `--strict`。开关开启时，要求恰好一次启动、Velocity 转发、RSS、完整健康采样、连续满载 30 分钟并满足刻耗时和内存预算。将开关换成 `--soak` 会将连续满载要求提高到 24 小时。重启、采样缺口、格式损坏或不健康的样本会中断统计，无法拼接长测。工具不会验证玩家身份、地图来源和实际业务行为，请单独记录。

## 上线前

在目标 Debian 主机用真实地图**副本**和安全出生点执行[30 分钟稳态及 24 小时测试](operations.md#复测自己的内存预算)。Linux 查看 RSS，Windows 查看工作集。对照 GC 后的堆、常驻内存趋势与清场资源。另需验证真实 Velocity 登录、切服、回厅、权限和维护回退。脚本的回环客户端不会经过正式代理。保留旧 Leaf 入口与同版本数据备份，按[验收标准](../docs/13-测试与验收标准.md)决定是否切流。
