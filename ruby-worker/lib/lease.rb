require "time"

Lease = Struct.new(:workflow_id, :holder_id, :fencing_token, :expires_at, keyword_init: true)

module LeaseOps
  LEASE_DURATION_SECONDS = 30

  ACQUIRE_SQL = <<~SQL.freeze
    INSERT INTO leases (workflow_id, holder_id, fencing_token, expires_at)
    VALUES ($1, $2, 1, now() + interval '#{LEASE_DURATION_SECONDS} seconds')
    ON CONFLICT (workflow_id) DO UPDATE
      SET holder_id = excluded.holder_id,
          fencing_token = leases.fencing_token + 1,
          expires_at = now() + interval '#{LEASE_DURATION_SECONDS} seconds'
      WHERE leases.expires_at < now() OR leases.holder_id = excluded.holder_id
    RETURNING fencing_token, expires_at
  SQL

  RENEW_SQL = <<~SQL.freeze
    INSERT INTO leases (workflow_id, holder_id, fencing_token, expires_at)
    VALUES ($1, $2, 1, now() + interval '#{LEASE_DURATION_SECONDS} seconds')
    ON CONFLICT (workflow_id) DO UPDATE
      SET fencing_token = leases.fencing_token + 1,
          expires_at = now() + interval '#{LEASE_DURATION_SECONDS} seconds'
      WHERE leases.holder_id = $2
        AND leases.fencing_token = $3
        AND leases.expires_at >= now()
    RETURNING fencing_token, expires_at
  SQL

  RELEASE_SQL = <<~SQL.freeze
    UPDATE leases SET expires_at = now()
    WHERE workflow_id = $1 AND holder_id = $2 AND fencing_token = $3
  SQL

  def self.acquire(conn, workflow_id:, holder_id:)
    puts "Attempting to acquire lease for workflow #{workflow_id} and workerId = #{holder_id}"
    result = conn.exec_params(ACQUIRE_SQL, [workflow_id, holder_id])
    if result.ntuples.zero?
      puts "[lease] DENIED: workflow=#{workflow_id} holder=#{holder_id} reason=another holder owns active lease"
      nil
    else
      row = result[0]
      lease = Lease.new(
        workflow_id: workflow_id,
        holder_id: holder_id,
        fencing_token: row["fencing_token"].to_i,
        expires_at: Time.parse(row["expires_at"]),
      )
      puts "[lease] ACQUIRED: workflow=#{workflow_id} holder=#{holder_id} token=#{lease.fencing_token}"
      lease
    end
  end

  def self.renew(conn, workflow_id:, holder_id:, expected_token:)
    puts "Attempting to renew lease for workflow #{workflow_id} and workerId = #{holder_id}"
    result = conn.exec_params(RENEW_SQL, [workflow_id, holder_id, expected_token])
    if result.ntuples.zero?
      puts "[lease] LOST: workflow=#{workflow_id} holder=#{holder_id} token=#{expected_token} reason=token mismatch or expired"
      nil
    else
      row = result[0]
      lease = Lease.new(
        workflow_id: workflow_id,
        holder_id: holder_id,
        fencing_token: row["fencing_token"].to_i,
        expires_at: Time.parse(row["expires_at"]),
      )
      puts "[lease] RENEWED: workflow=#{workflow_id} holder=#{holder_id} token=#{lease.fencing_token}"
      lease
    end
  end

  def self.release(conn, workflow_id:, holder_id:, fencing_token:)
    result = conn.exec_params(RELEASE_SQL, [workflow_id, holder_id, fencing_token])
    if result.cmd_tuples.zero?
      puts "[lease] RELEASE DENIED: workflow=#{workflow_id} holder=#{holder_id} reason=not owner or token mismatch"
      false
    else
      puts "[lease] RELEASED: workflow=#{workflow_id} holder=#{holder_id} token=#{fencing_token}"
      true
    end
  end
end
