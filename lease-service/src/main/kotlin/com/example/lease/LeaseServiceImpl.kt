package com.example.lease

import com.example.lease.proto.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.time.Instant

private const val LEASE_TTL_SECONDS = 30L

@Serializable
private data class LeaseRecord(
    @SerialName("workflow_id") val workflowId: String,
    @SerialName("holder_id") val holderId: String,
    @SerialName("fencing_token") val fencingToken: Int,
    @SerialName("expires_at") val expiresAt: String,
    @SerialName("created_at") val at: String,
    val kind: RecordKind,
)

@Serializable
private enum class RecordKind { Acquired, Renewed, Released }

class LeaseServiceImpl(private val file: File = File("/data/lease.jsonl")) : LeaseService {
    private val mutex = Mutex()
    private val lastByWorkflow = mutableMapOf<String, LeaseRecord>()
    private var maxToken: Int = 0

    init {
        if (file.exists()) {
            file.readLines().filter { it.isNotBlank() }.forEach { line ->
                val rec = Json.decodeFromString<LeaseRecord>(line)
                lastByWorkflow[rec.workflowId] = rec
                if (rec.fencingToken > maxToken) maxToken = rec.fencingToken
            }
            println("[lease-service] replayed ${lastByWorkflow.size} workflows from ${file.path}, maxToken=$maxToken")
        } else {
            file.parentFile?.mkdirs()
            file.createNewFile()
            println("[lease-service] starting fresh — no prior ${file.path}")
        }
    }

    private fun isActive(r: LeaseRecord) =
        r.kind != RecordKind.Released && Instant.parse(r.expiresAt).isAfter(Instant.now())

    private fun nextToken(): Int { maxToken += 1; return maxToken }

    private fun append(r: LeaseRecord) {
        file.appendText(Json.encodeToString(r) + "\n")
        lastByWorkflow[r.workflowId] = r
    }

    private fun toProto(r: LeaseRecord): Lease = Lease {
        workflowId = r.workflowId
        holderId = r.holderId
        fencingToken = r.fencingToken
        expiresAt = r.expiresAt
        createdAt = r.at
        kind = when (r.kind) {
            RecordKind.Acquired -> LeaseKind.ACQUIRED
            RecordKind.Renewed -> LeaseKind.RENEWED
            RecordKind.Released -> LeaseKind.RELEASED
        }
    }

    override suspend fun GetLease(message: GetLeaseRequest): GetLeaseResponse = mutex.withLock {
        val workflowId = message.workflowId
        val holderId = message.holderId
        val last = lastByWorkflow[workflowId]
        if (last != null && isActive(last) && last.holderId != holderId) {
            println("[lease-service] GetLease($workflowId, holder=$holderId): DENIED — held by ${last.holderId} until ${last.expiresAt}")
            return@withLock GetLeaseResponse { }
        }
        val acquired = LeaseRecord(
            workflowId = workflowId,
            holderId = holderId,
            fencingToken = nextToken(),
            expiresAt = Instant.now().plusSeconds(LEASE_TTL_SECONDS).toString(),
            at = Instant.now().toString(),
            kind = RecordKind.Acquired,
        )
        append(acquired)
        println("[lease-service] GetLease($workflowId, holder=$holderId): ACQUIRED token=${acquired.fencingToken} prev=${last?.kind ?: "none"}")
        GetLeaseResponse { lease = toProto(acquired) }
    }

    override suspend fun RenewLease(message: RenewLeaseRequest): RenewLeaseResponse = mutex.withLock {
        val workflowId = message.workflowId
        val holderId = message.holderId
        val token = message.fencingToken
        val last = lastByWorkflow[workflowId]
        val denyReason = when {
            last == null -> "no existing lease"
            !isActive(last) -> "expired"
            last.holderId != holderId -> "different holder (${last.holderId})"
            last.fencingToken != token -> "stale token (current=${last.fencingToken})"
            else -> null
        }
        if (denyReason != null) {
            println("[lease-service] RenewLease($workflowId, holder=$holderId, token=$token): DENIED — $denyReason")
            return@withLock RenewLeaseResponse { }
        }
        val renewed = LeaseRecord(
            workflowId = workflowId,
            holderId = holderId,
            fencingToken = nextToken(),
            expiresAt = Instant.now().plusSeconds(LEASE_TTL_SECONDS).toString(),
            at = Instant.now().toString(),
            kind = RecordKind.Renewed,
        )
        append(renewed)
        println("[lease-service] RenewLease($workflowId, holder=$holderId, token=$token): GRANTED new_token=${renewed.fencingToken}")
        RenewLeaseResponse { lease = toProto(renewed) }
    }

    override suspend fun ReleaseLease(message: ReleaseLeaseRequest): ReleaseLeaseResponse = mutex.withLock {
        val now = Instant.now().toString()
        append(LeaseRecord(
            workflowId = message.workflowId,
            holderId = message.holderId,
            fencingToken = message.fencingToken,
            expiresAt = now,
            at = now,
            kind = RecordKind.Released,
        ))
        println("[lease-service] ReleaseLease(${message.workflowId}, holder=${message.holderId})")
        ReleaseLeaseResponse { }
    }
}
