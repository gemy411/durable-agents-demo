require "json"
require "events"

module Workflow
  module_function

  DELAY_SECONDS = 3.0

  def progress(workflow_id:, holder_id:, conn:, tools:, lease_mgr:)
    tag = "[worker=#{holder_id} wf=#{workflow_id}]"
    puts "#{tag} progressWorkerFlow start"
    puts "#{tag} reading existing events"
    events = Events.read_all(conn, workflow_id)
    latest_seq = events.length
    puts "#{tag} loaded #{events.size} events, latestSeq=#{latest_seq}"
    if events.any? { |e| e["type"] == "WorkflowEnded" }
      puts "#{tag} workflow already ended — skipping"
      return
    end

    puts "#{tag} worker loop starting at seq=#{latest_seq}"
    while latest_seq < 12
      puts "#{tag} seq=#{latest_seq} — waiting #{(DELAY_SECONDS * 1000).to_i}ms before next step"
      sleep DELAY_SECONDS
      break if lease_mgr.lost?

      last_event = events.last
      last_type = last_event["type"]
      puts "#{tag} seq=#{latest_seq} — last event: #{last_type}"

      payload =
        case last_type
        when "UserInput"          then Events.attempt_tool("Helpful tool", "Keefy keda")
        when "ToolUsed"           then Events.assistant_response("I've been a helpful boi!")
        when "AttemptTool"        then Events.tool_used("Helpful tool", "Tool succeeded")
        when "AssistantResponse"  then Events.attempt_tool("Helpful tool", "Keefy keda")
        when "WorkflowEnded"      then last_event
        end

      puts "#{tag} seq=#{latest_seq} — computed next payload: #{payload['type']}"

      if payload["type"] == "ToolUsed"
        puts "#{tag} seq=#{latest_seq} — executing tool 'echo'"
        resp = tools.execute_tool("echo", JSON.dump(from: holder_id))
        puts "#{tag} seq=#{latest_seq} — tool echo response: result=#{resp.result_json} err=#{resp.error}"
        payload = Events.tool_used("echo", "Tool succeeded")
      end

      token = lease_mgr.current_token
      puts "#{tag} seq=#{latest_seq} — renewing lease (fencingToken=#{token})"
      begin
        lease_mgr.renew_if_needed
      rescue => e
        puts "#{tag} seq=#{latest_seq} — renew failed: #{e.message}, stopping worker"
        return
      end
      token = lease_mgr.current_token

      puts "#{tag} seq=#{latest_seq} — appending event: #{payload['type']}"
      new_seq = Events.append(
        conn,
        workflow_id: workflow_id,
        holder_id: holder_id,
        fencing_token: token,
        payload: payload,
      )
      if new_seq.nil?
        puts "#{tag} seq=#{latest_seq} — appendEvent returned null (lost lease?), stopping worker"
        return
      end
      events << payload
      latest_seq = new_seq
      puts "#{tag} seq=#{latest_seq} — appended seq=#{new_seq} payload=#{payload}"
    end

    puts "#{tag} loop complete at seq=#{latest_seq} — appending WorkflowEnded"
    Events.append(
      conn,
      workflow_id: workflow_id,
      holder_id: holder_id,
      fencing_token: lease_mgr.current_token,
      payload: Events.workflow_ended,
    )
    puts "#{tag} progressWorkerFlow done"
  end
end
