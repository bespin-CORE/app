FROM nginx:1.27-alpine

ENV TZ=Asia/Seoul
RUN apk add --no-cache tzdata \
    && ln -snf /usr/share/zoneinfo/$TZ /etc/localtime && echo $TZ > /etc/timezone \
    && rm -f /etc/nginx/conf.d/default.conf
COPY nginx.conf /etc/nginx/conf.d/default.conf

EXPOSE 80 8082
CMD ["nginx", "-g", "daemon off;"]
