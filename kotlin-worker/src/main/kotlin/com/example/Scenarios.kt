package com.example

import kotlinx.coroutines.delay
import org.jetbrains.exposed.v1.core.Expression
import org.jetbrains.exposed.v1.core.QueryBuilder
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.jdbc.update
import kotlin.time.Duration.Companion.seconds
import kotlin.time.Instant

private fun pass(name: String, detail: String = "") =
    println("  PASS  $name${if (detail.isNotEmpty()) " — $detail" else ""}")

private fun fail(name: String, detail: String = "") =
    println("  FAIL  $name${if (detail.isNotEmpty()) " — $detail" else ""}")

private fun assertThat(name: String, cond: Boolean, detail: String = "") =
    if (cond) pass(name, detail) else fail(name, detail)

private val expiredNow: Expression<Instant> = object : Expression<Instant>() {
    override fun toQueryBuilder(queryBuilder: QueryBuilder) {
        queryBuilder.append("now() - interval '1 second'")
    }
}

suspend fun resetWorkflow(workflowId: String) = suspendTransaction {
    EventsTable.deleteWhere { EventsTable.workflowId eq workflowId }
    Leases.deleteWhere { Leases.workflowId eq workflowId }
}

suspend fun forceExpireLease(workflowId: String) = suspendTransaction {
    Leases.update({ Leases.workflowId eq workflowId }) {
        it[Leases.expiresAt] = expiredNow
    }
}

private const val RACE_WF = "race-wf"
private const val CLAIM_RACE_WF = "claim-race-wf"

// Each booting worker inserts a row, gets a sequential id, mapped to role A/B/C by (id-1) % 3.
// Across the 3 replicas in a single run, each gets a distinct role.
suspend fun claimRole(workerId: String): String = suspendTransaction {
    val id = BootCounter.insert {
        it[BootCounter.holderId] = workerId
    } get BootCounter.id
    when ((id - 1) % 3) {
        0L -> "A"
        1L -> "B"
        else -> "C"
    }
}

// Single-process battery — runs first, before any cross-process race begins.
private suspend fun runSingleProcessSuite() {
    println("=== single-process suite ===")

    // S0.2 empty log → empty derived state
    val emptyWf = "test-empty-log"
    resetWorkflow(emptyWf)
    val emptyEvents = readEvents(emptyWf)
    assertThat("S0.2 empty log returns no events", emptyEvents.isEmpty())

    // S1.2 same-holder re-acquire is idempotent (token bumps, doesn't deny)
    val reacqWf = "test-reacquire"
    resetWorkflow(reacqWf)
    val l1 = acquireLease(reacqWf, "solo")
    val l2 = acquireLease(reacqWf, "solo")
    assertThat("S1.2 same holder re-acquire allowed", l2 != null)
    assertThat("S1.2 token advances on re-acquire", (l2?.fencingToken ?: 0) > (l1?.fencingToken ?: 0))

    // S1.4 renew with correct token succeeds and bumps
    val renewWf = "test-renew-ok"
    resetWorkflow(renewWf)
    val acquired = acquireLease(renewWf, "solo")!!
    val renewed = renewLease(renewWf, "solo", acquired.fencingToken)
    assertThat("S1.4 renew with correct token succeeds", renewed != null)
    assertThat("S1.4 renew bumps token", (renewed?.fencingToken ?: 0) > acquired.fencingToken)

    // S1.5 renew with stale token DENIED (non-zombie path)
    val stale = renewLease(renewWf, "solo", acquired.fencingToken)
    assertThat("S1.5 renew with stale token DENIED", stale == null)
}

