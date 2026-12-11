#!/bin/sh
# Ripristina insieme il database di PICUS e quello della Rendicontazione da un backup di scripts/db/backup.sh.
# Uso, dalla radice del repository, con picus-db avviato e webapp e servizio fermi:
#   docker compose stop picus-webapp picus-rendicontazione
#   scripts/db/ripristina.sh ISTANTE [cartella]
# ISTANTE è quello nel nome dei dump (per esempio 20261212T010000Z); la cartella è quella data a backup.sh
# (predefinita ./backup). I due database tornano allo stesso momento: ripristinarne uno solo lascerebbe schede e
# avvisi della Rendicontazione disallineati dagli account di PICUS. Senza il dump della Rendicontazione (backup fatto
# prima del servizio) si ripristina solo PICUS.
# Sostituisce i dati attuali: chiede di scrivere RIPRISTINA, oppure PICUS_RIPRISTINO_CONFERMA=RIPRISTINA.
# PICUS_COMPOSE è il comando Compose dello stack, come per backup.sh (sul VPS demo /opt/picus-demo/compose).
set -eu

compose=${PICUS_COMPOSE:-docker compose}
istante=${1:-}
cartella=${2:-backup}/picus

case $istante in
    '' | *[!0-9TZ]*) echo "Uso: scripts/db/ripristina.sh ISTANTE [cartella], per esempio 20261212T010000Z" >&2; exit 1 ;;
esac

# Un solo dump per database e istante: il nome del database è quello scritto da backup.sh nel nome del file.
trova() {
    trovati=$(find "$cartella" -maxdepth 1 -name "$1-*-$istante.dump" | sort)
    if [ "$(printf '%s' "$trovati" | grep -c .)" -gt 1 ]; then
        echo "Più dump $1 per l'istante $istante in $cartella: indicane uno solo." >&2
        exit 1
    fi
    printf '%s' "$trovati"
}
dump_picus=$(trova picus)
dump_servizio=$(trova rendicontazione)
if [ -z "$dump_picus" ]; then
    echo "Nessun dump di PICUS per l'istante $istante in $cartella." >&2
    exit 1
fi

nome_database() {
    nome=$(basename "$1" ".dump")
    nome=${nome#"$2"-}
    nome=${nome%-"$istante"}
    case $nome in
        '' | *[!A-Za-z0-9_]*) echo "Nome del database non valido nel file $1" >&2; exit 1 ;;
    esac
    printf '%s' "$nome"
}
database=$(nome_database "$dump_picus" picus)
database_servizio=
[ -z "$dump_servizio" ] || database_servizio=$(nome_database "$dump_servizio" rendicontazione)

# Con la webapp o il servizio avviati, scritture arrivate durante il ripristino andrebbero perse o mescolate.
avviati=$($compose ps --services --status running)
for servizio in picus-webapp picus-rendicontazione; do
    if printf '%s\n' "$avviati" | grep -qx "$servizio"; then
        echo "$servizio è avviato: fermalo prima (docker compose stop picus-webapp picus-rendicontazione)." >&2
        exit 1
    fi
done

esiste() {
    [ "$($compose exec -T picus-db psql -XAt --username=picus --dbname=postgres \
        -c "select 1 from pg_database where datname = '$1'")" = 1 ]
}
if ! esiste "$database"; then
    echo "Il database $database non esiste: crealo vuoto (createdb) prima del ripristino." >&2
    exit 1
fi
if [ -n "$database_servizio" ] && ! esiste "$database_servizio"; then
    echo "Il database $database_servizio non esiste: crealo con scripts/db/crea-database-rendicontazione.sh." >&2
    exit 1
fi

echo "Sostituisco il database $database con $dump_picus"
[ -z "$database_servizio" ] || echo "Sostituisco il database $database_servizio con $dump_servizio"
conferma=${PICUS_RIPRISTINO_CONFERMA:-}
if [ -z "$conferma" ]; then
    printf 'Scrivi RIPRISTINA per continuare: '
    read -r conferma || conferma=
fi
if [ "$conferma" != RIPRISTINA ]; then
    echo "Ripristino annullato." >&2
    exit 1
fi

# Una transazione per database: se un oggetto non si ripristina, quel database resta com'era.
$compose exec -T picus-db pg_restore --username=picus --dbname="$database" --clean --if-exists \
    --single-transaction --no-owner --exit-on-error < "$dump_picus"
echo "Database $database ripristinato."
if [ -n "$database_servizio" ]; then
    # Gli oggetti del servizio restano del suo ruolo, l'unico che li usa.
    ruolo=$($compose exec -T picus-db psql -XAt --username=picus --dbname=postgres \
        -c "select pg_get_userbyid(datdba) from pg_database where datname = '$database_servizio'")
    $compose exec -T picus-db pg_restore --username=picus --dbname="$database_servizio" --role="$ruolo" --clean \
        --if-exists --single-transaction --no-owner --exit-on-error < "$dump_servizio"
    echo "Database $database_servizio della Rendicontazione ripristinato."
fi
echo "Riavvia lo stack: docker compose up -d"
