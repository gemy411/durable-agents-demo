package com.example.tools

import com.example.tools.proto.ToolsService
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import kotlinx.rpc.grpc.ktor.server.grpc
import kotlinx.rpc.registerService

fun main() {
    val impl = ToolsServiceImpl()
    println("[tools-service] starting grpc on :50051 with ${ToolRegistry.tools.size} tools")
    embeddedServer(Netty, port = 8080) {
        grpc(port = 50051) {
            services {
                registerService<ToolsService> { impl }
            }
        }
    }.start(wait = true)
}
