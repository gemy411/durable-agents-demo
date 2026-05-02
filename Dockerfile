# syntax=docker/dockerfile:1.7
FROM gradle:8-jdk21-alpine AS build
WORKDIR /home/gradle/src
COPY build.gradle.kts settings.gradle.kts ./
COPY src ./src
RUN --mount=type=cache,target=/home/gradle/.gradle,uid=1000,gid=1000 \
    --mount=type=cache,target=/home/gradle/src/.gradle,uid=1000,gid=1000 \
    --mount=type=cache,target=/home/gradle/src/build,uid=1000,gid=1000 \
    gradle jar --no-daemon && \
    cp build/libs/*.jar /tmp/app.jar

FROM amazoncorretto:21-alpine AS runtime
COPY --from=build /tmp/app.jar /app/app.jar
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
