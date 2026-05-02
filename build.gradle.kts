plugins {
    kotlin("jvm") version "2.3.20" apply false
    kotlin("plugin.serialization") version "2.3.20" apply false
    id("org.jetbrains.kotlinx.rpc.plugin") version "0.11.0-grpc-187" apply false
}

allprojects {
    group = "com.example"
    version = "1.0.0"
    repositories {
        mavenCentral()
        maven("https://redirector.kotlinlang.org/maven/kxrpc-grpc")
    }
}
