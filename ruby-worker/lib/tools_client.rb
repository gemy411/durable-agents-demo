$LOAD_PATH.unshift File.expand_path('proto', __dir__)

require 'tools_pb'
require 'tools_services_pb'

class ToolsClient
  def initialize(host = ENV['TOOLS_HOST'] || 'localhost:50051')
    @stub = Tools::ToolsService::Stub.new(host, :this_channel_is_insecure)
  end

  def list_tools
    @stub.list_tools(Tools::ListToolsRequest.new)
  end

  def execute_tool(name, args_json)
    @stub.execute_tool(Tools::ExecuteToolRequest.new(name: name, args_json: args_json))
  end
end
