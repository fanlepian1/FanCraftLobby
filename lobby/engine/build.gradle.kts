plugins { `java-library` }
dependencies {
    api(project(":lobby:api"))
    api("net.kyori:adventure-api:5.1.0")
    implementation("net.kyori:adventure-text-minimessage:5.1.0")
    implementation("net.kyori:adventure-text-serializer-legacy:5.1.0")
    implementation("org.yaml:snakeyaml:2.5")
    testImplementation("net.kyori:adventure-text-serializer-plain:5.1.0")
}
