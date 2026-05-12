plugins {
    kotlin("jvm") version "2.3.20"
    kotlin("plugin.serialization") version "2.3.20"
    id("org.jetbrains.kotlinx.rpc.plugin") version "0.11.0-grpc-187"
    application
}

group = "com.example"
version = "1.0.0"

repositories {
    mavenCentral()
    maven("https://redirector.kotlinlang.org/maven/kxrpc-grpc")
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0-rc01")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("org.jetbrains.exposed:exposed-core:1.2.0")
    implementation("org.jetbrains.exposed:exposed-jdbc:1.2.0")
    implementation("org.jetbrains.exposed:exposed-json:1.2.0")
    implementation("org.jetbrains.exposed:exposed-kotlin-datetime:1.2.0")
    implementation("org.postgresql:postgresql:42.7.11")
    implementation("com.zaxxer:HikariCP:6.2.1")
    implementation("org.slf4j:slf4j-simple:2.0.13")

    implementation("org.jetbrains.kotlinx:kotlinx-rpc-grpc-core:0.11.0-grpc-187")
    implementation("org.jetbrains.kotlinx:kotlinx-rpc-protobuf-core:0.11.0-grpc-187")
    implementation("org.jetbrains.kotlinx:kotlinx-rpc-grpc-client:0.11.0-grpc-187")
    implementation("io.grpc:grpc-netty:1.68.1")
}

// Canonical proto contract lives at repo-root `proto/`. Point the kotlinx.rpc
// plugin's proto source set there directly — no staging, no duplicate files.
sourceSets["main"].extensions.getByName<SourceDirectorySet>("proto").apply {
    setSrcDirs(listOf("../proto"))
}
rpc { protoc() }

application { mainClass.set("com.example.DemoKt") }
