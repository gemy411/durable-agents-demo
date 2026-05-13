package com.example

import kotlinx.coroutines.*
import kotlin.time.Duration.Companion.milliseconds

private const val DELAY_MS = 3000L
private const val RENEW_INTERVAL_SECONDS = 10L

private val toolsClient: ToolsClient by lazy {
    val host = System.getenv("TOOLS_HOST") ?: "localhost:50051"
    println("tools client -> $host")
    ToolsClient(host)
}

suspend fun progressWorkerFlow(lease: Lease) {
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
                val lastEvent = events.lastOrNull()?.payload ?: Events.WorkflowEnded
                var payload = when(lastEvent) {
                    is Events.UserInput -> Events.AttemptTool("Helpful tool", "Keefy keda")
                    is Events.ToolUsed -> Events.AssistantResponse("I've been a helpful boi!")
                    is Events.AttemptTool -> Events.ToolUsed("Helpful tool", "Tool succeeded")
                    is Events.AssistantResponse -> Events.AttemptTool("Helpful tool", "Keefy keda")
                    is Events.WorkflowEnded -> lastEvent
                }
                if (payload is Events.ToolUsed) {
                    val resp = toolsClient.executeTool("echo", """{"from":"${lease.holderId}"}""")
                    println("[worker=${lease.holderId}] tool echo -> result=${resp.resultJson} err=${resp.error}")
                    payload = Events.ToolUsed("echo", "Tool succeeded")
                }
                leaseMgr.renew()
                val eventRecord = appendEvent(workflowId, payload, leaseMgr.lease.fencingToken) ?: return@launch
                latestSeq = eventRecord.seq
                println("[worker=${lease.holderId}] injected: $payload — state: ${readEvents(workflowId).reduce()}")
            }
            appendEvent(workflowId, Events.WorkflowEnded, leaseMgr.lease.fencingToken)
            releaseLease(workflowId, leaseMgr.lease.holderId, leaseMgr.lease.fencingToken)
            leaseJob.cancelAndJoin()
        }
        leaseJob = launch {
            leaseMgr.leaseHeartbeat()
        }

    }
}