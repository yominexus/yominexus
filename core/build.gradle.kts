plugins {
    id(
        libs.plugins.kotlin.jvm
            .get()
            .pluginId,
    )
    id(
        libs.plugins.kotlin.serialization
            .get()
            .pluginId,
    )
    id(
        libs.plugins.ktlint
            .get()
            .pluginId,
    )
}

dependencies {
    api(libs.serialization.json)
    implementation(libs.coroutines.core)
    implementation(libs.kotlinlogging)
    implementation(libs.okhttp.core)

    testImplementation(libs.kotlin.test.junit5)
    testRuntimeOnly(libs.slf4japi)
}

tasks.test {
    useJUnitPlatform()
}
