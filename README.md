# FanCraftLobby

基于 Minestom 的 Minecraft Java 版群组大厅。支持只读 Anvil 地图、NPC、全息文字、菜单、快捷栏、计分板和 Tab。玩家由 Velocity 认证并转入 Paper 或 Fabric 子服。

**0.8.0 Dev** 面向测试环境。Windows 替代地图下，50 个协议客户端持续交互 180 秒，主大厅进程工作集峰值为 164.93 MiB。真实地图、Debian RSS 与 24 小时稳定性仍待验收。

## 快速开始

从 [Releases](https://github.com/fanlepian1/FanCraftLobby/releases) 下载开发包。使用 Java 25，在解压后的 `lobby` 目录执行以下命令进行本机隔离测试。

```sh
java -jar FanCraftLobby-0.8.0.jar --init
java -jar FanCraftLobby-0.8.0.jar --check
java -jar FanCraftLobby-0.8.0.jar --world-check
java -jar FanCraftLobby-0.8.0.jar --local
```

测试客户端为 Minecraft Java 1.21.11。正式接入时移除 `--local`，按[跨服部署说明](docs/23-第五阶段跨服.md)配置 Velocity modern 转发和各节点凭据。IP2Region 需要另行提供 XDB 数据库。

## 从源码构建

使用 JDK 25、curl 和 Gradle Wrapper。生成开发包还需 Node.js 24。Windows 将第一条命令中的 `./gradlew` 换为 `.\gradlew.bat`。

```sh
./gradlew check assemble stage
node --test works/acceptance/report.test.mjs
node works/features/release.mjs --v08
```

产物位于 `build/distributions/`。大厅、代理、Paper 和 Fabric 构件按平台分别安装。

[文档索引](docs/README.md) · [配置与扩展](docs/25-第七阶段运维与扩展.md) · [部署、测试与回退](docs/26-第八阶段部署与验收.md)
