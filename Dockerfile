FROM eclipse-temurin:25-jdk@sha256:eb239215d8ac266fa3bee3a79b24274dcfb53ce7e762d24d2147685435b1aaec AS build
WORKDIR /build
COPY .mvn .mvn
COPY mvnw pom.xml ./
# Dipendenze in un layer a parte: si riscaricano solo quando cambiano pom.xml o il wrapper, non a ogni modifica del codice.
RUN sed -i 's/\r$//' mvnw && bash ./mvnw --batch-mode --no-transfer-progress dependency:go-offline
COPY src src
RUN bash ./mvnw --batch-mode --no-transfer-progress -Dmaven.test.skip=true package

FROM eclipse-temurin:25-jre@sha256:9d77fb5aea608a432ba5d27f56955e785b8f7f2f646672f702d1c662d4de556c
WORKDIR /app
COPY --from=build /build/target/picus-0.0.1-SNAPSHOT.jar picus.jar
USER 10001
EXPOSE 8080
# Stato di salute senza strumenti aggiuntivi nell'immagine: bash interroga /actuator/health e cerca UP.
HEALTHCHECK --interval=10s --timeout=5s --start-period=90s --retries=3 \
    CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /actuator/health HTTP/1.1\\r\\nHost: localhost\\r\\nConnection: close\\r\\n\\r\\n' >&3 && grep -q '\"status\":\"UP\"' <&3"]
ENTRYPOINT ["java", "-jar", "picus.jar"]
