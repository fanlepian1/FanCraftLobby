[配置索引](README.md) · [安装扩展](extensions.md) · [运维手册](operations.md)

# 开发第一个扩展

**查默认配置**　[扩展描述文件](reference.md#descriptor) · [WelcomeStats 示例扩展](reference.md#sample) · [Greeter 旧接口示例](reference.md#greeter)

发布包的 `sdk/template/` 是一个独立 Java 25 项目。示例 WelcomeStats 统计本次启动以来的进厅次数，提供 `/welcomestats` 和 `joins` 服务。下载源码时模板位于 `works/ops17/template/`。

## 1. 编译和试用

先安装 JDK 25 和 Gradle 9。直接在解压后的发布包根目录运行以下命令。模板只编译引用同包大厅 JAR，包含 FCL API 和匹配的 Minestom。无需下载游戏库或把宿主打进扩展。

```sh
gradle -p sdk/template --offline clean build
```

也可使用本仓库的 Gradle Wrapper。先构建宿主，再指定它的绝对路径。

```sh
./gradlew assemble
./gradlew -p works/ops17/template --offline build "-PfclHost=$PWD/build/distributions/FanCraftLobby-1.0.1.jar"
```

Windows PowerShell 使用 `.\gradlew.bat`。将模板的 `build/libs/WelcomeStats-1.0.0.jar` 复制到单独测试大厅的 `extensions/`。在已初始化的测试目录内做以下操作。

1. 在 `configs/security.yml` 的 `trusted-extensions` 追加 `WelcomeStats`。保持官方扩展名不变。
2. 在 `configs/permissions.yml` 中为测试玩家授权 `example.stats`。隔离的本机副本可临时添加到 `default-permissions`。生产请按[权限手册](players.md)按需授予。
3. 用 `--local` 启动，等到 `EXT WelcomeStats enabled`，在控制台执行 `fcl extensions`，确认能看到 `services=[joins]`。
4. 玩家进入后输入 `/welcomestats`，首次应看到 1。重新进厅计数增加。重启后计数从零开始。
5. 改动扩展自己的 `extensions/WelcomeStats/config.yml` 或 JAR 后请重启。卸载时先停服，移走 JAR 并移除信任项。自己的数据目录单独保留。

试改扩展配置时，在 `extensions/WelcomeStats/config.yml` 中把 `message` 的值换成 `"今日大厅重启后进厅次数"`。重启再进厅，检查命令显示的新前缀。示例扩展有独立版本 1.0.0，大厅为 1.0.1。

## 2. 描述文件

JAR 根目录必须有 `fclextension.yml`，主类需实现 `FCLExtension`，并提供公开无参构造。文件名使用扩展名或扩展名加三段版本号，目录中只保留一份。名称为英文字母开头的 1～40 个字母、数字、下划线或短横线。第三方扩展请避开 FCL- 前缀。

```yaml
name: WelcomeStats
version: 1.0.0
api-version: "0.17"
main: example.WelcomeStats
dependencies: []
soft-dependencies: [Greeter]
```

宿主也接受旧的 `"0.7"` 描述文件。强依赖缺失、无法启用或形成循环时跳过相应扩展。软依赖尽量先加载，缺失时仍可启动。不要把同一名称放到两种列表，也不能依赖自身。用 `--doctor` 检查未解析的白名单项，启动后用 `fcl extensions` 查看实际服务、资源和隔离原因。

## 3. 生命周期与事件

| 阶段 | 扩展应做什么 |
| --- | --- |
| `load(config)` | 检查自己的配置，失败时抛异常。尚不能注册资源 |
| `enable(context)` | 注册命令、监听器、服务、定时任务及释放动作 |
| `READY` | 宿主已开始监听。不要假定 Velocity 控制链路已连接 |
| `JOIN`、`LEAVE` | 通过 `event.player()` 取得 UUID。其他事件的 player 为 null |
| `validateReload(changed)` | 在发布前只读检查变更的模块集合，抛异常会阻止整次发布。此处不能改状态 |
| `RELOADED` | 成功发布后用 `event.changes()` 获取实际变化的模块。原 `reload()` 回调仅对应完整重载 |
| `STOPPING`、`close()` | 宿主停服时按依赖逆序通知。加载失败或运行期被隔离时也可能直接调用 close，清理须可重复 |

在 `enable` 中使用以下接口。监听器句柄可以提前关闭，停用时宿主还会逆序回收注册的资源。每个扩展最多注册 64 项资源，其中秒级任务最多 16 个。

```java
context.listen(EventType.JOIN, event -> joins++);
context.publish("joins", ignored -> Long.toString(joins));
context.every(60, () -> refreshLocalSnapshot());
context.own(() -> closeMyResource());
```

最后两行中的方法由扩展提供。服务使用字符串输入输出，单次各不超过 512 个字符。消费者只能查询显式依赖，先用 `context.services("Greeter")` 检查名称，再用 `context.query("Greeter", "uptime", "")` 取得 Optional。不能假定可选服务始终存在。

回调与大厅逻辑串行执行，禁止同步访问网络、阻塞数据库或长时间持锁。游戏内命令通过 `context.command` 声明权限，高权限操作另用 `context.allowed` 复核。扩展与大厅在同一 JVM 内运行，信任列表无法限制恶意 JAR 的文件或网络访问。仅安装能审查来源的扩展。
