# FanCraftLobby

基于 Minestom 的 Minecraft Java 版群组大厅。支持只读 Anvil 地图、NPC、全息文字、菜单、快捷栏、计分板和 Tab。玩家由 Velocity 认证并转入 Paper 或 Fabric 子服。

**0.13.0 Dev** 面向测试环境。新增[玩家档案、偏好、称号、继承权限组与 Velocity 授权同步](docs/32-玩家管理与权限.md)，可在[展示系统](docs/31-展示系统.md)中使用[共享条件与变量](docs/30-动作条件与变量.md)。[同一个 Fabric 桥 JAR](docs/29-Fabric多版本桥.md) 支持 Minecraft 1.20.1～1.21.11 和 26.1～26.4.1，涵盖 Java 17、21、25。大厅仍运行 1.21.11，桥不负责客户端协议转换。真实地图、Debian RSS 与 24 小时稳定性仍待验收。

## 快速开始

按下文从源码构建，或从 [Releases](https://github.com/fanlepian1/FanCraftLobby/releases) 下载已发布版本。使用旧版时请同步替换命令中的版本号。使用 Java 25，在解压后的 `lobby` 目录执行以下命令进行本机隔离测试。

```sh
java -jar FanCraftLobby-0.13.0.jar --init
java -jar FanCraftLobby-0.13.0.jar --check
java -jar FanCraftLobby-0.13.0.jar --world-check
java -jar FanCraftLobby-0.13.0.jar --local
```

测试客户端为 Minecraft Java 1.21.11。正式接入时移除 `--local`，按[跨服部署说明](docs/23-第五阶段跨服.md)配置 Velocity modern 转发和各节点凭据。IP2Region 需要另行提供 XDB 数据库。

## 从源码构建

使用 JDK 25、curl 和 Gradle Wrapper。生成开发包还需 Node.js 24。Windows 将第一条命令中的 `./gradlew` 换为 `.\gradlew.bat`。

```sh
./gradlew check assemble stage
node works/players/verify.mjs
node works/display/verify.mjs
node works/gui/verify.mjs
node --test works/acceptance/report.test.mjs
node works/features/release.mjs --v13
```

产物位于 `build/distributions/`。大厅、代理、Paper 和 Fabric 构件按平台分别安装。

[文档索引](docs/README.md) · [配置与扩展](docs/25-第七阶段运维与扩展.md) · [部署、测试与回退](docs/26-第八阶段部署与验收.md)
