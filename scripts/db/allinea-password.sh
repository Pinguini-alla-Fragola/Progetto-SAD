#!/bin/sh
set -eu

export PGCONNECT_TIMEOUT=5

autentica() {
    PGPASSWORD="$POSTGRES_PASSWORD" psql -w -Xq -h picus-db -U picus -d picus -c 'select 1' >/dev/null
}

if errore=$(autentica 2>&1); then
    echo "Credenziali PostgreSQL verificate."
    exit 0
fi
case "$errore" in
    *'password authentication failed for user "picus"'*) ;;
    *)
        printf '%s\n' "$errore" >&2
        exit 1
        ;;
esac

if [ "$(printf '%s' "$POSTGRES_PASSWORD" | tr -d '\r\n')" != "$POSTGRES_PASSWORD" ]; then
    echo "Imposta PICUS_DB_PASSWORD su una sola riga per aggiornare la password." >&2
    exit 1
fi

# Il socket locale permette di recuperare un volume con una password precedente.
# psql cifra la password prima di inviarla al server e la legge dalla pipe.
printf '%s\n%s\n' "$POSTGRES_PASSWORD" "$POSTGRES_PASSWORD" |
    psql -w -Xq -h /var/run/postgresql -U picus -d picus -v ON_ERROR_STOP=1 -c '\password picus'
autentica
echo "Password PostgreSQL aggiornata e verificata."
