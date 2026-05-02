package com.example

import com.example.lease.proto.*
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.rpc.grpc.client.GrpcClient
import kotlinx.rpc.withService
import java.util.*
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

private const val DELAY_MS = 3000L
private const val RENEW_INTERVAL_SECONDS = 10L
private const val WorkFlowId = "1"

private val WorkerId by lazy {
    val uuid = UUID.randomUUID().toString()
    println("[worker=$uuid] booting")
    uuid
}

private val RANDOM_EVENTS = listOf(
    Events.UserInput("hello"),
    Events.AssistantResponse("hi there"),
    Events.ToolUsed("dummy_tool"),
)

suspend fun main() {
    val host = System.getenv("LEASE_SERVICE_HOST") ?: "localhost"
    val port = (System.getenv("LEASE_SERVICE_PORT") ?: "50051").toInt()
    val client = GrpcClient(host, port) { credentials = plaintext() }
    val lease = client.withService<LeaseService>()

    val acquireResp = lease.GetLease(GetLeaseRequest { workflowId = WorkFlowId; holderId = WorkerId })
    if (!acquireResp.presence.hasLease) {
        println("[worker=$WorkerId] workflow $WorkFlowId is already taken — exiting")
        client.shutdown()
        return
    }
    var currentToken = acquireResp.lease.fencingToken
    println("[worker=$WorkerId] acquired workflow $WorkFlowId with token $currentToken")

    val initial = readEvents()
    if (initial.isEmpty()) println("[worker=$WorkerId] no state") else println("[worker=$WorkerId] state: ${initial.reduce()}")

    coroutineScope {
        launch {
            while (true) {
                delay(DELAY_MS.milliseconds)
                val event = RANDOM_EVENTS.random()
                appendEvent(event)
                println("[worker=$WorkerId] injected: $event — state: ${readEvents().reduce()}")
            }
        }
        launch {
            while (true) {
                delay(RENEW_INTERVAL_SECONDS.seconds)
                val renewResp = lease.RenewLease(RenewLeaseRequest {
                    workflowId = WorkFlowId
                    holderId = WorkerId
                    fencingToken = currentToken
                })
                if (!renewResp.presence.hasLease) throw RuntimeException("[worker=$WorkerId] couldn't renew the lease")
                currentToken = renewResp.lease.fencingToken
                println("[worker=$WorkerId] renewed: token=$currentToken")
            }
        }
    }
}
