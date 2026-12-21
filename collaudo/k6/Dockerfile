# Generatore di carico PICUS: k6 + Chromium (per la sonda browser) + la suite.
# Build:  docker build -t picus-collaudo .
# Senza Chromium (immagine più leggera, niente BROWSER=1):  docker build --build-arg WITH_BROWSER=0 -t picus-collaudo .
FROM debian:bookworm-slim@sha256:8fc23199a66929a35c183c2592c022cd5a99f07fd512fc0e1b9cee4b7329fe2c

ARG K6_VERSION=2.4.0
# Checksum dichiarati qui, dal file della release: vanno cambiati insieme alla versione.
ARG K6_SHA256_AMD64=5a5ecf23529ccf93135bc7e5b0c1cd5126ecf5f2672e22eed1556a0ab74abb87
ARG K6_SHA256_ARM64=7bb415f59d81ad649a86f6da6b3e1bd2e4e64e84909deef13e9bca70608abccb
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
    case "$arch" in amd64) sha="$K6_SHA256_AMD64" ;; arm64) sha="$K6_SHA256_ARM64" ;; *) exit 1 ;; esac; \
    echo "$sha  ${pacchetto}.tar.gz" | sha256sum -c -; \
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

# Chromium gira senza sandbox: almeno non da root. Su Linux una cartella dell'host montata in /app/risultati deve essere
# scrivibile da questo utente, oppure si passa --user "$(id -u):$(id -g)".
USER 10001

VOLUME ["/app/risultati"]
ENTRYPOINT ["/app/docker-entrypoint.sh"]
CMD ["smoke"]
