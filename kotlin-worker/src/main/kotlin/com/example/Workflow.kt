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
    val tag = "[worker=${lease.holderId} wf=$workflowId]"
    println("$tag progressWorkerFlow start")
    coroutineScope {
        val leaseMgr = LeaseManager(lease)
        lateinit var leaseJob: Job
        println("$tag reading existing events")
        val events = readEventRecords(workflowId).toMutableList()
        println("$tag loaded ${events.size} events, latestSeq=${events.lastOrNull()?.seq}")
        if (events.any { it.payload == Events.WorkflowEnded }) {
            println("$tag workflow already ended — skipping")
            return@coroutineScope
        }
        launch {
            var latestSeq = events.lastOrNull()?.seq ?: 0
            println("$tag worker loop starting at seq=$latestSeq")
            while(latestSeq < 12) {
                println("$tag seq=$latestSeq — waiting ${DELAY_MS}ms before next step")
                delay(DELAY_MS.milliseconds)
                val lastEvent = events.lastOrNull()?.payload!!
                println("$tag seq=$latestSeq — last event: ${lastEvent::class.simpleName}")
                var payload = when(lastEvent) {
                    is Events.UserInput -> Events.AttemptTool("Helpful tool", "Keefy keda")
                    is Events.ToolUsed -> Events.AssistantResponse("I've been a helpful boi!")
                    is Events.AttemptTool -> Events.ToolUsed("Helpful tool", "Tool succeeded")
                    is Events.AssistantResponse -> Events.AttemptTool("Helpful tool", "Keefy keda")
                    is Events.WorkflowEnded -> lastEvent
                }
                println("$tag seq=$latestSeq — computed next payload: ${payload::class.simpleName}")
                if (payload is Events.ToolUsed) {
                    println("$tag seq=$latestSeq — executing tool 'echo'")
                    val resp = toolsClient.executeTool("echo", """{"from":"${lease.holderId}"}""")
                    println("$tag seq=$latestSeq — tool echo response: result=${resp.resultJson} err=${resp.error}")
                    payload = Events.ToolUsed("echo", "Tool succeeded")
                }
                println("$tag seq=$latestSeq — renewing lease (fencingToken=${leaseMgr.lease.fencingToken})")
                leaseMgr.renew()
                println("$tag seq=$latestSeq — appending event: ${payload::class.simpleName}")
                val eventRecord = appendEvent(workflowId, payload, lease.holderId, leaseMgr.lease.fencingToken)?.also {
                    events.add(it)
                } ?: run {
                    println("$tag seq=$latestSeq — appendEvent returned null (lost lease?), stopping worker")
                    return@launch
                }
                latestSeq = eventRecord.seq
                println("$tag seq=$latestSeq — appended seq=${eventRecord.seq} payload=$payload — state: ${readEvents(workflowId).reduce()}")
            }
            println("$tag loop complete at seq=$latestSeq — appending WorkflowEnded")
            appendEvent(workflowId, Events.WorkflowEnded, lease.holderId, leaseMgr.lease.fencingToken)
            println("$tag releasing lease")
            releaseLease(workflowId, leaseMgr.lease.holderId, leaseMgr.lease.fencingToken)
            println("$tag lease released — cancelling heartbeat job")
            leaseJob.cancelAndJoin()
            println("$tag progressWorkerFlow done")
        }
        leaseJob = launch {
            println("$tag heartbeat job started")
            leaseMgr.leaseHeartbeat()
        }

    }
}