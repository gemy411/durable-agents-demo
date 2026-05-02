# syntax=docker/dockerfile:1.7
FROM gradle:8-jdk21-alpine AS build
WORKDIR /home/gradle/src
COPY . .
RUN --mount=type=cache,target=/home/gradle/.gradle,uid=1000,gid=1000,sharing=locked \
    --mount=type=cache,target=/home/gradle/src/.gradle,uid=1000,gid=1000,sharing=locked \
    --mount=type=cache,target=/home/gradle/src/proto/build,uid=1000,gid=1000,sharing=locked \
    --mount=type=cache,target=/home/gradle/src/lease-service/build,uid=1000,gid=1000,sharing=locked \
    gradle :lease-service:installDist --no-daemon && \
    cp -r lease-service/build/install/lease-service /tmp/dist

FROM amazoncorretto:21-alpine AS runtime
COPY --from=build /tmp/dist /app/lease-service
ENTRYPOINT ["/app/lease-service/bin/lease-service"]
