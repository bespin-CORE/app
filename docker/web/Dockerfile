# 빌드 컨텍스트: 레포 루트 (docker build -f docker/web/Dockerfile .)
#   정적 파일(src/main/resources/static)을 함께 넣기 위해 루트에서 빌드합니다.
FROM nginx:1.27-alpine

ENV TZ=Asia/Seoul
RUN apk add --no-cache tzdata \
    && ln -snf /usr/share/zoneinfo/$TZ /etc/localtime && echo $TZ > /etc/timezone \
    && rm -f /etc/nginx/conf.d/default.conf \
    && rm -rf /usr/share/nginx/html/*
COPY docker/web/nginx.conf /etc/nginx/conf.d/default.conf

# 정적 파일(css·fonts·images)은 WEB 이 직접 응답 → /usr/share/nginx/html/resources/...
COPY src/main/resources/static/ /usr/share/nginx/html/

EXPOSE 80 8082
CMD ["nginx", "-g", "daemon off;"]
