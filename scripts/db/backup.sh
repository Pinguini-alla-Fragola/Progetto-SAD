#!/bin/sh
# Backup di PICUS: dump del database PostgreSQL di PICUS e di quello della Rendicontazione (se esiste) e, se il
# servizio di stato è avviato, copia del suo storico. I due dump hanno lo stesso istante nel nome e si ripristinano
# insieme con scripts/db/ripristina.sh.
# Uso, dalla radice del repository e con lo stack avviato (COMPOSE_FILE indica gli override usati):
#   scripts/db/backup.sh [cartella]
# I backup vanno nella sottocartella privata picus/ della cartella indicata (predefinita ./backup), così una
# cartella condivisa con altri servizi resta com'è. Nessuna password passa da qui: pg_dump gira nel container.
# PICUS_COMPOSE è il comando Compose dello stack (predefinito «docker compose»; sul VPS demo /opt/picus-demo/compose).
# PICUS_BACKUP_GIORNI (predefinito 14) è per quanti giorni restano i backup nella cartella; 0 li conserva tutti.
# Procedura di ripristino: docs/esercizio-e-privacy.md, «Backup e ripristino».
set -eu

compose=${PICUS_COMPOSE:-docker compose}
radice=${1:-backup}
cartella="$radice/picus"
giorni=${PICUS_BACKUP_GIORNI:-14}
istante=$(date -u +%Y%m%dT%H%M%SZ)

# Il database attivo è quello della configurazione effettiva di Compose: lo stack del VPS demo lo sceglie al
# rilascio (PICUS_VPS_DB_NAME, esposto a picus-db come PICUS_HEALTH_DATABASE), lo stack standard usa picus.
# Se la configurazione non si legge il backup si ferma: un default qui salverebbe il database sbagliato.
configurazione=$($compose config picus-db)
database=$(printf '%s\n' "$configurazione" | sed -n 's/^ *PICUS_HEALTH_DATABASE: *//p' | tr -d "\"'" | head -n 1)
database=${database:-picus}
case $database in
    *[!A-Za-z0-9_]*) echo "Nome del database non valido: $database" >&2; exit 1 ;;
esac
# Il container avviato deve usare lo stesso database (picus se non ha la variabile): se la configurazione è
# cambiata dopo l'avvio il backup si ferma.
in_uso=$($compose exec -T picus-db sh -c 'printf %s "${PICUS_HEALTH_DATABASE:-picus}"')
if [ "$in_uso" != "$database" ]; then
    echo "picus-db usa il database $in_uso ma la configurazione indica $database: riavvia lo stack o correggi la configurazione." >&2
    exit 1
fi

# La cartella indicata si crea se manca ma non si modifica; i backup contengono dati personali, quindi la
# sottocartella picus/ e i suoi file sono leggibili solo dal proprietario.
mkdir -p "$radice"
umask 077
mkdir -p "$cartella"
chmod 700 "$cartella"
# Se la cartella sta dentro il repository Git non deve mai proporre i dump.
[ -e "$cartella/.gitignore" ] || printf '*\n' > "$cartella/.gitignore"

temporaneo=$(mktemp -d "$cartella/.in-corso-XXXXXX")
trap 'rm -rf "$temporaneo"' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM HUP

dump="picus-$database-$istante.dump"
$compose exec -T picus-db pg_dump --format=custom --username=picus --dbname="$database" > "$temporaneo/$dump"
# Un dump che pg_restore non sa elencare non vale come backup.
$compose exec -T picus-db pg_restore --list < "$temporaneo/$dump" > /dev/null
mv "$temporaneo/$dump" "$cartella/$dump"
echo "Database $database: $cartella/$dump"

# Database della Rendicontazione: il nome viene dall'URL JDBC del servizio nella configurazione effettiva, altrimenti
# è quello predefinito. Un cluster che non lo ha ancora (servizio mai avviato) non è un errore.
servizio=$($compose config picus-rendicontazione 2>/dev/null || true)
database_servizio=$(printf '%s\n' "$servizio" \
    | sed -n 's|^ *RENDICONTAZIONE_DB_URL: *jdbc:postgresql://[^/]*/\([A-Za-z0-9_]*\).*|\1|p' | head -n 1)
database_servizio=${database_servizio:-rendicontazione}
esiste=$($compose exec -T picus-db psql -XAt --username=picus --dbname=postgres \
    -c "select 1 from pg_database where datname = '$database_servizio'")
if [ "$esiste" = 1 ]; then
    dump_servizio="rendicontazione-$database_servizio-$istante.dump"
    $compose exec -T picus-db pg_dump --format=custom --username=picus --dbname="$database_servizio" \
        > "$temporaneo/$dump_servizio"
    $compose exec -T picus-db pg_restore --list < "$temporaneo/$dump_servizio" > /dev/null
    mv "$temporaneo/$dump_servizio" "$cartella/$dump_servizio"
    echo "Database $database_servizio della Rendicontazione: $cartella/$dump_servizio"
else
    echo "Database $database_servizio della Rendicontazione assente: nessun dump."
fi

# Senza l'elenco dei servizi non si sa se lo storico andava copiato: il backup risulta incompleto.
if ! avviati=$($compose ps --services --status running); then
    echo "Backup incompleto: il dump $cartella/$dump è salvo, ma Compose non ha elencato i servizi avviati e lo storico del servizio di stato non è stato copiato." >&2
    exit 1
fi
if printf '%s\n' "$avviati" | grep -qx picus-stato; then
    storico="storico-stato-$istante"
    $compose cp picus-stato:/var/lib/picus-stato "$temporaneo/$storico"
    # docker cp conserva i permessi del container: si tolgono quelli di gruppo e degli altri.
    chmod -R go-rwx "$temporaneo/$storico"
    mv "$temporaneo/$storico" "$cartella/$storico"
    echo "Storico del servizio di stato: $cartella/$storico"
fi

# Resti di un backup interrotto in modo brusco (kill -9, spegnimento).
find "$cartella" -maxdepth 1 -name '.in-corso-*' -mtime +0 -exec rm -rf {} +

if [ "$giorni" -gt 0 ]; then
    find "$cartella" -maxdepth 1 \( -name 'picus-*.dump' -o -name 'rendicontazione-*.dump' \
        -o -name 'storico-stato-*' \) -mtime "+$giorni" -exec rm -rf {} +
fi
