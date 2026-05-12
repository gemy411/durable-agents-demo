$LOAD_PATH.unshift File.expand_path('lib/proto', __dir__)

require 'tools_pb'
require 'tools_services_pb'

host = ENV.fetch('TOOLS_HOST', 'localhost:50051')
puts "[rails-worker] connecting to #{host}"

stub = Tools::ToolsService::Stub.new(host, :this_channel_is_insecure)

list = nil
attempt = 0
begin
  attempt += 1
  list = stub.list_tools(Tools::ListToolsRequest.new)
rescue GRPC::Unavailable
  raise if attempt >= 10
  puts "[rails-worker] tools-service not ready (attempt #{attempt}), retrying..."
  sleep 1
  retry
end
puts "[rails-worker] tools: #{list.tools.map { |t| "#{t.name} (#{t.description})" }.join(', ')}"

exec_resp = stub.execute_tool(
  Tools::ExecuteToolRequest.new(name: 'echo', args_json: '{"hello":"from rails-worker"}')
)
puts "[rails-worker] echo -> result=#{exec_resp.result_json.inspect} err=#{exec_resp.error.inspect}"
