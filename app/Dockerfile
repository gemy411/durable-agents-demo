# syntax=docker/dockerfile:1.7
# Build context = repo root, so we can pull in ../proto alongside app/
FROM gradle:8-jdk21-alpine AS build
WORKDIR /home/gradle/src
COPY proto ./proto
COPY app ./app
WORKDIR /home/gradle/src/app
RUN --mount=type=cache,target=/home/gradle/.gradle,uid=1000,gid=1000,sharing=locked \
    --mount=type=cache,target=/home/gradle/src/app/.gradle,uid=1000,gid=1000,sharing=locked \
    --mount=type=cache,target=/home/gradle/src/app/build,uid=1000,gid=1000,sharing=locked \
    gradle installDist --no-daemon && \
    cp -r build/install/app /tmp/dist

FROM amazoncorretto:21-alpine AS runtime
COPY --from=build /tmp/dist /app
ENTRYPOINT ["/app/bin/app"]
