#!/bin/bash
# Costruisce l'indice di Photon con la sola Campania. Scarica il dump italiano di Photon e il suo MD5, ne tiene
# la Campania con campania.jq e lo importa accanto all'indice in uso, che poi sostituisce. L'indice precedente
# resta in /var/lib/photon/precedente fino alla costruzione successiva. Dopo, va riavviato picus-photon.
set -euo pipefail

url=${PHOTON_DUMP_URL:?Imposta PHOTON_DUMP_URL}
case "$url" in
    *.jsonl.zst) ;;
    *) echo "PHOTON_DUMP_URL deve indicare un dump .jsonl.zst: $url" >&2; exit 2 ;;
esac
dati=/var/lib/photon
lavoro="$dati/importazione"
dump=$(basename "$url")

# Una sola costruzione alla volta sullo stesso volume: il lock resta fino all'uscita, quindi fino alla
# pubblicazione. Un secondo avvio esce subito, senza toccare il lavoro in corso.
exec 9>>"$dati/.costruzione.lock"
if ! flock -n 9; then
    echo "Un'altra costruzione dell'indice è in corso su questo volume: riprova quando è finita" >&2
    exit 75
fi

rm -rf "$lavoro"
mkdir -p "$lavoro"
echo "Scarico $url"
curl -fsSL --retry 3 -o "$lavoro/$dump" "$url"
curl -fsSL --retry 3 -o "$lavoro/$dump.md5" "$url.md5"
(cd "$lavoro" && md5sum -c "$dump.md5")

echo "Tengo la Campania e importo"
zstd -dc "$lavoro/$dump" \
    | jq -c -f /opt/photon/campania.jq \
    | java --enable-native-access=ALL-UNNAMED -jar /opt/photon/photon.jar import -import-file - -data-dir "$lavoro"
rm -f "$lavoro/$dump" "$lavoro/$dump.md5"
if [ ! -d "$lavoro/photon_data/node_1" ]; then
    echo "L'importazione non ha prodotto un indice" >&2
    exit 1
fi

rm -rf "$dati/precedente"
if [ -d "$dati/photon_data" ]; then
    mv "$dati/photon_data" "$dati/precedente"
fi
mv "$lavoro/photon_data" "$dati/photon_data"
rmdir "$lavoro"
echo "Indice della Campania pronto in $dati/photon_data: riavvia picus-photon"
