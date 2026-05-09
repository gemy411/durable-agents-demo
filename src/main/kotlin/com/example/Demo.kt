package com.example

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val DELAY_MS = 3000L
private const val RENEW_INTERVAL_SECONDS = 10L
private const val WorkFlowId = "1"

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

suspend fun main() {
    initDb()
//
//    val role = claimRole(WorkerId)
//    println("[worker=$WorkerId] claimed role=$role")
//    when (role) {
//        "A" -> { runWorkerA(WorkerId); return }
//        "B" -> { runWorkerB(WorkerId); return }
//        "C" -> { runWorkerC(WorkerId); return }
//    }

    coroutineScope {
        val job1 = launch {
            runWorkerA("Worker1")
        }
        val job2 = launch {
            runWorkerB("Worker2")
        }
        val job3 = launch {
            runWorkerC("Worker3")
        }
        listOf(job1, job2, job3).joinAll()
    }
    if (true) return

    val acquired = acquireLease(WorkFlowId, WorkerId)
    if (acquired == null) {
        println("[worker=$WorkerId] workflow $WorkFlowId is already taken — exiting")
        return
    }
    var currentToken = acquired.fencingToken
    println("[worker=$WorkerId] acquired workflow $WorkFlowId with token $currentToken")

    val initial = readEvents(WorkFlowId)
    if (initial.isEmpty()) println("[worker=$WorkerId] no state")
    else println("[worker=$WorkerId] state: ${initial.reduce()}")

    coroutineScope {
        launch {
            while (true) {
                delay(DELAY_MS.milliseconds)
                val event = RANDOM_EVENTS.random()
                appendEvent(WorkFlowId, event, currentToken)
                println("[worker=$WorkerId] injected: $event — state: ${readEvents(WorkFlowId).reduce()}")
            }
        }
        launch {
            while (true) {
                delay(RENEW_INTERVAL_SECONDS.seconds)
                val renewed = renewLease(WorkFlowId, WorkerId, currentToken)
                    ?: throw RuntimeException("[worker=$WorkerId] couldn't renew the lease")
                currentToken = renewed.fencingToken
                println("[worker=$WorkerId] renewed: token=$currentToken")
            }
        }
    }
}
