#!/usr/bin/env bash
# Punto d'ingresso del container: prepara l'ambiente e lancia ./run.sh <profilo>.
# Uso: docker run ... picus-collaudo [smoke|carico|stress|utenti|tutti|connessioni|spike|breakpoint|soak|qs03|pulizia]
set -euo pipefail
cd /app

profilo="${1:-smoke}"
case "$profilo" in
  smoke|qs03|carico|stress|utenti|tutti|connessioni|spike|breakpoint|soak|pulizia) ;;
  help|-h|--help)
    echo "Profili: smoke (predefinito) carico stress utenti tutti connessioni spike breakpoint soak qs03 pulizia"
    echo "Serve BASE_URL di un ambiente di collaudo ISOLATO (mai la demo condivisa)."
    echo "Servono PICUS_PASSWORD (e GATE_EMAIL/GATE_PASSWORD per la demo online): vedi README, sezione Docker."
    exit 0 ;;
  *) exec "$@" ;;   # qualsiasi altro comando (es. bash) viene eseguito così com'è
esac

# `docker run --env-file` non toglie le virgolette dai valori (PICUS_PASSWORD='abc'): le togliamo noi.
for nome in BASE_URL GATE_EMAIL GATE_PASSWORD PICUS_PASSWORD LIVELLI MIX DURATA; do
  valore="${!nome-}"
  if [[ "$valore" =~ ^\'(.*)\'$ ]] || [[ "$valore" =~ ^\"(.*)\"$ ]]; then
    export "$nome=${BASH_REMATCH[1]}"
  fi
done

# Ambiente esplicito e isolato: nessun valore predefinito, mai la demo condivisa. Il controllo precede ogni richiesta.
if [ -z "${BASE_URL:-}" ]; then
  echo "Manca BASE_URL: indica l'ambiente di collaudo ISOLATO (es. -e BASE_URL=https://collaudo.example). Nessuna richiesta inviata." >&2
  exit 2
fi
if [[ "${BASE_URL,,}" == *demo.picus.strawberrypenguin.it* ]]; then
  # Unica eccezione sulla demo: smoke di verifica in sola lettura, richiesto in modo esplicito.
  if [ "${DEMO_SOLO_SMOKE:-0}" != 1 ] || [ "$profilo" != smoke ] || [ "${SCRITTURE:-0}" = 1 ] \
     || [ "${ABILITA_RETTIFICHE:-0}" = 1 ] || [ "${ACCOUNT_ESTESI:-0}" = 1 ]; then
    echo "BASE_URL punta alla demo condivisa: prove di carico vietate. Usa un ambiente isolato concordato con PO e tester. Sulla demo solo DEMO_SOLO_SMOKE=1 con il profilo smoke, senza SCRITTURE, ABILITA_RETTIFICHE e ACCOUNT_ESTESI. Nessuna richiesta inviata." >&2
    exit 2
  fi
fi

if [ -z "${PICUS_PASSWORD:-}" ] && [ ! -f .env ]; then
  echo "Manca PICUS_PASSWORD. Passa le credenziali con --env-file .env oppure -e (vedi README, sezione Docker)." >&2
  exit 2
fi

# Controllo preliminare: l'obiettivo deve essere raggiungibile (qualsiasi risposta HTTP va bene).
if [ "${SKIP_PREFLIGHT:-0}" != 1 ]; then
  if ! curl -sS -m 20 -o /dev/null "${BASE_URL}/"; then
    echo "Impossibile raggiungere ${BASE_URL} da questo container (DNS, rete o proxy). Il test non parte." >&2
    exit 3
  fi
fi

# Ogni utente virtuale apre connessioni: servono molti file aperti (docker run --ulimit nofile=65535:65535).
if [ "$(ulimit -n)" -lt 65535 ]; then
  echo "Attenzione: ulimit -n = $(ulimit -n). Per i profili pesanti aggiungi --ulimit nofile=65535:65535 a docker run." >&2
fi

exec ./run.sh "$profilo"
