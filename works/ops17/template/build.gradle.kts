plugins { java }

version = "1.0.0"
java { toolchain { languageVersion.set(JavaLanguageVersion.of(25)) } }

// The host contains the API and its exact Minestom build. Never shade these classes.
val host = file(providers.gradleProperty("fclHost").orElse("../../lobby/FanCraftLobby-0.17.0.jar").get())
require(host.isFile) { "Set -PfclHost=/path/to/FanCraftLobby-0.17.0.jar" }
dependencies { compileOnly(files(host)) }
tasks.compileJava { options.encoding = "UTF-8" }
tasks.jar {
    duplicatesStrategy = DuplicatesStrategy.FAIL
    isPreserveFileTimestamps = false
    isReproducibleFileOrder = true
}
