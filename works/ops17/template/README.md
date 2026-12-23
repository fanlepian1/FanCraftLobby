# WelcomeStats

使用 Java 25 和 Gradle 9。在发布包的 `sdk/template` 下执行 `gradle --offline clean build`。宿主 JAR 位于 `../../lobby/`。复制到别处时用 `-PfclHost=/absolute/path/to/FanCraftLobby-1.0.1.jar` 指定它。

将 `build/libs/WelcomeStats-1.0.0.jar` 放入运行目录 `extensions/`。在 `configs/security.yml` 的 trusted-extensions 中追加 WelcomeStats，在权限配置给测试账号授予 `example.stats`。重启后进厅运行 `/welcomestats`。Greeter 只用于演示可选依赖。

示例入口见 `src/main/java/example/WelcomeStats.java`，扩展描述见 `src/main/resources/fclextension.yml`。
