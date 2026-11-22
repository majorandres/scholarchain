# Local service image. Built only by `sbt dockerLocal`. Never pushed to a registry.
#
# Base image: Amazon Corretto 17 (Java 17, the EMR 7.14.0 default Java), pinned by digest.
# The digest is the pin. The tag is informational. It was read from the Docker Hub registry
# API on 2026-11-11 for amazoncorretto:17-alpine and is an exception to the version ledger.
FROM amazoncorretto:17-alpine@sha256:c92e905c7d997a28279c24a2eb347836db0e3ca36a61d5fbd2c9c360b2674a05

# Non-root numeric user, so the image does not depend on useradd or adduser.
WORKDIR /app
COPY app.jar /app/app.jar
# Phase 10 P1: prompts at /app/prompts (the working directory), found by PromptAssets.find.
# Owned by root, read-only (dirs 0555, files 0444), so uid 10001 can read but not write.
COPY prompts /app/prompts
RUN chown -R 0:0 /app/prompts \
    && find /app/prompts -type d -exec chmod 0555 {} + \
    && find /app/prompts -type f -exec chmod 0444 {} +
USER 10001:10001

# Memory is a percentage of the container limit, never a fixed -Xmx.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-XX:InitialRAMPercentage=25.0", "-XX:+ExitOnOutOfMemoryError", "-jar", "/app/app.jar"]
