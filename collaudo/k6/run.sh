#!/usr/bin/env bash
# Uso: ./run.sh smoke|qs03|carico|stress|utenti|tutti|connessioni|spike|breakpoint|soak|pulizia
set -euo pipefail
cd "$(dirname "$0")"
profilo="${1:-smoke}"
# Il file .env è facoltativo se le variabili (almeno PICUS_PASSWORD) sono già nell'ambiente (es. docker run -e / --env-file).
[ -f .env ] || [ -n "${PICUS_PASSWORD:-}" ] || { echo "Copia .env.example in .env e compilalo." >&2; exit 1; }
# Le variabili già presenti nell'ambiente prevalgono sul file .env.
if [ -f .env ]; then
  precedenti="$(export -p)"
  set -a; . ./.env; set +a
  eval "$precedenti"
fi
export PROFILO="$profilo"
# Ambiente esplicito e isolato: nessun valore predefinito, mai la demo condivisa (controllo prima di ogni richiesta).
[ -n "${BASE_URL:-}" ] || { echo "Manca BASE_URL: indica l'ambiente di collaudo ISOLATO nel .env. Nessuna richiesta inviata." >&2; exit 2; }
case "$(printf '%s' "$BASE_URL" | tr '[:upper:]' '[:lower:]')" in
  *demo.picus.strawberrypenguin.it*)
    # Unica eccezione sulla demo: smoke di verifica in sola lettura, richiesto in modo esplicito.
    if [ "${DEMO_SOLO_SMOKE:-0}" != 1 ] || [ "$profilo" != smoke ] || [ "${SCRITTURE:-0}" = 1 ] \
       || [ "${ABILITA_RETTIFICHE:-0}" = 1 ] || [ "${ACCOUNT_ESTESI:-0}" = 1 ]; then
      echo "BASE_URL punta alla demo condivisa: prove di carico vietate. Sulla demo solo DEMO_SOLO_SMOKE=1 con il profilo smoke, senza SCRITTURE, ABILITA_RETTIFICHE e ACCOUNT_ESTESI. Nessuna richiesta inviata." >&2
      exit 2
    fi ;;
esac

if [ "$profilo" = pulizia ]; then exec k6 run pulizia.js; fi

# Ogni utente virtuale apre connessioni: il limite predefinito di 1024 file non basta.
case "$profilo" in utenti|connessioni|stress|breakpoint)
  ulimit -n 65535 2>/dev/null || echo "Attenzione: ulimit -n = $(ulimit -n); alzalo sul generatore (vedi README)." >&2 ;;
esac

export RISULTATI="risultati/$(date +%Y%m%d-%H%M%S)-$profilo"
mkdir -p "$RISULTATI"
export K6_WEB_DASHBOARD=true K6_WEB_DASHBOARD_EXPORT="$RISULTATI/andamento.html"

# BROWSER=1 affianca la sonda con browser reale.
if [ "${BROWSER:-0}" = 1 ] && [ "$profilo" != smoke ]; then
  K6_WEB_DASHBOARD=false k6 run --summary-export "$RISULTATI/browser.json" sonda-browser.js > "$RISULTATI/browser.log" 2>&1 &
  sonda=$!
  trap 'kill "$sonda" 2>/dev/null || true' INT TERM
fi

esito=0
k6 run main.js || esito=$?
if [ -n "${sonda:-}" ]; then
  echo "Attendo la sonda browser..."
  esito_sonda=0
  wait "$sonda" || esito_sonda=$?
  if [ "$esito_sonda" -ne 0 ]; then
    echo "Sonda browser: soglie non rispettate (codice $esito_sonda, vedi browser.log)."
    if [ "$esito" -eq 0 ]; then
      esito=$esito_sonda
    fi
  fi
fi
echo "Risultati in $RISULTATI"
exit "$esito"
