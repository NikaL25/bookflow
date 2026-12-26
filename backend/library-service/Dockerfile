# syntax=docker/dockerfile:1
# Multi-stage build for BookFlow Library Service (Java 21)
FROM maven:3.9.9-eclipse-temurin-21-alpine AS builder
WORKDIR /build

COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -DskipTests package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

RUN addgroup -S bookflow && adduser -S bookflow -G bookflow
COPY --from=builder /build/target/*.jar app.jar
RUN chown bookflow:bookflow /app/app.jar

USER bookflow
EXPOSE 8082

HEALTHCHECK --interval=15s --timeout=5s --start-period=25s --retries=5 \
  CMD wget -qO- http://127.0.0.1:${PORT:-8082}/actuator/health | grep -q '"status":"UP"' || exit 1

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=50.0", "-Duser.timezone=UTC", "-jar", "/app/app.jar"]
