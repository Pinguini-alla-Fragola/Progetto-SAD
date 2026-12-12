#!/bin/sh
# Crea, o riallinea, ruolo e database del servizio di Rendicontazione nel PostgreSQL di PICUS.
# Al primo avvio di un volume vuoto lo esegue l'immagine di PostgreSQL (docker-entrypoint-initdb.d); nella demo lo
# esegue anche picus-db-credenziali a ogni avvio. Nello stack di esercizio, su un volume già esistente e dopo ogni
# cambio di RENDICONTAZIONE_DB_PASSWORD, si rilancia dalla radice del repository:
#   docker compose exec -T picus-db sh < scripts/db/crea-database-rendicontazione.sh
# Sul VPS demo al posto di «docker compose» va /opt/picus-demo/compose; per una copia di collaudo si sceglie un altro
# nome di database:
#   docker compose exec -T -e RENDICONTAZIONE_DB_NOME=rendicontazione_collaudo picus-db sh < scripts/db/crea-database-rendicontazione.sh
# Rieseguirlo non cambia i dati: crea solo ciò che manca e riallinea la password e i permessi.
# Il database è del solo ruolo del servizio: nessun altro utente (per esempio picus_runtime, l'utente della webapp sul
# VPS demo) ha CONNECT. In locale l'utente picus resta il superutente del cluster e quindi può comunque leggerlo.

# Il corpo gira in una subshell: l'immagine di PostgreSQL esegue con «.» gli script non eseguibili, e così né
# set -eu né un errore cambiano la shell del suo entrypoint, che si ferma comunque se lo script fallisce.
crea_database_rendicontazione() (
    set -eu

    ruolo=${RENDICONTAZIONE_DB_USER:-rendicontazione}
    database=${RENDICONTAZIONE_DB_NOME:-rendicontazione}
    for nome in "$ruolo" "$database"; do
        case $nome in
            '' | *[!a-z0-9_]* | [0-9]*)
                echo "Nome non valido per ruolo o database della Rendicontazione: $nome" >&2
                return 1
                ;;
        esac
    done

    password=${RENDICONTAZIONE_DB_PASSWORD:-}
    if [ -z "$password" ]; then
        echo "Imposta RENDICONTAZIONE_DB_PASSWORD (file .env) per creare il database della Rendicontazione." >&2
        return 1
    fi
    if [ "$(printf '%s' "$password" | tr -d '\r\n')" != "$password" ]; then
        echo "Imposta RENDICONTAZIONE_DB_PASSWORD su una sola riga." >&2
        return 1
    fi

    # Sul socket locale, come superutente del cluster (POSTGRES_USER): durante l'inizializzazione il server ascolta
    # solo lì, e nel container avviato l'accesso dal socket è senza password.
    sql() {
        psql -w -X -q -v ON_ERROR_STOP=1 --username="${POSTGRES_USER:-postgres}" --dbname=postgres \
            -v ruolo="$ruolo" -v database="$database" "$@"
    }

    sql <<'SQL'
select format('create role %I login nosuperuser nocreatedb nocreaterole noinherit', :'ruolo')
where not exists (select 1 from pg_roles where rolname = :'ruolo')
\gexec
select format('alter role %I login nosuperuser nocreatedb nocreaterole noinherit', :'ruolo')
\gexec
select format('create database %I owner %I', :'database', :'ruolo')
where not exists (select 1 from pg_database where datname = :'database')
\gexec
select format('revoke all on database %I from public', :'database')
\gexec
select format('grant connect, temporary on database %I to %I', :'database', :'ruolo')
\gexec
SQL

    # psql cifra la password prima di inviarla al server e la legge dalla pipe: non compare tra gli argomenti dei
    # processi né nel log delle istruzioni.
    printf '%s\n%s\n' "$password" "$password" | sql -c "\\password $ruolo" > /dev/null
    echo "Database $database della Rendicontazione pronto, proprietario $ruolo."
)

crea_database_rendicontazione
