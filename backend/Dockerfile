# Production image for the API. Build context: backend/
# Stage 1 compiles with Maven on JDK 25 (Java 23 language level, docs/00 P-01); stage 2 runs on a JRE as a non-root user.
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /src
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q -DskipTests package && cp target/*.jar /app.jar

FROM eclipse-temurin:25-jre
RUN groupadd --system app && useradd --system --gid app --home /app app && mkdir -p /app/storage && chown -R app:app /app
WORKDIR /app
COPY --from=build /app.jar /app/app.jar
USER app
ENV TZ=UTC FILE_STORAGE_LOCAL_ROOT=/app/storage JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -Duser.timezone=UTC"
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
