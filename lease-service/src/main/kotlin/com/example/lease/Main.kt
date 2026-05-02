package com.example.lease

import com.example.lease.proto.LeaseService
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import kotlinx.rpc.grpc.ktor.server.grpc
import kotlinx.rpc.registerService

fun main() {
    val impl = LeaseServiceImpl()
    embeddedServer(Netty, port = 8080) {
        grpc(port = 50051) {
            services {
                registerService<LeaseService> { impl }
            }
        }
    }.start(wait = true)
}
