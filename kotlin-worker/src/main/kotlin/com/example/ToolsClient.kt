package com.example

import com.example.tools.proto.*
import kotlinx.rpc.grpc.client.GrpcClient
import kotlinx.rpc.withService

class ToolsClient(host: String) {
    private val client: GrpcClient
    private val service: ToolsService

    init {
        val parts = host.split(":")
        val h = parts[0]
        val p = parts.getOrNull(1)?.toInt() ?: 50051
        client = GrpcClient(h, p) { credentials = plaintext() }
        service = client.withService<ToolsService>()
    }

    suspend fun listTools(): List<ToolInfo> =
        service.ListTools(ListToolsRequest { }).tools

    suspend fun executeTool(name: String, argsJson: String): ExecuteToolResponse =
        service.ExecuteTool(ExecuteToolRequest {
            this.name = name
            this.argsJson = argsJson
        })
}
