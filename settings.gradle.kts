pluginManagement {
    repositories {
        gradlePluginPortal()
        mavenCentral()
        maven("https://redirector.kotlinlang.org/maven/kxrpc-grpc")
    }
}

rootProject.name = "durable-agents"
include(":proto", ":lease-service", ":app")
