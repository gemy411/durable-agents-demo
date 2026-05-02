plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    application
}

dependencies {
    implementation(project(":proto"))
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.11.0-rc01")
    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.8.1")
    implementation("org.jetbrains.kotlinx:kotlinx-rpc-grpc-server:0.11.0-grpc-187")
    implementation("org.jetbrains.kotlinx:kotlinx-rpc-grpc-ktor-server:0.11.0-grpc-187")
    implementation("io.ktor:ktor-server-core:3.0.3")
    implementation("io.ktor:ktor-server-netty:3.0.3")
    implementation("io.grpc:grpc-netty:1.68.1")
}

application {
    mainClass.set("com.example.lease.MainKt")
}

tasks.jar {
    manifest { attributes["Main-Class"] = "com.example.lease.MainKt" }
    from(configurations.runtimeClasspath.get().map { if (it.isDirectory) it else zipTree(it) })
    duplicatesStrategy = DuplicatesStrategy.EXCLUDE
}
