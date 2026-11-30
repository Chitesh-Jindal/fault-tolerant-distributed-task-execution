# Build the application and prepare the standalone worker classpath.
FROM maven:3.9.9-eclipse-temurin-17 AS build
WORKDIR /workspace
COPY pom.xml .
COPY src ./src
RUN mvn --batch-mode --no-transfer-progress dependency:copy-dependencies package -DskipTests

# Coordinator and worker share the same image; Compose supplies different commands.
FROM eclipse-temurin:17-jre
RUN apt-get update \
    && apt-get install -y --no-install-recommends ffmpeg \
    && rm -rf /var/lib/apt/lists/*
WORKDIR /app
COPY --from=build /workspace/target/*.jar /app/app.jar
COPY --from=build /workspace/target/classes /app/classes
COPY --from=build /workspace/target/dependency /app/dependency
RUN mkdir -p /app/data/tasks
EXPOSE 8080
CMD ["java", "-jar", "/app/app.jar"]
