package com.example

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.*
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

const val DELAY_MS = 3000L
val RANDOM_EVENTS = listOf(
    Events.UserInput("hello"),
    Events.AssistantResponse("hi there"),
    Events.ToolUsed("dummy_tool"),
)
private val WorkerId by lazy {
    val uuid = UUID.randomUUID()
    println("Initializing worker with ID: $uuid")
    uuid.toString()
}
const val WorkFlowId = "1"
suspend fun main() {
//    delay((1000L..5000L).random().milliseconds)
    var lease = getLease(workflowId = WorkFlowId, holderId = WorkerId)
    if (lease == null) {
        println("WorkerFlow ${WorkFlowId} is already taken")
        return
    }
    println("Advancing workflow $WorkFlowId")
    val initial = readEvents()
    if (initial.isEmpty()) println("no state") else println("State: ${initial.reduce()}")
    coroutineScope {
        launch {
            while (true) {
                delay(DELAY_MS.milliseconds)
                val event = RANDOM_EVENTS.random()
                appendEvent(event)
                println("Injected: $event")
                println("State: ${readEvents().reduce()}")
            }
        }
        launch {
            while (true) {
                delay(RENEW_INTERVAL_SECONDS.seconds)
                lease = renewLease(workflowId = WorkFlowId, holderId = WorkerId, fencingToken = lease!!.fencingToken)
                    ?: throw RuntimeException("Couldn't renew the lease.")
            }
        }
    }
}
