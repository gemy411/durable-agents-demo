package com.example

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.IntegerColumnType
import org.jetbrains.exposed.v1.core.VarCharColumnType
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.statements.StatementType
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import kotlin.time.Instant
import kotlin.time.toKotlinInstant

@Serializable
sealed class Events {
    @Serializable
    @SerialName("UserInput")
    data class UserInput(val input: String) : Events()
    @Serializable
    @SerialName("AssistantResponse")
    data class AssistantResponse(val response: String) : Events()
    @Serializable
    @SerialName("ToolUsed")
    data class ToolUsed(val name: String, val result: String) : Events()
    @Serializable
    @SerialName("AttemptTool")
    data class AttemptTool(val name: String, val reason: String): Events()
    @Serializable
    @SerialName("WorkflowEnded")
    data object WorkflowEnded : Events()
}

@Serializable
data class State(
    val userCanSend: Boolean,
    val assistantRunning: Boolean,
    val toolsUsed: Boolean,
    val userMessages: List<String>,
    val assistantMessages: List<String>,
)

data class EventRecord(
    val id: Long,
    val workflowId: String,
    val seq: Int,
    val holderId: String,
    val payload: Events,
    val createdAt: Instant,
)

fun List<Events>.reduce() = State(
    userCanSend = this.last() is Events.AssistantResponse,
    assistantRunning = this.any { it is Events.AssistantResponse },
    toolsUsed = this.any { it is Events.ToolUsed },
    userMessages = this.filterIsInstance<Events.UserInput>().map { it.input },
    assistantMessages = this.filterIsInstance<Events.AssistantResponse>().map { it.response },
)

// Single-statement conditional INSERT — atomic against GC pauses or any read-then-write race.
// The WHERE clause is evaluated with the same row-version snapshot as the INSERT.
// Reject if the supplied token is older than the current lease token for this workflow.
// The leases table is the source of truth for "highest token ever seen" — it bumps on every
// acquire/renew, so checking against it catches zombies even if the new holder hasn't written yet.
private val APPEND_SQL = """
    INSERT INTO events (workflow_id, seq, holder_id, payload)
    SELECT ?, COALESCE((SELECT MAX(seq) FROM events WHERE workflow_id = ?), 0) + 1, ?, ?::jsonb
    WHERE ? >= COALESCE((SELECT fencing_token FROM leases WHERE workflow_id = ?), 0)
    RETURNING id, workflow_id, seq, holder_id, created_at
""".trimIndent()

suspend fun appendEvent(workflowId: String, event: Events, holderId: String, fencingToken: Int): EventRecord? = suspendTransaction {
    println("Attempting to append event $event for workflow $workflowId by $holderId with token $fencingToken")
    val payloadJson = Json.encodeToString(Events.serializer(), event)
    val record = exec(
        stmt = APPEND_SQL,
        args = listOf(
            VarCharColumnType() to workflowId,
            VarCharColumnType() to workflowId,
            VarCharColumnType() to holderId,
            VarCharColumnType() to payloadJson,
            IntegerColumnType() to fencingToken,
            VarCharColumnType() to workflowId,
        ),
        explicitStatementType = StatementType.SELECT,
    ) { rs ->
        if (rs.next()) {
            EventRecord(
                id = rs.getLong("id"),
                workflowId = rs.getString("workflow_id"),
                seq = rs.getInt("seq"),
                holderId = rs.getString("holder_id"),
                payload = event,
                createdAt = rs.getTimestamp("created_at").toInstant().toKotlinInstant(),
            )
        } else null
    }

    if (record == null) println("[append] REJECTED: workflow=$workflowId stale token=$fencingToken")
    record
}

suspend fun readEvents(workflowId: String): List<Events> = suspendTransaction {
    EventsTable.selectAll()
        .where { EventsTable.workflowId eq workflowId }
        .orderBy(EventsTable.id)
        .map { it[EventsTable.payload] }
}

private val ACTIVE_WORKFLOW_IDS_SQL = """
    SELECT e.workflow_id
    FROM events e
    WHERE e.seq = (SELECT MAX(seq) FROM events WHERE workflow_id = e.workflow_id)
      AND e.payload->>'type' <> 'WorkflowEnded'
      AND NOT EXISTS (
          SELECT 1 FROM leases l
          WHERE l.workflow_id = e.workflow_id
            AND l.expires_at > now()
      )
    ORDER BY e.workflow_id
""".trimIndent()

suspend fun readActiveWorkflowIds(): List<String> = suspendTransaction {
    exec(
        stmt = ACTIVE_WORKFLOW_IDS_SQL,
        args = emptyList(),
        explicitStatementType = StatementType.SELECT,
    ) { rs ->
        buildList {
            while (rs.next()) add(rs.getString("workflow_id"))
        }
    } ?: emptyList()
}

suspend fun readEventRecords(workflowId: String): List<EventRecord> = suspendTransaction {
    EventsTable.selectAll()
        .where { EventsTable.workflowId eq workflowId }
        .orderBy(EventsTable.id)
        .map {
            EventRecord(
                id = it[EventsTable.id],
                workflowId = it[EventsTable.workflowId],
                seq = it[EventsTable.seq],
                holderId = it[EventsTable.holderId],
                payload = it[EventsTable.payload],
                createdAt = it[EventsTable.createdAt],
            )
        }
}
