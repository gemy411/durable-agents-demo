# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## What this is

A toy/study implementation of a **durable, event-sourced agent runtime** with lease-based ownership. Multiple worker replicas race to pick up workflows from Postgres, claim a fencing-token-protected lease, and advance the workflow by appending events. Tools are exposed over gRPC from a separate service so the workflow runtime is language-agnostic on the tool side (there is a Kotlin tools-service, a Kotlin `kotlin-worker/` workflow worker, and a Ruby `ruby-worker/` port of the same worker).

## Modules

- `kotlin-worker/` — Kotlin workflow worker (the durable executor). Entry point `com.example.MainKt`. Polls Postgres for active workflows, claims leases, runs `progressWorkerFlow` in `Workflow.kt`. Runs as `deploy.replicas: 3` in compose to exercise the lease/fencing logic.
- `tools-service/` — Kotlin gRPC server (kotlinx.rpc + Netty) on `:50051` exposing `ToolsService` (`ListTools` / `ExecuteTool`). Tools are registered in `ToolRegistry.kt`.
- `proto/tools.proto` — single source of truth for the gRPC contract. Both Kotlin gradle modules wire the kotlinx.rpc plugin's `proto` source set to this directory directly; do not duplicate.
- `ruby-worker/` — Ruby port of the workflow worker. Same lease/fencing/event-sourcing protocol as `kotlin-worker/`, just in Ruby (`pg` + `grpc` + `concurrent-ruby`, no Rails framework). Runs as `deploy.replicas: 3` in compose. Entry point `bin/worker.rb`; `lib/` holds `db.rb`, `events.rb`, `lease.rb`, `lease_manager.rb`, `tools_client.rb`, `workflow.rb`. Kotlin `kotlin-worker/` owns the schema; ruby-worker never creates tables.
- `scripts/seed.sh` — inserts `UserInput` events directly into Postgres to kick off workflows. Subcommands `one` and `bulk`.

## Common commands

```bash
# Bring up everything (postgres + tools-service + kotlin-worker + ruby-worker)
docker compose up --build

# Run only postgres + tools-service (then run a worker locally against them)
docker compose up --build postgres tools-service

# Seed workflows so workers have something to pick up
./scripts/seed.sh one wf-demo "hello"
./scripts/seed.sh bulk 100 seed "hi"

# Build / run a Kotlin module locally (each module has its own gradle wrapper)
cd kotlin-worker && ./gradlew run
cd tools-service && ./gradlew run

# Build without running
./gradlew build
```

There is no test suite yet — `./gradlew test` runs against empty source sets.

When running `kotlin-worker` outside docker, set `DB_URL`, `DB_USER`, `DB_PASSWORD`, and `TOOLS_HOST` (default `localhost:50051`). The Ruby worker takes the same env vars (parses the `jdbc:` prefix off `DB_URL`); run it with `cd ruby-worker && bundle exec ruby bin/worker.rb`.

## Architecture — the parts that span files

**Event sourcing.** `EventsTable` (`Db.kt`) stores an append-only log keyed by `(workflow_id, seq)`. `Events` (`Events.kt`) is a `@Serializable sealed class` persisted as jsonb. Workflow state is derived by folding events via `List<Events>.reduce()`. A workflow is "ended" when its last event is `WorkflowEnded`.

**Lease + fencing token** (`Lease.kt`, `LeaseManager.kt`). The `leases` table holds one row per workflow with `holder_id`, `fencing_token`, `expires_at`. `acquireLease` uses an upsert with `WHERE expires_at < now() OR holder_id = self`, bumping the token on every acquire/renew. `releaseLease` *expires* the row instead of deleting it so the monotonic token survives — this is what stops zombies. Read the comment in `Events.kt` above `APPEND_SQL`: **every event append re-checks the caller's token against the current `leases.fencing_token` inside the same INSERT statement**, so a paused worker that wakes up after losing its lease cannot append. The leases row is the authoritative "highest token ever seen" for a workflow.

**Worker loop** (`Main.kt`, `Workflow.kt`). Each replica has a random UUID `WorkerId`. Main loop:
1. `readActiveWorkflowIds()` — SQL that finds workflows whose latest event is not `WorkflowEnded` AND whose lease has expired. This filtering is done in the DB so all replicas converge on the same candidate set without coordination.
2. Per workflow: dedupe via in-process `inFlight` set, gated by a `Semaphore(MAX_CONCURRENT_WORKFLOWS = 5)`.
3. `progressWorkerFlow` loads existing events, then launches two coroutines under one `coroutineScope`: the worker step loop and a 2s heartbeat that calls `LeaseManager.renew()`. Renew is mutex-guarded and only hits the DB when <2s remain. Each append uses `leaseMgr.lease.fencingToken` — if a renew bumped the token, the next append carries the new one; if the lease was lost, `renewLease` throws and the scope cancels.

**Tools client** (`ToolsClient.kt` in `kotlin-worker/`). A lazily-initialized kotlinx.rpc gRPC client pointed at `TOOLS_HOST`. The hardcoded demo flow in `Workflow.kt` calls `executeTool("echo", ...)` when it produces a `ToolUsed` event.

**Demo workflow shape.** `Workflow.kt` runs a fixed state machine (UserInput → AttemptTool → ToolUsed → AssistantResponse → ...) until `seq >= 12`, then writes `WorkflowEnded` and releases the lease. This is a stand-in for a real agent loop; the durability machinery around it is the actual product.

**Ruby port (`ruby-worker/`).** Mirrors the Kotlin worker 1:1. Translation notes:
- Coroutines → threads. `Concurrent::Semaphore(5)` caps in-flight workflows; `Concurrent::Set` dedupes (`add?` is the atomic claim). Both live on the poll-loop thread so `acquire` backpressures new spawns.
- Ruby's `pg` is blocking and not thread-safe across threads, so each active workflow uses **three** `PG::Connection`s: workflow thread, heartbeat thread, and a short-lived release conn. `LeaseManager` takes a `conn_factory` lambda so the heartbeat can mint its own.
- No structured concurrency: lost-lease propagation is a `@lost` flag on `LeaseManager` plus a raise from `renew_if_needed`. Workflow rescues, heartbeat polls the flag and exits.
- `lib/db.rb` parses the JDBC-style `DB_URL` (`jdbc:postgresql://...`) by stripping the `jdbc:` prefix so compose can use one env var shape for both workers.
- Same log prefixes as Kotlin (`[lease]`, `[append]`, `[worker=... wf=...]`). Same `Events.append` SQL — single-statement INSERT-SELECT-WHERE-fencing-token. Same `release` semantics — `UPDATE … SET expires_at = now()`, never `DELETE`.

## Conventions worth knowing

- The canonical proto lives at `proto/tools.proto`. Both Kotlin modules override `sourceSets["main"].proto` to point there — don't copy the file into module trees.
- DB schema is created by `SchemaUtils.create(...)` in `initDb()` (Exposed) on every boot. There are no migrations.
- Logging is `println` everywhere with `[lease]` / `[append]` / `[worker=... wf=...]` prefixes — preserve those tags when adding new log lines, the workflow logs are read by scanning prefixes.
- Logs in `Lease.kt`/`Events.kt` are part of how you debug the fencing logic — don't quiet them without a reason.
