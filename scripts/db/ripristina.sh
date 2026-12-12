#!/bin/sh
# Ripristina insieme il database di PICUS e quello della Rendicontazione da un backup di scripts/db/backup.sh.
# Uso, dalla radice del repository, con picus-db avviato e webapp e servizio fermi:
#   docker compose stop picus-webapp picus-rendicontazione
#   scripts/db/ripristina.sh [--solo-picus] ISTANTE [cartella]
# ISTANTE è quello nel nome dei dump (per esempio 20261212T010000Z); la cartella è quella data a backup.sh
# (predefinita ./backup). I due database tornano allo stesso momento: ripristinarne uno solo lascerebbe schede e
# avvisi della Rendicontazione disallineati dagli account di PICUS.
# Si ripristina solo un backup completo: il manifest backup-ISTANTE.manifest, che backup.sh scrive per ultimo, deve
# esserci e ogni dump che elenca deve esistere con la stessa impronta SHA-256; nessun altro dump con lo stesso istante.
# Tutto si controlla prima di toccare il primo database. Se il manifest dichiara assente la Rendicontazione (stack
# senza il suo database) si ripristina solo PICUS.
# --solo-picus vale soltanto per i backup senza manifest fatti prima della Rendicontazione: ripristina il solo
# database di PICUS e rifiuta se con lo stesso istante c'è un dump della Rendicontazione o un manifest.
# Sostituisce i dati attuali: chiede di scrivere RIPRISTINA, oppure PICUS_RIPRISTINO_CONFERMA=RIPRISTINA.
# PICUS_COMPOSE è il comando Compose dello stack, come per backup.sh (sul VPS demo /opt/picus-demo/compose).
set -eu

compose=${PICUS_COMPOSE:-docker compose}
solo_picus=
if [ "${1:-}" = --solo-picus ]; then
    solo_picus=1
    shift
fi
istante=${1:-}
cartella=${2:-backup}/picus

case $istante in
    '' | *[!0-9TZ]*)
        echo "Uso: scripts/db/ripristina.sh [--solo-picus] ISTANTE [cartella], per esempio 20261212T010000Z" >&2
        exit 1 ;;
esac

rifiuta() {
    echo "$*" >&2
    echo "Nessun database è stato modificato." >&2
    exit 1
}

impronta() {
    if command -v sha256sum > /dev/null 2>&1; then
        sha256sum "$1"
    else
        shasum -a 256 "$1"
    fi | cut -d ' ' -f 1
}

nome_valido() {
    case $1 in
        '' | *[!A-Za-z0-9_]*) return 1 ;;
    esac
}

manifest="$cartella/backup-$istante.manifest"
presenti=$(find "$cartella" -maxdepth 1 -name "*-$istante.dump" -exec basename {} \; 2>/dev/null | sort)
dump_servizio=
database_servizio=

if [ -f "$manifest" ]; then
    [ -z "$solo_picus" ] || rifiuta "Il backup $istante ha il manifest: si ripristina per intero, senza --solo-picus."
    [ "$(awk '$1 == "formato" { print $2 }' "$manifest")" = 1 ] \
        || rifiuta "Manifest $manifest: formato non riconosciuto."
    [ "$(awk '$1 == "istante" { print $2 }' "$manifest")" = "$istante" ] \
        || rifiuta "Manifest $manifest: l'istante non è $istante."
    for componente in picus rendicontazione; do
        [ "$(awk -v c="$componente" '$1 == c' "$manifest" | wc -l)" -eq 1 ] \
            || rifiuta "Manifest $manifest: serve una sola riga $componente."
    done
    attesi=
    campo() {
        awk -v c="$1" -v n="$2" '$1 == c { print $n }' "$manifest"
    }
    # Ogni dump elencato deve esistere con il nome atteso e la stessa impronta registrata dal backup.
    for componente in picus rendicontazione; do
        nome=$(campo "$componente" 2)
        file=$(campo "$componente" 3)
        nome_valido "$nome" || rifiuta "Manifest $manifest: nome del database non valido per $componente."
        if [ "$componente" = rendicontazione ] && [ "$file" = assente ]; then
            continue
        fi
        [ "$file" = "$componente-$nome-$istante.dump" ] \
            || rifiuta "Manifest $manifest: file inatteso «$file» per $componente."
        [ -f "$cartella/$file" ] || rifiuta "Backup $istante incompleto: manca $cartella/$file, elencato nel manifest."
        [ "$(impronta "$cartella/$file")" = "$(campo "$componente" 4)" ] \
            || rifiuta "Backup $istante non valido: $cartella/$file non corrisponde all'impronta del manifest."
        attesi="$attesi $file"
        if [ "$componente" = picus ]; then
            database=$nome
            dump_picus="$cartella/$file"
        else
            database_servizio=$nome
            dump_servizio="$cartella/$file"
        fi
    done
    for file in $presenti; do
        case " $attesi " in
            *" $file "*) ;;
            *) rifiuta "Backup $istante non coerente: $cartella/$file non è elencato nel manifest." ;;
        esac
    done
else
    if printf '%s\n' "$presenti" | grep -q '^rendicontazione-'; then
        rifiuta "Backup $istante incompleto: c'è il dump della Rendicontazione ma manca il manifest (backup non riuscito o interrotto)."
    fi
    dump_picus=$(printf '%s\n' "$presenti" | grep '^picus-' || true)
    if [ -z "$dump_picus" ]; then
        rifiuta "Nessun backup per l'istante $istante in $cartella."
    fi
    if [ -z "$solo_picus" ]; then
        rifiuta "Backup $istante senza manifest: non è completo (backup non riuscito o interrotto) oppure è stato fatto prima della Rendicontazione. Solo nel secondo caso rilancia con --solo-picus per ripristinare il solo database di PICUS."
    fi
    [ "$(printf '%s\n' "$dump_picus" | wc -l)" -eq 1 ] || rifiuta "Più dump di PICUS per l'istante $istante in $cartella."
    database=${dump_picus#picus-}
    database=${database%-"$istante".dump}
    nome_valido "$database" || rifiuta "Nome del database non valido nel file $dump_picus."
    dump_picus="$cartella/$dump_picus"
    echo "Backup senza manifest, --solo-picus: si ripristina solo il database $database di PICUS."
fi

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

# Anche i dump si controllano tutti prima del primo ripristino.
$compose exec -T picus-db pg_restore --list < "$dump_picus" > /dev/null \
    || rifiuta "$dump_picus non è un dump leggibile da pg_restore."
if [ -n "$dump_servizio" ]; then
    $compose exec -T picus-db pg_restore --list < "$dump_servizio" > /dev/null \
        || rifiuta "$dump_servizio non è un dump leggibile da pg_restore."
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
