# Container image for wallet-service.
#   docker build -t wallet-service .
#   docker compose up -d --build        # the service with MySQL and Redis (see docker-compose.yml)
#
# Two stages: Maven builds the jar in a JDK image; the runtime image has only a JRE, the app and a
# non-root user. Spring Boot's layered jar puts dependencies and application classes in separate
# layers, so a code change rebuilds and ships only the small application layer.

FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /workspace

# Dependencies first: this layer is reused until pom.xml changes.
COPY pom.xml .
RUN mvn -B -ntp dependency:go-offline

COPY src ./src
# Tests run in CI (.github/workflows/ci.yml) before this image is built.
RUN mvn -B -ntp -DskipTests package \
 && java -Djarmode=tools -jar target/wallet-service.jar extract --layers --launcher --destination target/extracted


FROM eclipse-temurin:17-jre
RUN groupadd --system wallet && useradd --system --gid wallet --no-create-home wallet
WORKDIR /app

COPY --from=build /workspace/target/extracted/dependencies/ ./
COPY --from=build /workspace/target/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/target/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/target/extracted/application/ ./

USER wallet
EXPOSE 8080
# Size the heap from the container's memory limit, not the host's.
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=3 \
  CMD curl -fsS http://localhost:8080/actuator/health/liveness || exit 1

ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
