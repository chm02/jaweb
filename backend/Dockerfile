FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY pom.xml .
COPY src ./src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:17-jre
WORKDIR /app
RUN useradd --system --uid 10001 --create-home jaweb
COPY --from=build --chown=jaweb:jaweb /workspace/target/jaweb-backend-0.0.1-SNAPSHOT.jar /app/jaweb.jar
ENV SPRING_PROFILES_ACTIVE=prod
EXPOSE 8080
USER 10001:10001
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/jaweb.jar"]
