FROM eclipse-temurin:21-jdk AS build

WORKDIR /app

COPY .mvn .mvn
COPY mvnw pom.xml ./

RUN chmod +x mvnw

RUN ./mvnw dependency:go-offline -B

COPY src ./src

RUN ./mvnw package -DskipTests -B


FROM eclipse-temurin:21-jre

# Local Compose explicitly selects dev.
ENV SPRING_PROFILES_ACTIVE=runtime

WORKDIR /app

COPY --from=build --chown=10001:10001 /app/target/sporthub-api-0.0.1-SNAPSHOT.jar app.jar
USER 10001:10001

EXPOSE 8080

ENTRYPOINT ["java", "-jar", "app.jar"]
