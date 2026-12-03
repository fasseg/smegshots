# Build context: repository root. Produces one image serving API and web app.
FROM node:26-alpine AS web
WORKDIR /web
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ .
RUN npm run build

FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /build
COPY backend/pom.xml backend/pom.xml
RUN mvn -q -B -f backend/pom.xml dependency:go-offline
COPY backend/src backend/src
COPY --from=web /web/dist frontend/dist
RUN mvn -q -B -f backend/pom.xml -DskipTests package

FROM eclipse-temurin:25-jre
# openssh-client: restic's SFTP transport and the backup key. postgresql-client-18 from the PostgreSQL project's
# repository: pg_dump must not be older than the database server (compose.yaml runs PostgreSQL 18).
RUN apt-get update \
    && apt-get install -y --no-install-recommends ffmpeg libimage-exiftool-perl openssh-client ca-certificates curl \
    && install -d /usr/share/postgresql-common/pgdg \
    && curl -fsSL -o /usr/share/postgresql-common/pgdg/apt.postgresql.org.asc https://www.postgresql.org/media/keys/ACCC4CF8.asc \
    && . /etc/os-release \
    && echo "deb [signed-by=/usr/share/postgresql-common/pgdg/apt.postgresql.org.asc] https://apt.postgresql.org/pub/repos/apt ${VERSION_CODENAME}-pgdg main" > /etc/apt/sources.list.d/pgdg.list \
    && apt-get update \
    && apt-get install -y --no-install-recommends postgresql-client-18 \
    && rm -rf /var/lib/apt/lists/*
# restic for the admin's backup, from the project's own image.
COPY --from=restic/restic:0.20.0 /usr/bin/restic /usr/local/bin/restic
WORKDIR /app
COPY --from=build /build/backend/target/smegshots-backend-*.jar app.jar
ENV SMEGSHOTS_STORAGE_ROOT=/data
VOLUME /data
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "/app/app.jar"]
