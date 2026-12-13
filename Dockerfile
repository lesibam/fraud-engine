# Layered Spring Boot image: dependency layers first (cache-friendly), application last.
# NOTE: builds against Maven Central directly (the GCS mirror used in CI via
# .github/maven-settings.xml hung through this dev VM's NAT; retry loops below
# absorb transient transfer failures).
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /app
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 \
    for i in 1 2 3; do mvn -B --no-transfer-progress -DskipTests package && break || { echo "package attempt $i failed, retrying"; sleep 5; }; done; \
    mvn -B --no-transfer-progress -DskipTests package && \
    java -Djarmode=tools -jar target/fraud-engine-1.0.0-SNAPSHOT.jar extract --launcher --layers dependencies,spring-boot-loader,snapshot-dependencies,application --destination /layers

FROM eclipse-temurin:25-jre
WORKDIR /app
RUN useradd -r -u 1001 fraud || true; \
    mkdir -p /app/logs && chown fraud:fraud /app/logs
COPY --from=build /layers/dependencies/ ./
COPY --from=build /layers/spring-boot-loader/ ./
COPY --from=build /layers/snapshot-dependencies/ ./
COPY --from=build /layers/application/ ./
USER fraud
EXPOSE 11080
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
