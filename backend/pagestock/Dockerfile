# syntax=docker/dockerfile:1

# Stap 1: de jar bouwen. De Maven-cache blijft bewaard tussen builds (sneller herbouwen).
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -q -DskipTests package

# Stap 2: alleen de JRE en de jar, zonder Maven en broncode
FROM eclipse-temurin:17-jre
WORKDIR /app

# De applicatie draait niet als root
RUN groupadd --system pagestock && useradd --system --gid pagestock --no-create-home pagestock

COPY --from=build /app/target/*.jar app.jar
USER pagestock
EXPOSE 8080

# Gezond = de API antwoordt en bereikt de database (/categories is publiek en leest uit MySQL)
HEALTHCHECK --interval=30s --timeout=5s --start-period=90s --retries=3 \
    CMD curl -fsS -o /dev/null http://localhost:8080/categories || exit 1

ENTRYPOINT ["java", "-jar", "app.jar"]
