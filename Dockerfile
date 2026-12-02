# syntax=docker/dockerfile:1.7

# --- 1. Frontend bundle (Vite + Tailwind) ----------------------------------
FROM node:22-alpine AS frontend
WORKDIR /app/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY frontend/ ./
# Tailwind scans the templates for class names.
COPY src/main/resources/templates /app/src/main/resources/templates
RUN npm run build

# --- 2. Application jar --------------------------------------------------
FROM eclipse-temurin:25-jdk AS build
WORKDIR /app
COPY gradlew settings.gradle build.gradle gradle.properties ./
COPY gradle gradle
RUN --mount=type=cache,target=/root/.gradle ./gradlew --no-daemon dependencies > /dev/null
COPY config config
COPY src src
COPY --from=frontend /app/build/frontend build/frontend
RUN --mount=type=cache,target=/root/.gradle ./gradlew --no-daemon bootJar -PskipFrontend -x test \
 && java -Djarmode=tools -jar build/libs/securepdf.jar extract --layers --launcher --destination extracted

# --- 3. Runtime ------------------------------------------------------------
FROM eclipse-temurin:25-jre-alpine
RUN apk add --no-cache wget \
 && addgroup -S -g 10001 securepdf \
 && adduser -S -u 10001 -G securepdf -h /app securepdf \
 && mkdir -p /data/files \
 && chown -R securepdf:securepdf /data
WORKDIR /app

COPY --from=build --chown=securepdf:securepdf /app/extracted/dependencies/ ./
COPY --from=build --chown=securepdf:securepdf /app/extracted/spring-boot-loader/ ./
COPY --from=build --chown=securepdf:securepdf /app/extracted/snapshot-dependencies/ ./
COPY --from=build --chown=securepdf:securepdf /app/extracted/application/ ./

USER securepdf
ENV SECUREPDF_STORAGE_PATH=/data/files \
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+ExitOnOutOfMemoryError -Djava.security.egd=file:/dev/urandom -Duser.language=en -Duser.country=US"
VOLUME /data/files
EXPOSE 8080 8081

HEALTHCHECK --interval=15s --timeout=3s --start-period=60s --retries=5 \
  CMD wget -qO- http://127.0.0.1:8081/actuator/health/readiness > /dev/null || exit 1

ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
