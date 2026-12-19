import java.util.zip.ZipFile

plugins { `java-library` }

dependencies {
    implementation(project(":common:protocol"))
    implementation("org.yaml:snakeyaml:2.5")
    implementation(project(":lobby:kernel"))
    implementation(project(":lobby:services"))
    implementation(project(":lobby:engine"))
    implementation("net.minestom:minestom:2026.05.17-1.21.11")
    implementation("org.slf4j:slf4j-api:2.0.18")
    implementation("ch.qos.logback:logback-classic:1.5.32")
}

tasks.register<Jar>("serverJar") {
    archiveBaseName.set("FanCraftLobby")
    destinationDirectory.set(rootProject.layout.buildDirectory.dir("distributions"))
    manifest.attributes(
        "Main-Class" to "cn.fancraft.lobby.bootstrap.Main",
        "Implementation-Version" to project.version,
        "Enable-Native-Access" to "ALL-UNNAMED",
        "Multi-Release" to "true"
    )
    from(sourceSets.main.get().output)
    val libraries = configurations.runtimeClasspath.get()
    dependsOn(libraries)
    from({ libraries.map { zipTree(it) } }) {
        exclude("module-info.class", "META-INF/versions/**/module-info.class",
            "META-INF/*.SF", "META-INF/*.DSA", "META-INF/*.RSA", "META-INF/INDEX.LIST")
    }
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}

val verifyServerJar = tasks.register("verifyServerJar") {
    val serverJar = tasks.named<Jar>("serverJar")
    dependsOn(serverJar)
    val artifact = serverJar.flatMap { it.archiveFile }
    inputs.file(artifact)
    doLast {
        ZipFile(artifact.get().asFile).use { zip ->
            val forbidden = listOf("cn/fancraft/bench/", "cn/fancraft/lobby/Poc",
                "cn/fancraft/lobby/Metrics", "org/junit/")
            for (entry in zip.entries()) {
                val name = entry.name
                check(forbidden.none { name.startsWith(it) } && !name.endsWith(".db") && !name.endsWith(".hprof")) {
                    "正式包包含测试类或运行数据 $name"
                }
            }
            for (path in listOf("cn/fancraft/lobby/bootstrap/Main.class", "defaults/config.yml",
                    "META-INF/services/java.sql.Driver", "META-INF/services/org.slf4j.spi.SLF4JServiceProvider")) {
                check(zip.getEntry(path) != null) { "缺少必要文件 $path" }
            }
        }
    }
}
tasks.check { dependsOn(verifyServerJar) }
tasks.test { systemProperty("logback.configurationFile", "logback-preflight.xml") }
