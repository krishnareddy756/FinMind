FROM eclipse-temurin:21-jdk-alpine AS build
WORKDIR /workspace
COPY pom.xml .
COPY libs libs
COPY services/portfolio-service services/portfolio-service
RUN apk add --no-cache maven && mvn -B -pl services/portfolio-service -am -DskipTests package

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S finmind && adduser -S -u 10001 finmind -G finmind && apk add --no-cache curl
USER 10001
WORKDIR /app
COPY --from=build /workspace/services/portfolio-service/target/*.jar app.jar
EXPOSE 8085
HEALTHCHECK --interval=15s --timeout=5s --retries=5 CMD curl -fsS http://localhost:8085/actuator/health/readiness || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-XX:+UseG1GC", "-jar", "app.jar"]
