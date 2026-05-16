# syntax=docker/dockerfile:1.7
# Build context = repo root, so we can pull in ../proto alongside ruby-worker/

# Stage 1: generate Ruby proto stubs.
# grpc-tools ships precompiled plugin binaries for x86_64 only, so this
# stage is pinned to amd64 (runs under emulation on arm64 hosts).
FROM --platform=linux/amd64 ruby:3.3-slim AS protogen
RUN gem install grpc-tools --no-document
COPY proto /proto
RUN mkdir -p /gen && \
    grpc_tools_ruby_protoc \
      -I /proto \
      --ruby_out=/gen \
      --grpc_out=/gen \
      /proto/tools.proto

# Stage 2: native runtime image.
FROM ruby:3.3-slim
RUN apt-get update && apt-get install -y --no-install-recommends \
    build-essential \
    libpq-dev \
    && rm -rf /var/lib/apt/lists/*

ENV BUNDLE_PATH=/usr/local/bundle

WORKDIR /app
COPY ruby-worker/Gemfile ./
RUN bundle install

COPY --from=protogen /gen ./lib/proto
COPY ruby-worker/lib ./lib
COPY ruby-worker/bin ./bin
COPY ruby-worker/test_connection.rb ./

ENTRYPOINT ["bundle", "exec", "ruby", "bin/worker.rb"]
