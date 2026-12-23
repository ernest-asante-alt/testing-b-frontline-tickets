FROM maven:3.9.9-eclipse-temurin-21-alpine

WORKDIR /app

# Cache Maven dependencies and plugin artifacts first
COPY se07-api-testing/pom.xml ./pom.xml
RUN mvn -B dependency:go-offline dependency:resolve-plugins

# Copy test sources and resources and cache test/surefire plugin artifacts
COPY se07-api-testing/src ./src
RUN mvn -B test -DskipTests

ENV API_BASE_URL=http://host.docker.internal:8080

ENTRYPOINT ["sh", "-c", "mvn -B test -Dapi.baseUrl=${API_BASE_URL}"]
