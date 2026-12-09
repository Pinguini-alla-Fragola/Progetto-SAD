# Photon, la ricerca degli indirizzi su dati OpenStreetMap, con l'indice della sola Campania.
# Stessa immagine Java della webapp. Il jar ufficiale è verificato con il suo SHA-256.
FROM eclipse-temurin:25-jre@sha256:9d77fb5aea608a432ba5d27f56955e785b8f7f2f646672f702d1c662d4de556c
ARG PHOTON_VERSIONE=1.3.0
ARG PHOTON_SHA256=a89707c0045e4807b2a1180e132e68e108d998709f48b6c94b98a6e281f571a5
RUN apt-get update \
    && apt-get install -y --no-install-recommends ca-certificates curl jq zstd \
    && rm -rf /var/lib/apt/lists/* \
    && mkdir -p /opt/photon \
    && curl -fsSL -o /opt/photon/photon.jar \
        "https://github.com/komoot/photon/releases/download/${PHOTON_VERSIONE}/photon-${PHOTON_VERSIONE}.jar" \
    && echo "${PHOTON_SHA256}  /opt/photon/photon.jar" | sha256sum -c - \
    && useradd --system --home-dir /var/lib/photon --shell /usr/sbin/nologin photon \
    && install -d -o photon -g photon -m 0750 /var/lib/photon
COPY --chmod=0644 campania.jq /opt/photon/campania.jq
COPY --chmod=0755 prepara-indice.sh /usr/local/bin/prepara-indice
USER photon
WORKDIR /var/lib/photon
EXPOSE 2322
HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD curl -fsS -o /dev/null http://127.0.0.1:2322/status || exit 1
ENTRYPOINT ["java", "--enable-native-access=ALL-UNNAMED", "-jar", "/opt/photon/photon.jar"]
CMD ["serve", "-data-dir", "/var/lib/photon", "-listen-ip", "0.0.0.0"]