// worker-a: legitimate holder. Acquires, writes some events, then later tries to renew
// with its ORIGINAL token after worker-c has stolen the lease — expects DENIED.
suspend fun runWorkerA(workerId: String) {
    runSingleProcessSuite()

    println("=== cross-process race ===")
    println("[A=$workerId] step 0: writing events to log")
    resetWorkflow(RACE_WF)
    resetWorkflow(CLAIM_RACE_WF)

    val acquired = acquireLease(RACE_WF, workerId)
    assertThat("S1.1 A acquires fresh lease", acquired != null && acquired.fencingToken == 1)
    val originalToken = acquired!!.fencingToken

    appendEvent(RACE_WF, Events.UserInput("hello from A"), workerId, originalToken)
    appendEvent(RACE_WF, Events.AssistantResponse("hi"), workerId, originalToken)
    val state = readEvents(RACE_WF).reduce()
    assertThat(
        "S0.1 events fold into state",
        state.userMessages == listOf("hello from A") && state.assistantMessages == listOf("hi"),
    )

    // wait for B's contention attempt and for C's takeover
    println("[A=$workerId] sleeping while B and C act…")
    delay(8.seconds)

    // by now C has force-expired and taken over; A tries to renew with original token
    val zombieRenew = renewLease(RACE_WF, workerId, originalToken)
    assertThat("S1.6 zombie A renew with stale token is DENIED", zombieRenew == null)

    // S1.9 zombie A tries to append an event with its stale token → REJECTED at storage layer
    val zombieAppend = appendEvent(RACE_WF, Events.UserInput("zombie write"), workerId, originalToken)
    assertThat("S1.9 zombie A append with stale token is REJECTED", zombieAppend == null)

    // and a recovery check: state in the log is still readable and consistent
    val finalState = readEvents(RACE_WF).reduce()
    assertThat("S0.3 log is durable across the race", finalState.userMessages.isNotEmpty())
    assertThat("S1.9 zombie write did not leak into log",
        finalState.userMessages.none { it == "zombie write" })
    println("[A=$workerId] done")
}

// worker-b: contender. Waits for A to be holding the lease, then tries to acquire it.
// Expects DENIED. Then races worker-c to claim a fresh workflow.
suspend fun runWorkerB(workerId: String) {
    delay(2.seconds) // let A acquire first
    val attempt = acquireLease(RACE_WF, workerId)
    assertThat("S1.3 B is DENIED while A holds active lease", attempt == null)

    delay(4.seconds) // sync with C at T=6 for first-claim race
    runFirstClaimRace(workerId)

    println("[B=$workerId] done")
}

// worker-c: simulates A's death and takes over. Waits, force-expires A's lease, claims.
// Then races worker-b for a fresh workflow.
suspend fun runWorkerC(workerId: String) {
    delay(4.seconds) // let A acquire and B's attempt fail first

    println("[C=$workerId] simulating A death by force-expiring its lease")
    forceExpireLease(RACE_WF)

    val takeover = acquireLease(RACE_WF, workerId)
    assertThat("S1.6 C claims expired lease", takeover != null)
    assertThat("S1.6 C got higher fencing token than 1", (takeover?.fencingToken ?: 0) > 1)
    println("[C=$workerId] took over with token=${takeover?.fencingToken}")

    delay(2.seconds) // sync with B at T=6 for first-claim race
    runFirstClaimRace(workerId)
}

// S1.8 — two workers race to claim a fresh workflow at the same instant.
// Exactly one wins, the other is DENIED, and the winner is the one in the leases table.
private suspend fun runFirstClaimRace(workerId: String) {
    val outcome = acquireLease(CLAIM_RACE_WF, workerId)
    println("[$workerId] first-claim race: ${if (outcome != null) "WON token=${outcome.fencingToken}" else "LOST"}")
    val won = outcome != null

    // verify outcome consistency: if I won, the lease in DB is mine; if I lost, it's someone else's
    delay(1.seconds) // give both workers time to finish their attempts
    val leaseHolder = suspendTransaction {
        Leases.selectAll()
            .where { Leases.workflowId eq CLAIM_RACE_WF }
            .map { it[Leases.holderId] }
            .singleOrNull()
    }
    if (won) {
        assertThat("S1.8 winner is recorded as holder", leaseHolder == workerId)
    } else {
        assertThat("S1.8 loser is DENIED but lease has a holder", leaseHolder != null && leaseHolder != workerId)
    }
}
