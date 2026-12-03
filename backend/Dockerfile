# syntax=docker/dockerfile:1.7

# Build stage: the Maven image is pinned to the project's Java and Maven lines.
# Tests are intentionally not run in the image build; CI runs them separately
# against the isolated PostgreSQL test database.
FROM maven:3.10.0-eclipse-temurin-25 AS build

WORKDIR /workspace

COPY pom.xml ./
RUN mvn -B -ntp -Dmaven.test.skip=true dependency:go-offline

COPY src ./src
RUN mvn -B -ntp -Dmaven.test.skip=true package

# Runtime stage: JRE only, non-root user, no build tools or source.
FROM eclipse-temurin:25-jre-jammy AS runtime

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system salaryai \
    && useradd --system --gid salaryai --uid 10001 --home-dir /app salaryai

WORKDIR /app

COPY --from=build --chown=salaryai:salaryai \
    /workspace/target/salaryai-api-0.0.1-SNAPSHOT.jar /app/app.jar

USER salaryai

EXPOSE 8080

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD ["curl", "--fail", "--silent", "--show-error", "--max-time", "4", \
         "http://127.0.0.1:8080/actuator/health/liveness"]

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-XX:+ExitOnOutOfMemoryError", \
            "-jar", "/app/app.jar"]
