# syntax=docker/dockerfile:1
# Shared multi-stage image for every Spring Boot unit in services/.
# Usage: docker build --build-arg SERVICE=bidding-service .
# Only Docker is required on the host: the JDK and Gradle run inside the build stage.

# The build stage does NOT depend on SERVICE, so BuildKit builds it once and reuses it for
# every service image (one Gradle run instead of five competing ones).
FROM eclipse-temurin:21-jdk AS build
WORKDIR /workspace
COPY gradlew settings.gradle build.gradle ./
COPY gradle gradle
COPY services services
RUN sed -i 's/\r$//' gradlew && chmod +x gradlew
RUN --mount=type=cache,target=/root/.gradle \
    ./gradlew --no-daemon -q bootJar -x test

FROM eclipse-temurin:21-jre
ARG SERVICE
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system app && useradd --system --gid app app
WORKDIR /app
COPY --from=build /workspace/services/${SERVICE}/build/libs/app.jar app.jar
USER app
# UTC everywhere (AGENTS.md guardrail 3); container-aware heap sizing.
ENV TZ=UTC \
    JAVA_TOOL_OPTIONS="-Duser.timezone=UTC -XX:MaxRAMPercentage=75"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
