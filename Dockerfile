# ══════════════════════════════════════════════════════════════════════════
# Multi-stage build: Maven build container → slim JRE runtime.
# Layered-JAR extraction keeps dependency layers cached across code changes,
# so rebuilds after a one-line edit ship kilobytes, not the whole fat jar.
# ══════════════════════════════════════════════════════════════════════════

# ── Stage 1: build ─────────────────────────────────────────────────────────
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /workspace

# Dependency layer first (cached until pom.xml changes)
COPY pom.xml .
RUN mvn -q dependency:go-offline

COPY src ./src
RUN mvn -q package -DskipTests

# Explode Spring Boot layers for optimal image caching
RUN java -Djarmode=layertools -jar target/meridian-1.0.0.jar extract --destination extracted

# ── Stage 2: runtime ───────────────────────────────────────────────────────
FROM eclipse-temurin:21-jre
WORKDIR /app

# Never run as root
RUN groupadd --system meridian && useradd --system --gid meridian meridian
USER meridian

COPY --from=build /workspace/extracted/dependencies/ ./
COPY --from=build /workspace/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/extracted/application/ ./

EXPOSE 8080
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
