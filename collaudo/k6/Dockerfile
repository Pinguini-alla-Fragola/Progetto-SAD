# Generatore di carico PICUS: k6 + Chromium (per la sonda browser) + la suite.
# Build:  docker build -t picus-collaudo .
# Senza Chromium (immagine più leggera, niente BROWSER=1):  docker build --build-arg WITH_BROWSER=0 -t picus-collaudo .
FROM debian:bookworm-slim

ARG K6_VERSION=2.4.0
ARG WITH_BROWSER=1

RUN apt-get update \
 && apt-get install -y --no-install-recommends bash ca-certificates curl tar \
 && if [ "$WITH_BROWSER" = "1" ]; then apt-get install -y --no-install-recommends chromium fonts-liberation; fi \
 && rm -rf /var/lib/apt/lists/*

# k6 dalle release ufficiali, con verifica del checksum (amd64 e arm64).
RUN set -eux; \
    arch="$(dpkg --print-architecture)"; \
    pacchetto="k6-v${K6_VERSION}-linux-${arch}"; \
    cd /tmp; \
    curl -fsSLO "https://github.com/grafana/k6/releases/download/v${K6_VERSION}/${pacchetto}.tar.gz"; \
    curl -fsSLO "https://github.com/grafana/k6/releases/download/v${K6_VERSION}/k6-v${K6_VERSION}-checksums.txt"; \
    grep " ${pacchetto}.tar.gz\$" "k6-v${K6_VERSION}-checksums.txt" | sha256sum -c -; \
    tar xzf "${pacchetto}.tar.gz"; \
    install -m 0755 "${pacchetto}/k6" /usr/local/bin/k6; \
    rm -rf /tmp/*; \
    k6 version

WORKDIR /app
COPY . /app
RUN chmod +x /app/run.sh /app/docker-entrypoint.sh /app/strumenti/monitora.sh \
 && mkdir -p /app/risultati && chmod 777 /app/risultati

# HOME scrivibile anche con --user; Chromium in container gira senza sandbox.
ENV HOME=/tmp \
    K6_BROWSER_EXECUTABLE_PATH=/usr/bin/chromium \
    K6_BROWSER_HEADLESS=true \
    K6_BROWSER_ARGS=no-sandbox \
    K6_WEB_DASHBOARD_HOST=0.0.0.0
# BASE_URL volutamente senza valore predefinito: va indicato l'ambiente di collaudo isolato (mai la demo condivisa).

VOLUME ["/app/risultati"]
ENTRYPOINT ["/app/docker-entrypoint.sh"]
CMD ["smoke"]
