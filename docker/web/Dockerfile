# 빌드 컨텍스트: 레포 루트 (docker build -f docker/web/Dockerfile .)
#   정적 파일(src/main/resources/static)을 함께 넣기 위해 루트에서 빌드합니다.
# nginx stable 라인 (1.27 은 mainline 종료 라인이라 보안 패치가 나오지 않음)

# webjars 단계 (k6 8차 JFR 후속, 12/11): font-awesome webjar 를 받아 풀어 둡니다.
#   - 버전은 build.gradle webjarsFontawesomeVersion, 템플릿 layout.html 의 고정 경로와 같아야 합니다.
#   - 무결성: Maven Central jar 의 SHA-256 을 고정합니다(버전을 올리면 함께 바꿉니다).
FROM nginx:1.30-alpine AS webjars
ARG FA_VERSION=4.7.0
ARG FA_SHA256=d786751120afe993113902d3eaccb4f596cfd5c98583a2abd76f6a57a8af865a
RUN wget -q -O /tmp/fa.jar "https://repo1.maven.org/maven2/org/webjars/npm/font-awesome/${FA_VERSION}/font-awesome-${FA_VERSION}.jar"     && echo "${FA_SHA256}  /tmp/fa.jar" | sha256sum -c -     && mkdir -p /tmp/fa /out     && unzip -q /tmp/fa.jar -d /tmp/fa     && mv /tmp/fa/META-INF/resources/webjars /out/webjars

FROM nginx:1.30-alpine

ENV TZ=Asia/Seoul
RUN apk add --no-cache tzdata \
    && ln -snf /usr/share/zoneinfo/$TZ /etc/localtime && echo $TZ > /etc/timezone \
    && rm -f /etc/nginx/conf.d/default.conf \
    && rm -rf /usr/share/nginx/html/*
COPY docker/web/nginx-main.conf /etc/nginx/nginx.conf
COPY docker/web/nginx.conf /etc/nginx/conf.d/default.conf

# 정적 파일(css·fonts·images)은 WEB 이 직접 응답 → /usr/share/nginx/html/resources/...
COPY src/main/resources/static/ /usr/share/nginx/html/
# webjars(font-awesome) 도 WEB 이 직접 응답 → /usr/share/nginx/html/webjars/font-awesome/4.7.0/...
COPY --from=webjars /out/webjars/ /usr/share/nginx/html/webjars/

EXPOSE 80 8082
CMD ["nginx", "-g", "daemon off;"]
