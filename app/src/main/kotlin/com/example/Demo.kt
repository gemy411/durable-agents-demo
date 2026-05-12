package com.example

import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.until
import kotlin.time.Clock
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val DELAY_MS = 3000L
private const val RENEW_INTERVAL_SECONDS = 10L

private val WorkerId by lazy {
    val name = System.getenv("HOSTNAME")
    println("[worker=$name] booting")
    name ?: "Worker1"
}

private val RANDOM_EVENTS = listOf(
    Events.UserInput("hello"),
    Events.AssistantResponse("hi there"),
    Events.ToolUsed("dummy_tool"),
)

private val toolsClient: ToolsClient by lazy {
    val host = System.getenv("TOOLS_HOST") ?: "localhost:50051"
    println("[worker=$WorkerId] tools client -> $host")
    ToolsClient(host)
}
class LeaseManager(var lease: Lease) {
    private val mutex = Mutex()
    suspend fun leaseHeartbeat() {
        while (true) {
            renew()
            delay(2.seconds)
        }
    }
    private fun untilNow(): Long = Clock.System.now().until(lease.expiresAt, DateTimeUnit.SECOND)

    suspend fun renew() {
        mutex.withLock {
            if (untilNow() <= 2)
            lease = renewLease(lease.workflowId, lease.holderId, lease.fencingToken) ?: throw IllegalArgumentException("Lease renewing failed")
        }
    }
}
private suspend fun progressWorkerFlow(lease: Lease) {
    val workflowId = lease.workflowId
    val events = readEventRecords(workflowId)
    if (events.any { it.payload == Events.WorkflowEnded }) return
    coroutineScope {
        val leaseMgr = LeaseManager(lease)
        lateinit var leaseJob: Job
        launch {
            var latestSeq = events.lastOrNull()?.seq ?: 0
            while(latestSeq < 12) {
                delay(DELAY_MS.milliseconds)
                var paylaod = RANDOM_EVENTS.random()
                if (paylaod is Events.ToolUsed) {
                    val resp = toolsClient.executeTool("echo", """{"from":"$WorkerId"}""")
                    println("[worker=$WorkerId] tool echo -> result=${resp.resultJson} err=${resp.error}")
                    paylaod = Events.ToolUsed("echo")
                }
                leaseMgr.renew()
                val eventRecord = appendEvent(workflowId, paylaod, leaseMgr.lease.fencingToken) ?: return@launch
                latestSeq = eventRecord.seq
                println("[worker=$WorkerId] injected: $paylaod — state: ${readEvents(workflowId).reduce()}")
            }
            appendEvent(workflowId, Events.WorkflowEnded, leaseMgr.lease.fencingToken)
            leaseJob.cancelAndJoin()
        }
        leaseJob = launch {
            leaseMgr.leaseHeartbeat()
        }

    }
}

suspend fun main() {
    initDb()
    val tools = toolsClient.listTools()
    println("[worker=$WorkerId] tools: ${tools.map { it.name }}")
//
//    val role = claimRole(WorkerId)
//    println("[worker=$WorkerId] claimed role=$role")
//    when (role) {
//        "A" -> { runWorkerA(WorkerId); return }
//        "B" -> { runWorkerB(WorkerId); return }
//        "C" -> { runWorkerC(WorkerId); return }
//    }


    val WorkFlowId = "2"
    val acquired = acquireLease(WorkFlowId, WorkerId)
    if (acquired == null) {
        println("[worker=$WorkerId] workflow $WorkFlowId is already taken — exiting")
        return
    }

    progressWorkerFlow(acquired)
}
