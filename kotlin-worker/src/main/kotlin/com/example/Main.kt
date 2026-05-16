package com.example

import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import java.util.concurrent.ConcurrentHashMap
import kotlin.random.Random
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

private const val MAX_CONCURRENT_WORKFLOWS = 5

@OptIn(ExperimentalUuidApi::class)
private val WorkerId by lazy {
    Uuid.random().toString()
}

private val inFlight = ConcurrentHashMap.newKeySet<String>()
private val slots = Semaphore(MAX_CONCURRENT_WORKFLOWS)

suspend fun main() {
    initDb()
    coroutineScope {
        while (true) {
            val activeWorkflows = readActiveWorkflowIds().filter { it !in inFlight }
            if (activeWorkflows.isEmpty()) {
                if (inFlight.isEmpty()) {
                    println("Nothing to do, I'll wait in the void!")
                }
                delay(5.seconds + Random.nextLong(-500, 500).milliseconds)
                continue
            }
            for (workflowId in activeWorkflows) {
                if (!inFlight.add(workflowId)) continue
                slots.acquire() // suspends here if already at MAX_CONCURRENT_WORKFLOWS
                launch {
                    try {
                        work(workflowId)
                    } finally {
                        slots.release()
                    }
                }
            }
        }
    }
}

private suspend fun work(workflowId: String) {
    try {
        val acquired = acquireLease(workflowId, WorkerId)
        if (acquired == null) {
            println("Couldn't claim workflow $workflowId")
            return
        }
        progressWorkerFlow(acquired)
        println("Done working on $workflowId")
    } catch (t: Throwable) {
        println("Error in $workflowId: ${t.message}")
    } finally {
        inFlight.remove(workflowId)
    }
}
