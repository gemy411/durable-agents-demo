package com.example

import org.jetbrains.exposed.v1.core.*
import org.jetbrains.exposed.v1.datetime.CurrentTimestamp
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.update
import org.jetbrains.exposed.v1.jdbc.upsertReturning
import kotlin.time.Instant

data class Lease(val workflowId: String, val holderId: String, val fencingToken: Int, val expiresAt: Instant)

private fun nowPlusSeconds(seconds: Int): Expression<Instant> = object : Expression<Instant>() {
    override fun toQueryBuilder(queryBuilder: QueryBuilder) {
        queryBuilder.append("now() + interval '$seconds seconds'")
    }
}

suspend fun acquireLease(workflowId: String, holderId: String): Lease? = suspendTransaction {
    println("Attempting to acquire lease for workflow $workflowId and workerId = $holderId")
    val row = Leases.upsertReturning(
        Leases.workflowId,
        returning = listOf(Leases.fencingToken, Leases.expiresAt),
        onUpdate = {
            it[Leases.holderId] = holderId
            it[Leases.fencingToken] = Leases.fencingToken + 1
            it[Leases.expiresAt] = nowPlusSeconds(30)
        },
        where = { (Leases.expiresAt less CurrentTimestamp) or (Leases.holderId eq holderId) },
    ) {
        it[Leases.workflowId] = workflowId
        it[Leases.holderId] = holderId
        it[Leases.fencingToken] = 1
        it[Leases.expiresAt] = nowPlusSeconds(30)
    }.singleOrNull()

    val result = row?.let { Lease(workflowId, holderId, it[Leases.fencingToken], it[Leases.expiresAt]) }
    if (result == null) {
        println("[lease] DENIED: workflow=$workflowId holder=$holderId reason=another holder owns active lease")
    } else {
        println("[lease] ACQUIRED: workflow=$workflowId holder=$holderId token=${result.fencingToken}")
    }
    result
}

// Release the lease by expiring it. We do NOT delete the row: the fencing_token must
// be preserved so a zombie holder with an older token cannot win a future acquire.
suspend fun releaseLease(workflowId: String, holderId: String, expectedToken: Int): Boolean = suspendTransaction {
    val updated = Leases.update(
        where = {
            (Leases.workflowId eq workflowId) and
                (Leases.holderId eq holderId) and
                (Leases.fencingToken eq expectedToken)
        },
    ) {
        it[Leases.expiresAt] = nowPlusSeconds(0)
    }

    if (updated == 0) {
        println("[lease] RELEASE DENIED: workflow=$workflowId holder=$holderId reason=not owner or token mismatch")
        false
    } else {
        println("[lease] RELEASED: workflow=$workflowId holder=$holderId token=$expectedToken")
        true
    }
}

suspend fun renewLease(workflowId: String, holderId: String, expectedToken: Int): Lease? = suspendTransaction {
    println("Attempting to renew lease for workflow $workflowId and workerId = $holderId")
    val row = Leases.upsertReturning(
        Leases.workflowId,
        returning = listOf(Leases.fencingToken, Leases.expiresAt),
        onUpdate = {
            it[Leases.fencingToken] = Leases.fencingToken + 1
            it[Leases.expiresAt] = nowPlusSeconds(30)
        },
        where = {
            (Leases.holderId eq holderId) and
                (Leases.fencingToken eq expectedToken) and
                (Leases.expiresAt greaterEq CurrentTimestamp)
        },
    ) {
        it[Leases.workflowId] = workflowId
        it[Leases.holderId] = holderId
        it[Leases.fencingToken] = 1
        it[Leases.expiresAt] = nowPlusSeconds(30)
    }.singleOrNull()

    val result = row?.let { Lease(workflowId, holderId, it[Leases.fencingToken], it[Leases.expiresAt]) }

    if (result == null) {
        println("[lease] DENIED: workflow=$workflowId holder=$holderId reason=token mismatch or expired")
    } else {
        println("[lease] RENEWED: workflow=$workflowId holder=$holderId token=${result.fencingToken}")
    }
    result
}
