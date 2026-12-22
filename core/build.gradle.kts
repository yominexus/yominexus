plugins {
    id(
        libs.plugins.kotlin.jvm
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

    testImplementation(libs.kotlin.test.junit5)
    testImplementation(libs.coroutines.core)
}

tasks.test {
    useJUnitPlatform()
}
