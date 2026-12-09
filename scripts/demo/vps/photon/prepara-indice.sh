#!/bin/bash
# Costruisce l'indice di Photon con la sola Campania. Scarica il dump italiano di Photon e il suo MD5, ne tiene
# la Campania con campania.jq e lo importa in una cartella nuova sotto /var/lib/photon/indici. Avvia il nuovo
# indice in isolamento e cerca una via campana nota: se non trova vie o civici in Campania esce con errore e
# l'indice attivo non cambia. Altrimenti lo rende attivo riscrivendo il file /var/lib/photon/attivo con una
# rinomina atomica: un'interruzione in qualsiasi punto lascia attivo un indice completo, il nuovo o quello di
# prima. L'indice sostituito resta come precedente fino alla costruzione successiva. Dopo, va riavviato
# picus-photon.
set -euo pipefail

url=${PHOTON_DUMP_URL:?Imposta PHOTON_DUMP_URL}
case "$url" in
    *.jsonl.zst) ;;
    *) echo "PHOTON_DUMP_URL deve indicare un dump .jsonl.zst: $url" >&2; exit 2 ;;
esac
ricerca=${PHOTON_VERIFICA_RICERCA:-via Toledo, Napoli}
dati=/var/lib/photon
indici="$dati/indici"
dump=$(basename "$url")
photon=(java --enable-native-access=ALL-UNNAMED -jar /opt/photon/photon.jar)
porta_prova=2323

# Una sola costruzione alla volta sullo stesso volume: il lock resta fino all'uscita, quindi fino alla
# pubblicazione. Un secondo avvio esce subito, senza toccare il lavoro in corso.
exec 9>>"$dati/.costruzione.lock"
if ! flock -n 9; then
    echo "Un'altra costruzione dell'indice è in corso su questo volume: riprova quando è finita" >&2
    exit 75
fi

leggi() {
    if [ -f "$dati/$1" ]; then
        cat "$dati/$1"
    fi
}

# Chi legge il puntatore trova il valore vecchio o quello nuovo, mai un file a metà.
scrivi() {
    printf '%s\n' "$2" > "$dati/$1.tmp"
    mv -f "$dati/$1.tmp" "$dati/$1"
}

# Toglie i candidati di costruzioni interrotte o fallite. Non tocca mai l'indice attivo, il precedente e quello
# aperto da picus-photon, che può essere ancora quello di prima se il servizio non è stato riavviato.
pulisci() {
    local attivo precedente in_uso cartella nome
    attivo=$(leggi attivo)
    precedente=$(leggi precedente)
    in_uso=$(leggi in-uso)
    for cartella in "$indici"/*/; do
        [ -d "$cartella" ] || continue
        nome=$(basename "$cartella")
        if [ "$nome" != "$attivo" ] && [ "$nome" != "$precedente" ] && [ "$nome" != "$in_uso" ]; then
            rm -rf "$cartella"
        fi
    done
}

# All'uscita, anche per un segnale, ferma il Photon di prova e toglie il candidato se il puntatore non lo
# indica già.
nome=""
candidato=""
prova=""
ferma_prova() {
    if [ -n "$prova" ]; then
        kill "$prova" 2>/dev/null || true
        wait "$prova" 2>/dev/null || true
        prova=""
    fi
}
termina() {
    ferma_prova
    if [ -n "$candidato" ] && [ "$(leggi attivo)" != "$nome" ]; then
        rm -rf "$candidato"
    fi
}

# Avvia il candidato sulla sola interfaccia locale del job, senza toccare l'indice attivo, e cerca una via
# campana nota. Il lock non passa al processo di prova.
verifica_candidato() {
    local risposta trovati
    echo "Provo il nuovo indice con la ricerca «$ricerca»"
    "${photon[@]}" serve -data-dir "$candidato" -listen-ip 127.0.0.1 -listen-port "$porta_prova" \
        > "$candidato/prova.log" 2>&1 9>&- &
    prova=$!
    for _ in $(seq 1 60); do
        if curl -fsS -o /dev/null "http://127.0.0.1:$porta_prova/status" 2>/dev/null; then
            break
        fi
        if ! kill -0 "$prova" 2>/dev/null; then
            break
        fi
        sleep 5
    done
    if ! risposta=$(curl -fsS --get --data-urlencode "q=$ricerca" --data-urlencode "limit=10" \
        "http://127.0.0.1:$porta_prova/api"); then
        echo "Il nuovo indice non risponde alla ricerca di prova: l'indice attivo non cambia" >&2
        tail -n 20 "$candidato/prova.log" >&2 || true
        return 1
    fi
    ferma_prova
    rm -f "$candidato/prova.log"
    trovati=$(jq '[.features[]?.properties | select(.state == "Campania" and (.type == "street" or .type == "house"))] | length' <<< "$risposta")
    if [ "$trovati" -eq 0 ]; then
        echo "Il nuovo indice non trova vie o civici in Campania per «$ricerca»: l'indice attivo non cambia" >&2
        return 1
    fi
    echo "Prova riuscita, vie e civici in Campania trovati: $trovati"
}
trap termina EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

mkdir -p "$indici"
pulisci
nome=$(date -u +%Y%m%dT%H%M%SZ)
candidato="$indici/$nome"
mkdir "$candidato"

echo "Scarico $url"
curl -fsSL --retry 3 -o "$candidato/$dump" "$url"
curl -fsSL --retry 3 -o "$candidato/$dump.md5" "$url.md5"
(cd "$candidato" && md5sum -c "$dump.md5")

echo "Tengo la Campania e importo in $candidato"
zstd -dc "$candidato/$dump" \
    | jq -n -c -f /opt/photon/campania.jq \
    | "${photon[@]}" import -import-file - -data-dir "$candidato"
rm -f "$candidato/$dump" "$candidato/$dump.md5"
if [ ! -d "$candidato/photon_data/node_1" ]; then
    echo "L'importazione non ha prodotto un indice" >&2
    exit 1
fi
verifica_candidato

precedente=$(leggi attivo)
if [ -n "$precedente" ]; then
    scrivi precedente "$precedente"
fi
scrivi attivo "$nome"
pulisci
echo "Indice della Campania $nome attivo: riavvia picus-photon"
