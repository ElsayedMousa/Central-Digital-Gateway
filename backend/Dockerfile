# Build:  docker build -t gateway-backend .      Run: docker run -p 8080:8080 -v gw-data:/data --env-file .env gateway-backend
FROM gradle:8.10-jdk21 AS build
WORKDIR /src
COPY . .
RUN gradle --no-daemon fatJar

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 --home /data gateway && mkdir -p /data && chown gateway /data
COPY --from=build /src/build/libs/gateway-backend.jar /app/gateway-backend.jar
USER gateway
ENV DATA_DIR=/data PORT=8080 HOST=0.0.0.0
EXPOSE 8080
VOLUME /data
HEALTHCHECK --interval=30s --timeout=3s CMD ["bash","-c","exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /api/v1/health HTTP/1.0\\r\\n\\r\\n' >&3 && grep -q ok <&3"]
ENTRYPOINT ["java","-XX:MaxRAMPercentage=70","-jar","/app/gateway-backend.jar"]
