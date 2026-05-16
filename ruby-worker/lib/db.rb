require 'pg'
require 'uri'

module DB
  module_function

  def connect
    raw = ENV['DB_URL'] || 'jdbc:postgresql://localhost:5432/durable'
    stripped = raw.sub(/\Ajdbc:/, '')
    uri = URI.parse(stripped)
    PG::Connection.new(
      host: uri.host,
      port: uri.port || 5432,
      dbname: uri.path.sub(%r{\A/}, ''),
      user: ENV['DB_USER'] || 'durable',
      password: ENV['DB_PASSWORD'] || 'durable',
    )
  end
end
