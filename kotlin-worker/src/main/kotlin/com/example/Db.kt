package com.example

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import kotlinx.serialization.json.Json
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.datetime.CurrentTimestamp
import org.jetbrains.exposed.v1.datetime.timestamp
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.transactions.suspendTransaction
import org.jetbrains.exposed.v1.json.jsonb

object Leases : Table("leases") {
    val workflowId = varchar("workflow_id", 64)
    val holderId = varchar("holder_id", 128)
    val fencingToken = integer("fencing_token")
    val expiresAt = timestamp("expires_at")
    override val primaryKey = PrimaryKey(workflowId)
}

object BootCounter : Table("boot_counter") {
    val id = long("id").autoIncrement()
    val holderId = varchar("holder_id", 128)
    override val primaryKey = PrimaryKey(id)
}

object EventsTable : Table("events") {
    val id = long("id").autoIncrement()
    val workflowId = varchar("workflow_id", 64)
    val seq = integer("seq")
    val holderId = varchar("holder_id", 128)
    val payload = jsonb("payload", Json, Events.serializer())
    val createdAt = timestamp("created_at").defaultExpression(CurrentTimestamp)
    override val primaryKey = PrimaryKey(id)

    init {
        uniqueIndex(workflowId, seq)
    }
}

suspend fun initDb() {
    val url = System.getenv("DB_URL") ?: "jdbc:postgresql://localhost:5432/durable"
    val user = System.getenv("DB_USER") ?: "durable"
    val password = System.getenv("DB_PASSWORD") ?: "durable"

    val config = HikariConfig().apply {
        jdbcUrl = url
        username = user
        this.password = password
        maximumPoolSize = 8
    }
    val dataSource = HikariDataSource(config)
    Database.connect(dataSource)

    suspendTransaction {
        SchemaUtils.create(Leases, EventsTable, BootCounter)
    }
}
