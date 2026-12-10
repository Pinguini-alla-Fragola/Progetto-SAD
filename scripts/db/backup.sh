#!/bin/sh
# Backup di PICUS: dump del database PostgreSQL e, se il servizio di stato è avviato, copia del suo storico.
# Uso, dalla radice del repository e con lo stack avviato (COMPOSE_FILE indica gli override usati):
#   scripts/db/backup.sh [cartella]
# La cartella predefinita è ./backup. Nessuna password passa da qui: pg_dump gira nel container del database.
# PICUS_BACKUP_GIORNI (predefinito 14) è per quanti giorni restano i backup nella cartella; 0 li conserva tutti.
# Procedura di ripristino: docs/esercizio-e-privacy.md, «Backup e ripristino».
set -eu

cartella=${1:-backup}
giorni=${PICUS_BACKUP_GIORNI:-14}
istante=$(date -u +%Y%m%dT%H%M%SZ)
mkdir -p "$cartella"

dump="$cartella/picus-$istante.dump"
docker compose exec -T picus-db pg_dump --format=custom --username=picus --dbname=picus > "$dump.parziale"
# Un dump che pg_restore non sa elencare non vale come backup.
docker compose exec -T picus-db pg_restore --list < "$dump.parziale" > /dev/null
mv "$dump.parziale" "$dump"
echo "Database: $dump"

if docker compose ps --services --status running | grep -qx picus-stato; then
    docker compose cp picus-stato:/var/lib/picus-stato "$cartella/storico-stato-$istante"
    echo "Storico del servizio di stato: $cartella/storico-stato-$istante"
fi

if [ "$giorni" -gt 0 ]; then
    find "$cartella" -maxdepth 1 \( -name 'picus-*.dump' -o -name 'storico-stato-*' \) -mtime "+$giorni" \
        -exec rm -rf {} +
fi
