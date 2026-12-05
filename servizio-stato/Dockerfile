# Si costruisce dalla radice del repository, perché serve la pagina di stato di PICUS e il wrapper Maven:
#   docker build -f servizio-stato/Dockerfile .
FROM eclipse-temurin:25-jdk@sha256:eb239215d8ac266fa3bee3a79b24274dcfb53ce7e762d24d2147685435b1aaec AS build
WORKDIR /build
COPY .mvn .mvn
COPY mvnw ./
COPY servizio-stato/pom.xml servizio-stato/pom.xml
# Dipendenze in un layer a parte: si riscaricano solo quando cambiano pom.xml o il wrapper.
RUN sed -i 's/\r$//' mvnw && bash ./mvnw --batch-mode --no-transfer-progress -f servizio-stato/pom.xml dependency:go-offline
COPY servizio-stato/src servizio-stato/src
COPY src/main/resources/static/stato src/main/resources/static/stato
COPY src/main/resources/static/fonts src/main/resources/static/fonts
RUN bash ./mvnw --batch-mode --no-transfer-progress -f servizio-stato/pom.xml -DskipTests package

FROM eclipse-temurin:25-jre@sha256:9d77fb5aea608a432ba5d27f56955e785b8f7f2f646672f702d1c662d4de556c
WORKDIR /app
RUN mkdir -p /var/lib/picus-stato && chown 10001 /var/lib/picus-stato
COPY --from=build /build/servizio-stato/target/servizio-stato-0.0.1-SNAPSHOT.jar servizio-stato.jar
USER 10001
EXPOSE 8090
# Stato di salute senza strumenti aggiuntivi nell'immagine: bash interroga /actuator/health e cerca UP.
HEALTHCHECK --interval=10s --timeout=5s --start-period=30s --retries=3 \
    CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8090 && printf 'GET /actuator/health HTTP/1.1\r\nHost: localhost\r\nConnection: close\r\n\r\n' >&3 && grep -q '\"status\":\"UP\"' <&3"]
ENTRYPOINT ["java", "-jar", "servizio-stato.jar"]
