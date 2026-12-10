# Stage 1: Gradle 빌드 및 Spring Boot Layered JAR 추출
FROM eclipse-temurin:17-jdk-jammy AS builder
WORKDIR /workspace

COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
COPY docker/was/prefetch-dependencies.gradle /tmp/prefetch-dependencies.gradle

# 의존성 JAR 를 먼저 받아 별도 레이어로 캐시합니다.
#   src 보다 먼저 두어야 코드만 바뀐 빌드에서 Gradle 의존성을 다시 받지 않습니다.
#   (`gradle dependencies` 는 그래프만 출력하고 JAR 는 받지 않으므로 init 스크립트로 실제 다운로드)
RUN chmod +x ./gradlew \
    && ./gradlew --no-daemon --init-script /tmp/prefetch-dependencies.gradle prefetchDependencies

COPY src ./src

# --offline: 위 레이어에서 받은 JAR 만으로 빌드되는지 보장 (빠진 의존성이 있으면 여기서 실패)
RUN ./gradlew bootJar --no-daemon --offline \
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

# MaxRAMPercentage 60: 컨테이너 limit 1536Mi 기준 힙 상한 약 920Mi.
#   5차 부하테스트 실측 RSS 804MiB 중 힙 299MiB → 힙 외(메타스페이스·코드 캐시·스레드 스택·GC 구조) 약 500MiB.
#   75%(1152Mi)면 힙이 상한까지 커질 때 1152 + 500 ≈ 1650Mi 로 limit 을 넘어 OOMKilled 가능, 60%는 약 1420Mi 로 limit 안.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=60.0", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/app.jar"]
