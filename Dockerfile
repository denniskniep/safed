# Empty fallback. Replaced by the named build context "maven-repo" (a local Maven repository), if one is passed.
FROM scratch AS maven-repo

FROM maven:3.9-eclipse-temurin-25 AS build

WORKDIR /app

COPY --from=maven-repo / /root/.m2/repository/
# These files record the origin of each artifact in a format that differs between Maven versions.
# Without them, Maven uses the copied artifacts instead of downloading them again.
RUN find /root/.m2/repository -name _remote.repositories -delete

COPY pom.xml .
RUN mvn dependency:go-offline

COPY src ./src
RUN mvn clean package -DskipTests

FROM debian:sid-slim
# Source: https://github.com/SeleniumHQ/docker-selenium/tree/trunk/NodeChromium

USER root

ENV DEBIAN_FRONTEND=noninteractive

# adduser >= 3.160 (sid) defaults to REUSE_IDS=no and only allocates system UIDs above the highest one in use.
# Packages using systemd-sysusers allocate downwards from 999, so later postinst scripts (e.g. usbmuxd, sane-utils
# pulled in by chromium) fail with "No UID is available in the range 1000-999". Allow reusing free IDs instead.
RUN apt-get update -qqy && apt-get -qqy install adduser \
    && sed -i 's/^#\?REUSE_IDS=.*/REUSE_IDS=yes/' /etc/adduser.conf \
    && grep -q '^REUSE_IDS=yes' /etc/adduser.conf

RUN apt-get update -qqy && apt-get -qqy install wget curl openjdk-25-jdk

COPY docker/install-chromium.sh ./install-chromium.sh
RUN ./install-chromium.sh

#=================================
# Chromium Launch Script Wrapper
#=================================
COPY ./docker/wrap_chromium_binary /opt/bin/wrap_chromium_binary

RUN /opt/bin/wrap_chromium_binary && chromium --version

#============================================
# Chromium cleanup script and supervisord file
#============================================
COPY ./docker/chrome-cleanup.sh /opt/bin/chrome-cleanup.sh
COPY ./docker/chrome-cleanup.conf /etc/supervisor/conf.d/chrome-cleanup.conf

#============================================
# Dumping Browser information for config
#============================================
RUN mkdir -p /opt/selenium/browsers/chrome \
    && echo "chrome" > /opt/selenium/browsers/chrome/name \
    && chromium --version | awk '{print $2}' > /opt/selenium/browsers/chrome/version \
    && echo '{"goog:chromeOptions": {"binary": "${SE_BROWSER_BINARY_LOCATION:-/usr/bin/chromium}"}}' > /opt/selenium/browsers/chrome/binary_location

ENV SE_OTEL_SERVICE_NAME="selenium-node-chrome" \
    SE_NODE_ENABLE_MANAGED_DOWNLOADS="true"

WORKDIR /app
COPY --from=build /app/target/*.jar app.jar

# Create a non-root user to run the application
RUN useradd -m -u 1000 appuser && \
    chown -R appuser:appuser /home/appuser && \
    chown -R appuser:appuser /app

USER appuser

ENTRYPOINT ["java", "-jar", "app.jar"]