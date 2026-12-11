#!/usr/bin/env bash
# Copia le schede del monitoraggio trimestrale e le finestre di rettifica da PICUS al servizio della
# rendicontazione: in una sola transazione sul database del servizio il contenuto di schede e finestre_rettifica
# diventa quello di monitoraggio_schede e monitoraggio_finestre_rettifica. Poi confronta i due database.
# Si può rilanciare: ogni esecuzione riporta il servizio allo stato di PICUS. Opzioni: copia-dati.sh --help.
set -euo pipefail

uso() {
    cat <<'TESTO'
Uso: PICUS_DB_URI=... RENDICONTAZIONE_DB_URI=... scripts/rendicontazione/copia-dati.sh --scritture-sospese

Copia schede e finestre di rettifica del monitoraggio da PICUS al servizio della rendicontazione. Il contenuto
delle tabelle schede e finestre_rettifica del servizio viene sostituito, in una sola transazione, con quello di
monitoraggio_schede e monitoraggio_finestre_rettifica di PICUS. Alla fine il numero di righe e l'md5 delle righe
di ogni tabella devono coincidere sui due database, altrimenti lo script termina con errore. Rilanciarlo dà lo
stesso risultato.

Variabili d'ambiente (URI libpq, per esempio postgresql://utente@host:5432/picus; la password può stare in
~/.pgpass invece che nell'URI):
  PICUS_DB_URI            database di PICUS, da cui si leggono i dati
  RENDICONTAZIONE_DB_URI  database del servizio della rendicontazione, in cui si scrivono

Opzioni:
  --scritture-sospese  obbligatoria: conferma che le scritture del monitoraggio sono sospese. PICUS deve girare
                       con picus.rendicontazione.scritture-sospese=true (variabile d'ambiente
                       PICUS_RENDICONTAZIONE_SCRITTURE_SOSPESE=true): così POST e PUT su /api/monitoraggio/**
                       rispondono 503 su entrambi i percorsi, in PICUS e verso il servizio.
  -h, --help           mostra questo testo
TESTO
}

cartella=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
# shellcheck source=comune.sh
source "$cartella/comune.sh"

leggi_argomenti "$@"
controlla_ambiente

# Il flusso letto dal psql del servizio: comandi SQL e, dopo ogni \copy from stdin, le righe esportate da PICUS
# chiuse da «\.». Il commit si scrive solo dopo che entrambe le esportazioni sono riuscite: se PICUS non risponde, il
# flusso si interrompe prima, la transazione resta aperta e il server la annulla quando psql si scollega.
flusso_copia() {
    printf '%s\n' "$PREAMBOLO"
    cat <<'SQL'
set lock_timeout = '10s';
begin;
lock table schede, finestre_rettifica in exclusive mode;
create temp table arrivo_schede on commit drop as select :colonne_schede from schede with no data;
create temp table arrivo_finestre on commit drop as select :colonne_finestre from finestre_rettifica with no data;
\copy arrivo_schede from stdin
SQL
    esporta "$PICUS_DB_URI" "select $COLONNE_SCHEDE from monitoraggio_schede order by id" || exit 1
    printf '%s\n' '\.' '\copy arrivo_finestre from stdin'
    esporta "$PICUS_DB_URI" "select $COLONNE_FINESTRE from monitoraggio_finestre_rettifica order by tipo" || exit 1
    printf '%s\n' '\.'
    cat <<'SQL'
delete from schede;
insert into schede (:colonne_schede) select :colonne_schede from arrivo_schede;
delete from finestre_rettifica;
insert into finestre_rettifica (:colonne_finestre) select :colonne_finestre from arrivo_finestre;
select count(*) as schede from arrivo_schede \gset
select count(*) as finestre from arrivo_finestre \gset
commit;
\echo '  schede copiate:' :schede
\echo '  finestre di rettifica copiate:' :finestre
SQL
}

echo "Copia del monitoraggio da PICUS al servizio della rendicontazione"
if ! flusso_copia | psql_su "$RENDICONTAZIONE_DB_URI" --file=- \
    --set=colonne_schede="$COLONNE_SCHEDE" --set=colonne_finestre="$COLONNE_FINESTRE"; then
    echo "Copia non riuscita: il database del servizio non è stato modificato." >&2
    exit 1
fi

verifica_dati
if [ "$DATI_DIVERSI" -ne 0 ]; then
    echo "Verifica non superata: i dati del servizio non coincidono con quelli di PICUS." >&2
    exit 1
fi
echo "Copia completata e verificata."
