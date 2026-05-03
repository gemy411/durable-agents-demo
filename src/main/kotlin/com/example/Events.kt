package com.example

import kotlinx.serialization.Serializable
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction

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

fun List<Events>.reduce() = State(
    userCanSend = this.last() is Events.AssistantResponse,
    assistantRunning = this.any { it is Events.AssistantResponse },
    toolsUsed = this.any { it is Events.ToolUsed },
    userMessages = this.filterIsInstance<Events.UserInput>().map { it.input },
    assistantMessages = this.filterIsInstance<Events.AssistantResponse>().map { it.response },
)

suspend fun appendEvent(workflowId: String, event: Events) = suspendTransaction {
    EventsTable.insert {
        it[EventsTable.workflowId] = workflowId
        it[EventsTable.payload] = event
    }
    Unit
}

suspend fun readEvents(workflowId: String): List<Events> = suspendTransaction {
    EventsTable.selectAll()
        .where { EventsTable.workflowId eq workflowId }
        .orderBy(EventsTable.id)
        .map { it[EventsTable.payload] }
}
