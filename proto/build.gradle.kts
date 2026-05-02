plugins {
    kotlin("jvm")
    id("org.jetbrains.kotlinx.rpc.plugin")
}

dependencies {
    api("org.jetbrains.kotlinx:kotlinx-rpc-grpc-core:0.11.0-grpc-187")
    api("org.jetbrains.kotlinx:kotlinx-rpc-protobuf-core:0.11.0-grpc-187")
}

rpc {
    protoc()
}
