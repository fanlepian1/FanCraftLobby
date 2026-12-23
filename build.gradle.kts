plugins { base }

group = "cn.fancraft"
version = "1.0.1"

// Use a distinct name so bundled dependencies keep their own license files.
subprojects {
    tasks.withType<Jar>().configureEach {
        from(rootProject.file("LICENSE")) {
            into("META-INF")
            rename { "LICENSE-FanCraftLobby" }
        }
    }
}

val adapters = listOf(project(":velocity"), project(":bridge:paper"), project(":bridge:fabric"))
val protocol = project(":common:protocol")
val official = listOf(project(":extensions:gsit"),project(":extensions:ip2region"))
val core = listOf("api", "kernel", "services", "engine", "bootstrap").map { project(":lobby:$it") } + adapters + protocol + official
configure(core) {
    group = rootProject.group
    version = rootProject.version
    apply(plugin = "java-library")
    repositories { mavenCentral() }
    extensions.configure<JavaPluginExtension> { toolchain.languageVersion.set(JavaLanguageVersion.of(25)) }
    tasks.withType<JavaCompile>().configureEach {
        options.encoding = "UTF-8"
        options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror"))
    }
    dependencies {
        "testImplementation"("org.junit.jupiter:junit-jupiter-api:5.13.4")
        "testRuntimeOnly"("org.junit.jupiter:junit-jupiter-engine:5.13.4")
        "testRuntimeOnly"("org.junit.platform:junit-platform-launcher:1.13.4")
    }
    tasks.withType<Test>().configureEach {
        useJUnitPlatform()
        jvmArgs("--enable-native-access=ALL-UNNAMED")
    }
    dependencyLocking { lockAllConfigurations() }
}
// The Fabric bridge embeds protocol classes. Both must load on 1.20.1's Java 17 VM.
configure(listOf(protocol,project(":bridge:fabric"))) {
    extensions.configure<JavaPluginExtension> {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    tasks.named<JavaCompile>("compileJava") { options.release.set(17) }
}
tasks.named("check") { dependsOn(core.map { it.tasks.named("check") }) }
tasks.named("assemble") { dependsOn(":lobby:bootstrap:serverJar") }

// Pin exact platform builds. The server APIs never enter the distributable plugins.
fun platform(name: String, url: String, sha: String): FileCollection {
    val file = file("cache/network/$name.jar")
    val prepare = tasks.register("verify_$name") {
        doLast {
            file.parentFile.mkdirs()
            if (!file.exists()) {
                val tmp = temporaryDir.resolve("download.jar")
                check(ProcessBuilder("curl", "-fsSL", "--retry", "2", url, "-o", tmp.absolutePath)
                    .inheritIO().start().waitFor() == 0)
                tmp.copyTo(file)
            }
            val hash = java.security.MessageDigest.getInstance("SHA-256").digest(file.readBytes())
            check(java.util.HexFormat.of().formatHex(hash).equals(sha, true)) { "SHA-256 mismatch: $name" }
        }
    }
    return files(file).builtBy(prepare)
}
val velocityApi = platform("velocity", "https://fill-data.papermc.io/v1/objects/fe53021f3168322cb6cb68f78699866fd098df3c306e4359847a10b0d02689ef/velocity-3.4.0-SNAPSHOT-563.jar",
    "fe53021f3168322cb6cb68f78699866fd098df3c306e4359847a10b0d02689ef")
val paperApi = platform("paper-api", "https://artifactory.papermc.io/ui/api/v1/download/universe/io/papermc/paper/paper-api/1.21.11-R0.1-SNAPSHOT/paper-api-1.21.11-R0.1-20261212.192922-92.jar",
    "C577B181C11A8674310E56C92A91E31C010B7F04C9BD10B91C3BE18374401070")
val loader = platform("fabric-loader", "https://maven.fabricmc.net/net/fabricmc/fabric-loader/0.18.4/fabric-loader-0.18.4.jar",
    "EA300B841949A290641DB8C137E3DA205462A089A7472D8F1657179FD23BCF4A")
val ws = platform("websocket", "https://repo.maven.apache.org/maven2/org/java-websocket/Java-WebSocket/1.6.0/Java-WebSocket-1.6.0.jar",
    "EAE29213E4F16515639C28957200F011B3967FFFCADA1962CF0255D24919C22F")
protocol.dependencies {
    "api"(ws)
    "compileOnly"("com.google.code.gson:gson:2.14.0")
    "testImplementation"("com.google.code.gson:gson:2.14.0")
}
configure(adapters) {
    dependencies {
        "implementation"(protocol)
        "compileOnly"(velocityApi)
        "testImplementation"(velocityApi)
        if (name == "paper") "compileOnly"(paperApi)
        if (name == "fabric") "compileOnly"(loader)
    }
    tasks.withType<JavaCompile>().configureEach { options.compilerArgs.add("-Xlint:-classfile") }
    val artifact = when (name) {
        "velocity" -> "FanCraftVelocity"
        "paper" -> "FanCraftBridge-Paper"
        else -> "FanCraftBridge-Fabric"
    }
    val pluginJar = tasks.named<Jar>("jar") {
        archiveBaseName.set(artifact)
        destinationDirectory.set(rootProject.layout.buildDirectory.dir("distributions"))
        val libs = configurations.getByName("runtimeClasspath")
        dependsOn(libs)
        from({ libs.map { zipTree(it) } }) { exclude("META-INF/**", "module-info.class") }
        duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    }
    rootProject.tasks.named("assemble") { dependsOn(pluginJar) }
}

val ipLibrary = platform("ip2region", "https://repo.maven.apache.org/maven2/org/lionsoul/ip2region/2.7.0/ip2region-2.7.0.jar",
    "382603EB3BFF74BB70913F29F7A620AB006851B4867A41CBD78B77A00FD2EF69")
val minecraft = "net.minestom:minestom:2026.05.17-1.21.11"
project(":lobby:api").dependencies { "compileOnly"(minecraft) }
configure(official) {
    dependencies {
        "compileOnly"(project(":lobby:api"))
        "compileOnly"(minecraft)
        "testImplementation"(project(":lobby:api"))
        "testImplementation"(minecraft)
        if (name == "ip2region") "implementation"(ipLibrary)
    }
    val artifact = if (name == "gsit") "FCL-GSit" else "FCL-IP2Region"
    val output = tasks.named<Jar>("jar") {
        archiveBaseName.set(artifact)
        destinationDirectory.set(rootProject.layout.buildDirectory.dir("distributions"))
        val libs = configurations.getByName("runtimeClasspath")
        dependsOn(libs)
        from({ libs.map { zipTree(it) } }) { exclude("META-INF/**", "module-info.class") }
    }
    rootProject.tasks.named("assemble") { dependsOn(output) }
}
tasks.named("assemble") { dependsOn(":lobby:api:jar") }

val modules = listOf(project(":lobby:poc"), project(":benchmarks:load"))
configure(modules) {
    apply(plugin = "java")
    repositories { mavenCentral() }
    extensions.configure<JavaPluginExtension> {
        toolchain.languageVersion.set(JavaLanguageVersion.of(25))
    }
    tasks.withType<JavaCompile>().configureEach { options.encoding = "UTF-8" }
    dependencies {
        "implementation"("net.minestom:minestom:2026.05.17-1.21.11")
        "runtimeOnly"("org.slf4j:slf4j-simple:2.0.17")
    }
}

val stage = tasks.register<Sync>("stage") {
    into(layout.buildDirectory.dir("poc/lib"))
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
    modules.forEach { module ->
        from(module.configurations.getByName("runtimeClasspath"))
        from(module.tasks.named("jar"))
    }
}

tasks.register<Zip>("bundle") {
    from("LICENSE")
    archiveFileName.set("FanCraftLobby-poc-0.1.0.zip")
    destinationDirectory.set(layout.buildDirectory.dir("distributions"))
    from(stage) { into("build/poc/lib") }
    from("works/poc") { include("*.mjs", "Fixture.java", "README.md"); into("works/poc") }
}
