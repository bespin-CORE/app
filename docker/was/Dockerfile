# Stage 1: Gradle 빌드 및 Spring Boot Layered JAR 추출
FROM eclipse-temurin:17-jdk-jammy AS builder
WORKDIR /workspace

COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle

# 의존성만 먼저 받아 별도 레이어로 캐시합니다.
#   src 보다 먼저 두어야 코드만 바뀐 빌드에서 Gradle 의존성을 다시 받지 않습니다.
RUN chmod +x ./gradlew && ./gradlew dependencies --no-daemon > /dev/null

COPY src ./src

RUN ./gradlew bootJar --no-daemon \
    && cp build/libs/spring-petclinic-*-SNAPSHOT.jar /workspace/app.jar \
    && java -Djarmode=tools -jar /workspace/app.jar extract --layers --destination /workspace/extracted

# Stage 2: 경량 Alpine JRE 실행 (Non-Root, Layered JAR)
FROM eclipse-temurin:17-jre-alpine
WORKDIR /app

ENV TZ=Asia/Seoul
RUN apk add --no-cache tzdata \
    && ln -snf /usr/share/zoneinfo/$TZ /etc/localtime && echo $TZ > /etc/timezone \
    && addgroup -S vetcore && adduser -S -G vetcore vetcore

# 앱 파일은 root 소유(읽기 전용)로 두고 실행만 vetcore 로 합니다 → 앱이 자기 jar·클래스를 고칠 수 없음
COPY --from=builder /workspace/extracted/dependencies/ ./
COPY --from=builder /workspace/extracted/spring-boot-loader/ ./
COPY --from=builder /workspace/extracted/snapshot-dependencies/ ./
COPY --from=builder /workspace/extracted/application/ ./

USER vetcore
EXPOSE 8080 8081

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/app.jar"]
