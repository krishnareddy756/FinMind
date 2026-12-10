# syntax=docker/dockerfile:1.7
FROM eclipse-temurin:21-jdk-alpine AS build
RUN apk add --no-cache maven
WORKDIR /workspace
COPY pom.xml .
COPY libs libs
COPY services/api-gateway/pom.xml services/api-gateway/pom.xml
COPY services/identity-service/pom.xml services/identity-service/pom.xml
COPY services/consent-service/pom.xml services/consent-service/pom.xml
COPY services/expense-service/pom.xml services/expense-service/pom.xml
COPY services/analytics-service/pom.xml services/analytics-service/pom.xml
COPY services/portfolio-service/pom.xml services/portfolio-service/pom.xml
COPY services/news-service/pom.xml services/news-service/pom.xml
COPY services/ai-cfo-service/pom.xml services/ai-cfo-service/pom.xml
COPY services/portfolio-service/src services/portfolio-service/src
RUN --mount=type=cache,target=/root/.m2 mvn -B -pl services/portfolio-service -am -DskipTests package

FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S finmind && adduser -S -u 10001 finmind -G finmind && apk add --no-cache curl
USER 10001
WORKDIR /app
COPY --from=build /workspace/services/portfolio-service/target/portfolio-service-*.jar app.jar
EXPOSE 8085
HEALTHCHECK --interval=15s --timeout=5s --retries=5 CMD curl -fsS http://localhost:8085/actuator/health/readiness || exit 1
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-XX:+UseG1GC", "-jar", "app.jar"]
