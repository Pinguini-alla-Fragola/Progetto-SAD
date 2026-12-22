# Immagine di RizzoPII (#257) costruita dal sorgente pubblicato al commit fissato in docker-compose.yml
# (contesto aggiuntivo `rizzo`). Rispetto al Dockerfile originale aggiorna i pacchetti di Debian e gli
# strumenti Python della base, che la scansione di main segnala come vulnerabili.
FROM python:3.11-slim@sha256:7032841967d07aa3353905945dc186901c89b6b319c61425f4439f677a4a8a34

ENV PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    PIP_NO_CACHE_DIR=1

# libgomp1: runtime OpenMP richiesto dai kernel CPU di torch. L'upgrade porta i pacchetti della base
# alle correzioni di sicurezza già pubblicate da Debian.
RUN apt-get update \
 && apt-get upgrade -y --no-install-recommends \
 && apt-get install -y --no-install-recommends libgomp1 ca-certificates \
 && rm -rf /var/lib/apt/lists/*

# Stesse versioni dell'originale per torch e transformers. Versioni e hash sono fissati: due build dello stesso commit
# installano gli stessi file, e un pacchetto sostituito nell'indice ferma la build. Il pip incluso in ensurepip non
# serve a runtime.
COPY requirements-torch.txt requirements.txt /tmp/
RUN pip install --require-hashes --no-deps --index-url https://download.pytorch.org/whl/cpu -r /tmp/requirements-torch.txt \
 && pip install --require-hashes -r /tmp/requirements.txt \
 && pip check \
 && rm -f /tmp/requirements*.txt /usr/local/lib/python3.11/ensurepip/_bundled/*.whl

ARG MODEL_REPO=rizzoaiacademy/rizzo-pii-0.3B
ARG MODEL_REVISION=v1.5.0
RUN python -c "from huggingface_hub import snapshot_download; \
snapshot_download('$MODEL_REPO', revision='$MODEL_REVISION', \
local_dir='/app/models/rizzo-pii-0.3B-v1.5.0', \
allow_patterns=['*.json','*.safetensors','*.txt','*.model'])"

COPY --from=rizzo scripts/fetch_ocr_models.py /tmp/fetch_ocr_models.py
RUN python /tmp/fetch_ocr_models.py --dest /app/models/ocr && rm /tmp/fetch_ocr_models.py

WORKDIR /app
COPY --from=rizzo src/app/ /app/src/app/

RUN useradd --create-home --uid 10001 app && chown -R app:app /app
USER app
ENV HOME=/home/app \
    PII_HOST=0.0.0.0 \
    PII_PORT=5005 \
    HF_HUB_OFFLINE=1 \
    TRANSFORMERS_OFFLINE=1

EXPOSE 5005

# Un'analisi breve ogni minuto invece della sola /health: verifica che il modello risponda e lo tiene in memoria.
# Su un server piccolo, dopo una pausa o una build che occupa la memoria, il sistema toglie dalla cache le librerie
# e i pesi del modello: la prima analisi impiegava ~15 s invece di 0,3 s e l'invio della richiesta scadeva.
# La sonda fallisce oltre 20 s, sotto l'attesa della webapp (PICUS_OSCURAMENTO_TIMEOUT, predefinita 30 s) con margine
# per il resto della chiamata: sano vuol dire che un invio arriva in tempo. Anche quando la sonda rinuncia, il servizio
# completa l'analisi e il modello torna in memoria.
HEALTHCHECK --interval=60s --timeout=25s --start-period=90s --retries=3 \
  CMD python -c "import json,os,urllib.request as u,sys; \
r=u.Request(f\"http://127.0.0.1:{os.environ['PII_PORT']}/analyze\", json.dumps({'text': 'Prova del servizio.'}).encode(), {'Content-Type': 'application/json'}); \
sys.exit(0 if u.urlopen(r, timeout=20).status==200 else 1)"

CMD ["sh", "-c", "exec gunicorn --chdir /app/src/app --bind ${PII_HOST}:${PII_PORT} --workers 1 --threads 4 --timeout 600 --graceful-timeout 30 --access-logfile - --error-logfile - app:app"]
