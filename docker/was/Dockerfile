# Stage 1: Gradle 빌드 및 Spring Boot Layered JAR 추출
FROM eclipse-temurin:17-jdk-jammy AS builder
WORKDIR /workspace

COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
COPY src ./src

RUN chmod +x ./gradlew && ./gradlew bootJar --no-daemon \
    && cp build/libs/spring-petclinic-*-SNAPSHOT.jar /workspace/app.jar \
    && java -Djarmode=tools -jar /workspace/app.jar extract --layers --destination /workspace/extracted

# Stage 2: 경량 Alpine JRE 실행 (Non-Root, Layered JAR)
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

ENV TZ=Asia/Seoul
RUN apk add --no-cache tzdata \
    && ln -snf /usr/share/zoneinfo/$TZ /etc/localtime && echo $TZ > /etc/timezone \
    && addgroup -S vetcore && adduser -S -G vetcore vetcore

COPY --chown=vetcore:vetcore --from=builder /workspace/extracted/dependencies/ ./
COPY --chown=vetcore:vetcore --from=builder /workspace/extracted/spring-boot-loader/ ./
COPY --chown=vetcore:vetcore --from=builder /workspace/extracted/snapshot-dependencies/ ./
COPY --chown=vetcore:vetcore --from=builder /workspace/extracted/application/ ./

USER vetcore
EXPOSE 8080 8081

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/app.jar"]
