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
