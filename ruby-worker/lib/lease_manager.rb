require "lease"

class LeaseManager
  attr_reader :lease

  def initialize(conn_factory, workflow_id, holder_id)
    @conn_factory = conn_factory
    @workflow_id = workflow_id
    @holder_id = holder_id
    @mutex = Mutex.new
    @lease = nil
    @lost = false
    @heartbeat = nil
    @hb_conn = nil
  end

  def acquire
    conn = @conn_factory.call
    begin
      @lease = LeaseOps.acquire(conn, workflow_id: @workflow_id, holder_id: @holder_id)
      !@lease.nil?
    ensure
      conn.close
    end
  end

  def start_heartbeat
    @hb_conn = @conn_factory.call
    @heartbeat = Thread.new do
      begin
        puts "[worker=#{@holder_id} wf=#{@workflow_id}] heartbeat job started"
        loop do
          sleep 0.5
          break if @lost
          begin
            renew_if_needed(@hb_conn)
          rescue => e
            puts "[lease] heartbeat exiting: #{e.message}"
            break
          end
        end
      ensure
        begin
          @hb_conn&.close
        rescue
        end
      end
    end
  end

  def renew_if_needed(conn = nil)
    @mutex.synchronize do
      return if @lost
      return if @lease.nil?
      remaining = @lease.expires_at - Time.now
      return if remaining > 2
      conn ||= (@hb_conn ||= @conn_factory.call)
      new_lease = LeaseOps.renew(
        conn,
        workflow_id: @lease.workflow_id,
        holder_id: @lease.holder_id,
        expected_token: @lease.fencing_token,
      )
      if new_lease.nil?
        @lost = true
        puts "[lease] LOST: workflow=#{@workflow_id} holder=#{@holder_id}"
        raise "Lease renewing failed"
      end
      @lease = new_lease
    end
  end

  def lost?
    @lost
  end

  def current_token
    @mutex.synchronize { @lease&.fencing_token }
  end

  def release
    if @heartbeat
      @lost = true
      @heartbeat.join(1)
      @heartbeat = nil
    end
    return unless @lease
    conn = @conn_factory.call
    begin
      LeaseOps.release(
        conn,
        workflow_id: @lease.workflow_id,
        holder_id: @lease.holder_id,
        fencing_token: @lease.fencing_token,
      )
    ensure
      conn.close
    end
  end
end
