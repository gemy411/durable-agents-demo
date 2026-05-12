package com.example.tools

import com.example.tools.ToolRegistry.tools
import com.example.tools.proto.*
import com.sun.beans.introspect.PropertyInfo

class ToolsServiceImpl : ToolsService {
    override suspend fun ListTools(message: ListToolsRequest): ListToolsResponse {
        println("[tools-service] ListTools -> ${ToolRegistry.tools.size} tools")
        return ListToolsResponse {
            tools = ToolRegistry.tools.values.map { t ->
                ToolInfo {
                    name = t.name
                    PropertyInfo.Name.description = t.description
                    inputSchemaJson = t.inputSchemaJson
                    outputSchemaJson = t.outputSchemaJson
                }
            }
        }
    }

    override suspend fun ExecuteTool(message: ExecuteToolRequest): ExecuteToolResponse {
        val tool = ToolRegistry.tools[message.name]
        if (tool == null) {
            println("[tools-service] ExecuteTool(name=${message.name}) -> err=unknown")
            return ExecuteToolResponse { error = "unknown tool: ${message.name}" }
        }
        return try {
            val result = tool.execute(message.argsJson)
            println("[tools-service] ExecuteTool(name=${message.name}) -> ok")
            ExecuteToolResponse { resultJson = result }
        } catch (e: Throwable) {
            println("[tools-service] ExecuteTool(name=${message.name}) -> err=${e.message}")
            ExecuteToolResponse { error = e.message ?: e::class.simpleName ?: "error" }
        }
    }
}
