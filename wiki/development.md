# 从源码构建和测试

[Wiki 首页](README.md) · [写独立扩展](sdk.md) · [性能测试](performance.md) · [设计记录](../docs/README.md)

只改欢迎语、物品、地图或选服菜单时，直接改[实例配置](reference.md)即可。需要改变服务端行为或修复问题时，从 [v1.0.1 的 Release](https://github.com/fanlepian1/FanCraftLobby/releases/tag/v1.0.1) 下载 **Source code (zip)** 并解压。需要保留 Git 历史也可以运行以下命令。

```sh
git clone https://github.com/fanlepian1/FanCraftLobby.git
cd FanCraftLobby
git switch -c my-lobby v1.0.1
```

## 先跑通一次构建

在能看到 `settings.gradle.kts` 的目录中，确认 `java -version` 和 `javac -version` 都是 25，`node --version` 是 24，并能执行 `curl --version`。若本机有多个 JDK，请将 JAVA_HOME 和 PATH 指向同一份 JDK。Gradle Wrapper 会下载固定版本的 Gradle，首次构建还需访问依赖仓库。Windows PowerShell 把 `./gradlew` 换成 `.\gradlew.bat`，Linux 解压后若提示权限不足可执行 `chmod +x gradlew`。

```sh
node works/version.mjs
./gradlew check assemble stage
node --test works/acceptance/report.test.mjs works/release100/map.test.mjs
node works/features/release.mjs --current
node works/perf18/verify.mjs --current
```

| 命令 | 预期结果 |
| --- | --- |
| version | 打印根项目的版本号，本版为 1.0.1 |
| check、assemble、stage | 各模块测试通过，生成大厅、桥、扩展以及测试客户端 |
| node --test | 检查性能报告判定和地图导入边界 |
| release | 在 `build/distributions/` 生成完整 ZIP、核心 JAR 和 `SHA256SUMS.txt`，仅写本地文件 |
| verify | 在 `cache/perf18/` 解压新包，核对文件、配置样例、文档链接，编译 SDK 并检查命令行 |

Linux 可在 `build/distributions/` 执行 `sha256sum -c SHA256SUMS.txt`，Windows 用 `Get-FileHash .\FanCraftLobby-1.0.1.zip -Algorithm SHA256` 对照校验文件。要实际进服，请把 ZIP 解压到空目录，按[开服指南](../README.md#1-直接开服)操作。

## 找到要改的模块

| 需求 | 从这里看 |
| --- | --- |
| 启动、游戏内事件、玩家交互 | `lobby/bootstrap`，默认玩法文件位于 `src/main/resources/hub/` |
| 核心组件与配置、存储 | `lobby/kernel`、`lobby/services`，基础默认文件位于后者的 `src/main/resources/defaults/` |
| 变量、动作和条件 | `lobby/engine` |
| 事件接口和示范实现 | `lobby/api`、`extensions/gsit`、`extensions/ip2region` |
| 代理与子服桥 | `velocity`、`common/protocol`、`bridge/paper`、`bridge/fabric` |
| 模拟玩家、测试报告 | `benchmarks/load`、`works/acceptance` |

例如改了动作条件，可以先执行 `./gradlew :lobby:engine:test`，再跑上面的全部构建步骤。改动配置时一起更新默认文件、对应测试和[配置速查表](reference.md)。若校验提示某个配置与文档不符，用新 JAR 在空目录执行 `--init` 并比对该文件。

改动扩展接口时另跑下面两行。在 Windows PowerShell 中宿主路径同样支持 `$PWD`。

```sh
./gradlew -p works/ops17/template --offline clean build "-PfclHost=$PWD/build/distributions/FanCraftLobby-1.0.1.jar"
node works/ops17/verify.mjs
```

这一步会运行独立的测试实例。性能测试另见[双轮复测](performance.md)。不要将生产密钥、地图、玩家数据库或真实日志上传到仓库。

## GitHub Actions

1. 打开 [Test and build](https://github.com/fanlepian1/FanCraftLobby/actions/workflows/build.yml)。推送到 main 或打开、更新拉取请求会自动测试和构建。也可以点 **Run workflow** 选择分支，保留 `publish` 未勾选。
2. 进入本次运行的 Summary 页，在 **Artifacts** 下载 `FanCraftLobby-版本号` 工件并解压一层。里面的 ZIP 才是完整发行包。构建工件保留 14 天，`junit` 测试结果保留 7 天。失败时展开首个红色步骤看日志。
3. 有仓库写权限的维护者需要发版时，先更新项目、组件描述、测试脚本、示例与文档的版本，准备 `docs/releases/v版本号.md`。在 main 手动执行，勾选 `publish`。测试通过后，独立的发布任务下载并校验本次工件，创建草稿，核对附件摘要再公开。已存在的同名标签或 Release 会阻止发布。
4. [50-player benchmark](https://github.com/fanlepian1/FanCraftLobby/actions/workflows/performance.yml) 独立手动运行。可以选择 60、180 或 1800 秒。只上传性能报告，不创建 Release。

在自己的分叉仓库运行时，请从该仓库的 Actions 页面进入。工作流的发布目标是运行它的仓库。
