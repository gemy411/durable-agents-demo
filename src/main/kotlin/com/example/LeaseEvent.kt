package com.example

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.RandomAccessFile
import java.time.Instant

private const val LEASE_TTL_SECONDS = 30L
const val RENEW_INTERVAL_SECONDS = 10L

enum class LeaseKind { Acquired, Renewed, Released }

@Serializable
data class LeaseEvent(
    @SerialName("workflow_id") val workflowId: String,
    @SerialName("holder_id") val holderId: String,
    @SerialName("fencing_token") val fencingToken: Int,
    @SerialName("expires_at") val expiresAt: String,
    @SerialName("created_at") val at: String = "0",
    val kind: LeaseKind,
)

private fun LeaseEvent.isActive() =
    kind != LeaseKind.Released && Instant.parse(expiresAt).isAfter(Instant.now())

private fun now() = Instant.now().toString()
private fun newExpiresAt() = Instant.now().plusSeconds(LEASE_TTL_SECONDS).toString()

val leaseFile = File("lease.jsonl")

private fun <T> withLeaseLock(block: () -> T): T {
    if (!leaseFile.exists()) leaseFile.createNewFile()
    return RandomAccessFile(leaseFile, "rw").use { raf ->
        raf.channel.lock().use { block() }
    }
}

fun appendLeaseEvent(event: LeaseEvent) {
    leaseFile.appendText(Json.encodeToString(event) + "\n")
}

private fun readLeaseEvents(): List<LeaseEvent> =
    if (leaseFile.exists())
        leaseFile.readLines().filter { it.isNotBlank() }.map { Json.decodeFromString(it) }
    else emptyList()

private fun nextFencingToken(): Int =
    (readLeaseEvents().maxOfOrNull { it.fencingToken } ?: 0) + 1


fun getLease(workflowId: String, holderId: String): LeaseEvent? = withLeaseLock {
    val events = readLeaseEvents()
    val last = events.lastOrNull { it.workflowId == workflowId }
    if (last != null && last.isActive() && last.holderId != holderId) {
        println("[holder=$holderId] getLease($workflowId): DENIED - another holder owns active lease (holder=${last.holderId}, expires=${last.expiresAt})")
        return@withLeaseLock null
    }
    val acquired = LeaseEvent(workflowId = workflowId, holderId = holderId, fencingToken = nextFencingToken(), expiresAt = newExpiresAt(), at = now(), kind = LeaseKind.Acquired)
    appendLeaseEvent(event = acquired)
    println("[holder=$holderId] getLease($workflowId): ACQUIRED (token=${acquired.fencingToken}, last=${last?.kind ?: "none"})")
    acquired
}

fun renewLease(workflowId: String, holderId: String, fencingToken: Int): LeaseEvent? = withLeaseLock {
    val events = readLeaseEvents()
    val last = events.lastOrNull { it.workflowId == workflowId }
    if (last == null || !last.isActive() || last.holderId != holderId || last.fencingToken != fencingToken) {
        val reason = when {
            last == null -> "no existing lease"
            !last.isActive() -> "lease expired"
            last.holderId != holderId -> "different holder (${last.holderId})"
            else -> "stale token (current=${last.fencingToken})"
        }
        println("[holder=$holderId] renewLease($workflowId, token=$fencingToken): DENIED - $reason")
        return@withLeaseLock null
    }
    val renewed = LeaseEvent(workflowId = workflowId, holderId = holderId, fencingToken = nextFencingToken(), expiresAt = newExpiresAt(), at = now(), kind = LeaseKind.Renewed)
    appendLeaseEvent(event = renewed)
    println("[holder=$holderId] renewLease($workflowId, token=$fencingToken): GRANTED (new_token=${renewed.fencingToken})")
    renewed
}

fun releaseLease(workflowId: String, holderId: String, fencingToken: Int) = withLeaseLock {
    appendLeaseEvent(event = LeaseEvent(workflowId = workflowId, holderId = holderId, fencingToken = fencingToken, expiresAt = now(), at = now(), kind = LeaseKind.Released))
}
