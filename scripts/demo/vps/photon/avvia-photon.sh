#!/bin/bash
# Avvia Photon sull'indice indicato da /var/lib/photon/attivo. prepara-indice aggiorna quel file con una rinomina
# atomica, quindi a ogni avvio il nome punta a un indice completo: il nuovo o, se la sostituzione non è arrivata
# in fondo, quello di prima. Il nome aperto finisce in /var/lib/photon/in-uso, così la pulizia non lo cancella.
set -euo pipefail

dati=/var/lib/photon
nome=""
if [ -f "$dati/attivo" ]; then
    nome=$(cat "$dati/attivo")
fi
if [ -z "$nome" ] || [ ! -d "$dati/indici/$nome/photon_data" ]; then
    echo "Nessun indice attivo in $dati: esegui prima il job picus-photon-indice" >&2
    exit 1
fi

printf '%s\n' "$nome" > "$dati/in-uso.tmp"
mv -f "$dati/in-uso.tmp" "$dati/in-uso"
echo "Avvio Photon sull'indice $nome"
exec java --enable-native-access=ALL-UNNAMED -jar /opt/photon/photon.jar \
    serve -data-dir "$dati/indici/$nome" -listen-ip 0.0.0.0 "$@"
