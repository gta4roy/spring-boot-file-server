# Runtime-only image: Eclipse Temurin JRE 27.
# Does not compile. Copy the fat JAR produced by ./package.sh (Maven).
# JMX is exposed on 9010 so VisualVM / jconsole can connect from outside.
#
#   ./package.sh
#   ./docker_compile.sh
#
# syntax=docker/dockerfile:1

FROM eclipse-temurin:27-jre

ARG JAR_FILE=target/file-upload-server-1.0.0.jar

ENV APP_HOME=/opt/file-upload-server \
    JMX_ENABLED=true \
    JMX_PORT=9010 \
    JMX_RMI_PORT=9010 \
    JMX_AUTHENTICATE=false \
    JMX_SSL=false \
    JMX_LOCAL_ONLY=false \
    APP_HOST=0.0.0.0 \
    APP_PORT=8080 \
    GC_LOG_ENABLED=true \
    GC_LOG_FILE=/opt/file-upload-server/logs/gc.log

WORKDIR ${APP_HOME}

COPY ${JAR_FILE} ${APP_HOME}/lib/file-upload-server-1.0.0.jar
COPY config/.env.example ${APP_HOME}/config/.env.example
COPY scripts/ ${APP_HOME}/scripts/
COPY run.sh docker-entrypoint.sh ${APP_HOME}/

RUN mkdir -p ${APP_HOME}/storage/files ${APP_HOME}/storage/temp \
             ${APP_HOME}/data ${APP_HOME}/logs \
    && chmod +x ${APP_HOME}/run.sh ${APP_HOME}/docker-entrypoint.sh \
    && groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --home ${APP_HOME} --shell /usr/sbin/nologin app \
    && chown -R app:app ${APP_HOME}

USER app

EXPOSE 8080 9010

ENTRYPOINT ["./docker-entrypoint.sh"]
