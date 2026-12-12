plugins { alias(libs.plugins.kotlin.jvm) }
kotlin { jvmToolchain(17) }
dependencies {
    api(project(":hearth-core"))
    implementation(project(":desktop-media"))
    implementation("androidx.datastore:datastore-preferences-core:1.1.7")
    implementation(libs.kotlinx.serialization.json)
    implementation("org.apache.commons:commons-compress:1.28.0")
    implementation("org.xerial:sqlite-jdbc:3.50.3.0")
    runtimeOnly("org.slf4j:slf4j-api:1.7.36")
    testImplementation(kotlin("test-junit"))
    testImplementation(libs.kotlinx.coroutines.test)
}
