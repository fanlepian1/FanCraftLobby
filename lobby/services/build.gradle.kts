plugins { `java-library` }
dependencies {
    api(project(":lobby:api"))
    implementation("org.yaml:snakeyaml:2.5")
    implementation("org.xerial:sqlite-jdbc:3.51.1.0")
    implementation("org.slf4j:slf4j-api:2.0.18")
}
