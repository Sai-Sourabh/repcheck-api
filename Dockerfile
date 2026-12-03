# Build
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q -B dependency:go-offline
COPY src ./src
RUN mvn -q -B package -DskipTests

# Run
FROM eclipse-temurin:17-jre
WORKDIR /app
COPY --from=build /app/target/repcheck-api-*.jar app.jar
EXPOSE 8080
# Tuned for a small free instance (0.1 CPU, 512 MB): a single-threaded GC and the
# quick C1 compiler start Spring Boot noticeably faster on one slow core.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+UseSerialGC", "-XX:TieredStopAtLevel=1", "-Xss512k", "-Dspring.jmx.enabled=false", "-jar", "app.jar"]
