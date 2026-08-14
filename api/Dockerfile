# Basic multi-stage build for local/CI use. The optimised ARM64/Graviton image, digest
# pinning, and non-root/read-only hardening from docs/06-SECURITY.md §10 land in M8 — this
# is deliberately simple until deployment is the thing being worked on.

FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /workspace

COPY pom.xml .
COPY core/pom.xml core/pom.xml
COPY generator/pom.xml generator/pom.xml
COPY api/pom.xml api/pom.xml
COPY .mvn .mvn
COPY mvnw .
RUN chmod +x mvnw

COPY core/src core/src
COPY api/src api/src

RUN ./mvnw -pl api -am package -DskipTests

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /workspace/api/target/api-*.jar app.jar

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
