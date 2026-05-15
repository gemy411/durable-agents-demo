package com.example.tools

import java.time.Instant

data class Tool(
    val name: String,
    val description: String,
    val inputSchemaJson: String,
    val outputSchemaJson: String,
    val execute: suspend (String) -> String,
)

object ToolRegistry {
    val tools: Map<String, Tool> = listOf(
        Tool(
            name = "echo",
            description = "Returns args unchanged",
            inputSchemaJson = """{"type":"object"}""",
            outputSchemaJson = """{"type":"object"}""",
            execute = { argsJson -> argsJson },
        ),
        Tool(
            name = "now",
            description = "Current UTC timestamp",
            inputSchemaJson = """{"type":"object"}""",
            outputSchemaJson = """{"type":"object","properties":{"now":{"type":"string"}}}""",
            execute = { """{"now":"${Instant.now()}"}""" },
        ),
        Tool(
            name = "executepython",
            description = "Current UTC timestamp",
            inputSchemaJson = """{"type":"object"}""",
            outputSchemaJson = """{"type":"object","properties":{"now":{"type":"string"}}}""",
            execute = { """{"now":"${Instant.now()}"}""" },
        ),

        ).associateBy { it.name }
}
