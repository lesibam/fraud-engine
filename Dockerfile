FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -q -B dependency:go-offline || true
COPY src ./src
RUN mvn -q -B -DskipTests package

FROM eclipse-temurin:25-jre
WORKDIR /app
RUN useradd -r -u 1001 fraud || true
COPY --from=build /app/target/*.jar app.jar
USER fraud
EXPOSE 10080
ENTRYPOINT ["java", "-jar", "app.jar"]
