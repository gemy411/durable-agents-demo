require 'json'

module Events
  module_function

  def user_input(input)
    { 'type' => 'UserInput', 'input' => input }
  end

  def assistant_response(response)
    { 'type' => 'AssistantResponse', 'response' => response }
  end

  def tool_used(name, result)
    { 'type' => 'ToolUsed', 'name' => name, 'result' => result }
  end

  def attempt_tool(name, reason)
    { 'type' => 'AttemptTool', 'name' => name, 'reason' => reason }
  end

  def workflow_ended
    { 'type' => 'WorkflowEnded' }
  end

  READ_ALL_SQL = <<~SQL.freeze
    SELECT payload FROM events WHERE workflow_id = $1 ORDER BY seq
  SQL

  def read_all(conn, workflow_id)
    conn.exec_params(READ_ALL_SQL, [workflow_id]).map { |row| JSON.parse(row['payload']) }
  end

  ACTIVE_WORKFLOW_IDS_SQL = <<~SQL.freeze
    SELECT e.workflow_id
    FROM events e
    WHERE e.seq = (SELECT MAX(seq) FROM events WHERE workflow_id = e.workflow_id)
      AND e.payload->>'type' <> 'WorkflowEnded'
      AND NOT EXISTS (
          SELECT 1 FROM leases l
          WHERE l.workflow_id = e.workflow_id
            AND l.expires_at > now()
      )
    ORDER BY e.workflow_id
  SQL

  def read_active_workflow_ids(conn)
    conn.exec(ACTIVE_WORKFLOW_IDS_SQL).map { |row| row['workflow_id'] }
  end

  # Single-statement conditional INSERT — the fencing-token check runs in the same
  # row-version snapshot as the INSERT, so a zombie holder with a stale token cannot append.
  APPEND_SQL = <<~SQL.freeze
    INSERT INTO events (workflow_id, seq, holder_id, payload)
    SELECT $1, COALESCE((SELECT MAX(seq) FROM events WHERE workflow_id = $2), 0) + 1, $3, $4::jsonb
    WHERE $5 >= COALESCE((SELECT fencing_token FROM leases WHERE workflow_id = $6), 0)
    RETURNING id, workflow_id, seq, holder_id, created_at
  SQL

  def append(conn, workflow_id:, holder_id:, fencing_token:, payload:)
    payload_json = JSON.generate(payload)
    result = conn.exec_params(APPEND_SQL, [
      workflow_id,
      workflow_id,
      holder_id,
      payload_json,
      fencing_token,
      workflow_id,
    ])
    if result.ntuples.zero?
      puts "[append] REJECTED: workflow=#{workflow_id} stale token=#{fencing_token}"
      nil
    else
      result[0]['seq'].to_i
    end
  end
end
