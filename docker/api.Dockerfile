FROM maven:3.9.9-eclipse-temurin-21-alpine AS build

WORKDIR /build
COPY se06-frontline-tickets-api/pom.xml ./pom.xml
RUN mvn -B dependency:go-offline
COPY se06-frontline-tickets-api/src ./src
RUN mvn -B -DskipTests package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /build/target/*.jar /app/app.jar
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
