FROM maven:3.9.9-eclipse-temurin-21 AS build
WORKDIR /build

# Use the image's Maven binary so Windows checkout line endings do not affect the build.
COPY pom.xml ./
COPY src/main/ src/main/
RUN --mount=type=cache,target=/root/.m2/repository \
    mvn -B -ntp -Dmaven.test.skip=true package

FROM eclipse-temurin:21-jre-alpine
WORKDIR /app
COPY --from=build /build/target/*.jar /app/eventcraft.jar
USER 10001:10001
EXPOSE 8080
ENTRYPOINT ["sh", "-c", "exec java -jar /app/eventcraft.jar --server.address=0.0.0.0 --server.port=\"${PORT:-8080}\""]
