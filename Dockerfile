# Runs the jar that ./gradlew bootJar builds on the host. Build the jar first.
FROM eclipse-temurin:21-jre

# The server needs no root rights inside the container.
RUN useradd --system --no-create-home liftcode
USER liftcode

WORKDIR /app
COPY build/libs/liftcode-server-0.0.1-SNAPSHOT.jar app.jar

EXPOSE 8080
# Settings and secrets come from environment variables when the container starts, and JVM options from
# JAVA_TOOL_OPTIONS, so that one image serves every machine.
ENTRYPOINT ["java", "-jar", "app.jar"]
