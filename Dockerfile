FROM eclipse-temurin:25-jdk@sha256:a3004be8af9de358fb952d3535a3c3475d16d32430b9dff29f91a6fb8f9c8677 AS build
WORKDIR /build
COPY .mvn .mvn
COPY mvnw pom.xml ./
# Dipendenze in un layer a parte: si riscaricano solo quando cambiano pom.xml o il wrapper, non a ogni modifica del codice.
RUN sed -i 's/\r$//' mvnw && bash ./mvnw --batch-mode --no-transfer-progress dependency:go-offline
COPY src src
RUN bash ./mvnw --batch-mode --no-transfer-progress -Dmaven.test.skip=true package

FROM eclipse-temurin:25-jre@sha256:daac5882d913911e9e6a8636545b89fa774963a97a2f18f57825d288246ff15a
WORKDIR /app
# Correzioni di sicurezza di Ubuntu non ancora incluse nell'immagine di base.
RUN apt-get update && apt-get upgrade -y --no-install-recommends && rm -rf /var/lib/apt/lists/*
COPY --from=build /build/target/picus-0.0.1-SNAPSHOT.jar picus.jar
USER 10001
EXPOSE 8080
# Stato di salute senza strumenti aggiuntivi nell'immagine: bash interroga /actuator/health e cerca UP.
HEALTHCHECK --interval=10s --timeout=5s --start-period=90s --retries=3 \
    CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /actuator/health HTTP/1.1\\r\\nHost: localhost\\r\\nConnection: close\\r\\n\\r\\n' >&3 && grep -q '\"status\":\"UP\"' <&3"]
ENTRYPOINT ["java", "-jar", "picus.jar"]
