rootProject.name = System.getenv("ProductName") ?: "Suwayomi-Server"

include("server")
include("server:i18n")
include("server:server-config")
include("server:server-config-generate")

include("AndroidCompat")
include("AndroidCompat:Config")

// YN -->
include("core")
project(":core").projectDir = file("../../core")
// YN <--

enableFeaturePreview("TYPESAFE_PROJECT_ACCESSORS")
