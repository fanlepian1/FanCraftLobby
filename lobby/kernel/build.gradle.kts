plugins { `java-library` }
dependencies {
    api(project(":lobby:api"))
    implementation("org.slf4j:slf4j-api:2.0.18")
}
