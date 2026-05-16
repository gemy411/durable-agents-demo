#!/usr/bin/env ruby
$LOAD_PATH.unshift(File.expand_path("../lib", __dir__))

require "securerandom"
require "set"
require "concurrent"
require "db"
require "events"
require "lease"
require "lease_manager"
require "tools_client"
require "workflow"

HOLDER_ID = "ruby-worker-#{SecureRandom.uuid}"
MAX_CONCURRENT = 5
POLL_INTERVAL = 5.0
POLL_JITTER = 0.5

$stdout.sync = true

def run_workflow(workflow_id, tools)
  conn = DB.connect
  lease_mgr = LeaseManager.new(-> { DB.connect }, workflow_id, HOLDER_ID)
  acquired = lease_mgr.acquire
  unless acquired
    puts "Couldn't claim workflow #{workflow_id}"
    return
  end
  begin
    lease_mgr.start_heartbeat
    Workflow.progress(
      workflow_id: workflow_id,
      holder_id: HOLDER_ID,
      conn: conn,
      tools: tools,
      lease_mgr: lease_mgr,
    )
    puts "Done working on #{workflow_id}"
  ensure
    begin
      lease_mgr.release
    rescue => e
      warn "[worker=#{HOLDER_ID} wf=#{workflow_id}] release error: #{e.message}"
    end
    begin
      conn.close
    rescue
    end
  end
end

puts "[worker=#{HOLDER_ID}] starting; tools=#{ENV['TOOLS_HOST']}"

semaphore = Concurrent::Semaphore.new(MAX_CONCURRENT)
in_flight = Concurrent::Set.new
tools = ToolsClient.new

loop do
  conn = DB.connect
  ids =
    begin
      Events.read_active_workflow_ids(conn)
    ensure
      conn.close
    end

  active = ids.reject { |id| in_flight.include?(id) }

  if active.empty?
    puts "Nothing to do, I'll wait in the void!" if in_flight.empty?
    sleep(POLL_INTERVAL + (rand - 0.5) * 2 * POLL_JITTER)
    next
  end

  active.each do |wf_id|
    next unless in_flight.add?(wf_id)
    semaphore.acquire
    Thread.new(wf_id) do |id|
      begin
        run_workflow(id, tools)
      rescue => e
        warn "[worker=#{HOLDER_ID} wf=#{id}] error: #{e.class}: #{e.message}"
        warn e.backtrace.first(5).join("\n")
      ensure
        in_flight.delete(id)
        semaphore.release
      end
    end
  end

  sleep(POLL_INTERVAL + (rand - 0.5) * 2 * POLL_JITTER)
end
