package com.example

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.until
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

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
