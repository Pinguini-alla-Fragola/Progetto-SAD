#!/bin/bash
# Costruisce l'indice di Photon con la sola Campania. Scarica il dump italiano di Photon e il suo MD5, ne tiene
# la Campania con campania.jq e lo importa in una cartella nuova sotto /var/lib/photon/indici. Lo rende attivo
# riscrivendo il file /var/lib/photon/attivo con una rinomina atomica: un'interruzione in qualsiasi punto lascia
# attivo un indice completo, il nuovo o quello di prima. L'indice sostituito resta come precedente fino alla
# costruzione successiva. Dopo, va riavviato picus-photon.
set -euo pipefail

url=${PHOTON_DUMP_URL:?Imposta PHOTON_DUMP_URL}
case "$url" in
    *.jsonl.zst) ;;
    *) echo "PHOTON_DUMP_URL deve indicare un dump .jsonl.zst: $url" >&2; exit 2 ;;
esac
dati=/var/lib/photon
indici="$dati/indici"
dump=$(basename "$url")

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

# All'uscita, anche per un segnale, toglie il candidato se il puntatore non lo indica già.
nome=""
candidato=""
termina() {
    if [ -n "$candidato" ] && [ "$(leggi attivo)" != "$nome" ]; then
        rm -rf "$candidato"
    fi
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
    | jq -c -f /opt/photon/campania.jq \
    | java --enable-native-access=ALL-UNNAMED -jar /opt/photon/photon.jar import -import-file - -data-dir "$candidato"
rm -f "$candidato/$dump" "$candidato/$dump.md5"
if [ ! -d "$candidato/photon_data/node_1" ]; then
    echo "L'importazione non ha prodotto un indice" >&2
    exit 1
fi

precedente=$(leggi attivo)
if [ -n "$precedente" ]; then
    scrivi precedente "$precedente"
fi
scrivi attivo "$nome"
pulisci
echo "Indice della Campania $nome attivo: riavvia picus-photon"
