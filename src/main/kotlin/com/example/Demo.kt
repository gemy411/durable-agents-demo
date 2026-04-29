package com.example

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
sealed class Events {
    @Serializable
    data class UserInput(val input: String) : Events()
    @Serializable
    data class AssistantResponse(val response: String) : Events()
    @Serializable
    data class ToolUsed(val name: String) : Events()
}
@Serializable
data class State(
    val userCanSend: Boolean,
    val assistantRunning: Boolean,
    val toolsUsed: Boolean,
    val userMessages: List<String>,
    val assistantMessages: List<String>,
)
val eventsFile = File("events.jsonl")

fun appendEvent(event: Events) {
    eventsFile.appendText(Json.encodeToString(event) + "\n")
}

fun clearEvents() = eventsFile.writeText("")
fun List<Events>.reduce() = State(
    userCanSend = this.last() is Events.AssistantResponse,
    assistantRunning = this.any { it is Events.AssistantResponse },
    toolsUsed = this.any { it is Events.ToolUsed },
    userMessages = this.filterIsInstance<Events.UserInput>().map { it.input },
    assistantMessages = this.filterIsInstance<Events.AssistantResponse>().map { it.response },
)
fun readEvents(): List<Events> =
    if (eventsFile.exists())
        eventsFile.readLines().filter { it.isNotBlank() }.map { Json.decodeFromString(it) }
    else emptyList()

suspend fun main() {
    val initial = readEvents()
    if (initial.isEmpty()) println("no state") else println("State: ${initial.reduce()}")
    println("Commands: u=user message, a=assistant message, t=tool used, q=quit")
    while (true) {
        val line = readlnOrNull() ?: break
        when (line.trim()) {
            "u" -> appendEvent(Events.UserInput("hello")).also { println("Added user message") }
            "a" -> appendEvent(Events.AssistantResponse("hi there")).also { println("Added assistant message") }
            "t" -> appendEvent(Events.ToolUsed("dummy_tool")).also { println("Added tool use") }
            "q" -> break
            else -> println("Unknown command: $line")
        }
        val events = readEvents()
        println("State: ${events.reduce()}")
    }
}
