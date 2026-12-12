#!/usr/bin/env bash
# Copia le schede del monitoraggio trimestrale e le finestre di rettifica da PICUS al servizio della
# rendicontazione: in una sola transazione sul database del servizio il contenuto di schede e finestre_rettifica
# diventa quello di monitoraggio_schede e monitoraggio_finestre_rettifica, e completezza_trimestri riparte
# dall'ultimo passaggio di trimestre annunciato da PICUS. Poi confronta i due database.
# Si può rilanciare: ogni esecuzione riporta il servizio allo stato di PICUS. Opzioni: copia-dati.sh --help.
set -euo pipefail

uso() {
    cat <<'TESTO'
Uso: PICUS_DB_URI=... RENDICONTAZIONE_DB_URI=... scripts/rendicontazione/copia-dati.sh --scritture-sospese

Copia schede e finestre di rettifica del monitoraggio da PICUS al servizio della rendicontazione. Il contenuto
delle tabelle schede e finestre_rettifica del servizio viene sostituito, in una sola transazione, con quello di
monitoraggio_schede e monitoraggio_finestre_rettifica di PICUS. Nella stessa transazione completezza_trimestri
riparte dall'ultimo stato noto a PICUS, per ogni trimestre con schede o con avvisi del trimestre:
  - progressivo: il più alto fra gli avvisi SCHEDE_TRIMESTRE_COMPLETE e SCHEDE_TRIMESTRE_RIAPERTO del trimestre
    (0 senza avvisi; quelli registrati prima del servizio valgono 1), così il primo passaggio che il servizio
    annuncia ha un progressivo che PICUS non ha ancora visto;
  - attesi, ricevuti e stato come li calcola il servizio: attesi gli operatori attivi in PICUS più chi ha già
    inviato, ricevuti chi ha inviato, COMPLETO se mancano zero schede; verificato_il è l'istante della copia.
Se lo stato non corrisponde all'ultimo passaggio annunciato (per esempio un trimestre annunciato completo con un
operatore attivato dopo), la prima verifica del servizio annuncia il passaggio con il progressivo successivo. Alla
fine il numero di righe e l'md5 delle righe di ogni tabella devono coincidere sui due database, altrimenti lo
script termina con errore. Rilanciarlo dà lo stesso risultato.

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

# Ultimo stato noto a PICUS per ogni trimestre con schede o con avvisi del trimestre: progressivo più alto fra gli
# avvisi, operatori attesi (attivi più chi ha già inviato) e schede degli operatori ricevute.
PASSAGGI="a.tipo in ('SCHEDE_TRIMESTRE_COMPLETE', 'SCHEDE_TRIMESTRE_RIAPERTO')"
DEL_TRIMESTRE="s.tipo = 'OPERATORE' and s.anno = t.anno and s.trimestre = t.trimestre"
COMPLETEZZA_PICUS="select t.anno, t.trimestre,"
COMPLETEZZA_PICUS+=" (select coalesce(max(a.progressivo), 0) from comunicazioni_avvisi_operativi a"
COMPLETEZZA_PICUS+=" where $PASSAGGI and a.anno = t.anno and a.trimestre = t.trimestre),"
COMPLETEZZA_PICUS+=" (select count(*) from (select u.id from utenze_account u"
COMPLETEZZA_PICUS+=" where u.ruolo = 'OPERATORE' and u.stato = 'ATTIVO'"
COMPLETEZZA_PICUS+=" union select s.autore_id from monitoraggio_schede s where $DEL_TRIMESTRE) attesi),"
COMPLETEZZA_PICUS+=" (select count(distinct s.autore_id) from monitoraggio_schede s where $DEL_TRIMESTRE)"
COMPLETEZZA_PICUS+=" from (select anno, trimestre from monitoraggio_schede union"
COMPLETEZZA_PICUS+=" select a.anno, a.trimestre from comunicazioni_avvisi_operativi a where $PASSAGGI) t"
COMPLETEZZA_PICUS+=" order by t.anno, t.trimestre"

# Il flusso letto dal psql del servizio: comandi SQL e, dopo ogni \copy from stdin, le righe esportate da PICUS
# chiuse da «\.». Il commit si scrive solo dopo che entrambe le esportazioni sono riuscite: se PICUS non risponde, il
# flusso si interrompe prima, la transazione resta aperta e il server la annulla quando psql si scollega.
flusso_copia() {
    printf '%s\n' "$PREAMBOLO"
    cat <<'SQL'
set lock_timeout = '10s';
begin;
lock table schede, finestre_rettifica, completezza_trimestri in exclusive mode;
create temp table arrivo_schede on commit drop as select :colonne_schede from schede with no data;
create temp table arrivo_finestre on commit drop as select :colonne_finestre from finestre_rettifica with no data;
create temp table arrivo_completezza (
    anno integer not null,
    trimestre integer not null,
    progressivo integer not null,
    attesi integer not null,
    ricevuti integer not null,
    primary key (anno, trimestre)
) on commit drop;
\copy arrivo_schede from stdin
SQL
    esporta "$PICUS_DB_URI" "select $COLONNE_SCHEDE from monitoraggio_schede order by id" || exit 1
    printf '%s\n' '\.' '\copy arrivo_finestre from stdin'
    esporta "$PICUS_DB_URI" "select $COLONNE_FINESTRE from monitoraggio_finestre_rettifica order by tipo" || exit 1
    printf '%s\n' '\.' '\copy arrivo_completezza from stdin'
    esporta "$PICUS_DB_URI" "$COMPLETEZZA_PICUS" || exit 1
    printf '%s\n' '\.'
    cat <<'SQL'
delete from schede;
insert into schede (:colonne_schede) select :colonne_schede from arrivo_schede;
delete from finestre_rettifica;
insert into finestre_rettifica (:colonne_finestre) select :colonne_finestre from arrivo_finestre;
-- Come Completezza.verificata del servizio: completo se ci sono attesi e tutti hanno inviato.
delete from completezza_trimestri;
insert into completezza_trimestri (anno, trimestre, stato, attesi, ricevuti, progressivo, verificato_il)
select anno, trimestre, case when attesi > 0 and ricevuti = attesi then 'COMPLETO' else 'INCOMPLETO' end,
       attesi, ricevuti, progressivo, now()
  from arrivo_completezza;
select count(*) as schede from arrivo_schede \gset
select count(*) as finestre from arrivo_finestre \gset
select count(*) as trimestri from arrivo_completezza \gset
commit;
\echo '  schede copiate:' :schede
\echo '  finestre di rettifica copiate:' :finestre
\echo '  trimestri con la completezza di PICUS:' :trimestri
SQL
}

# Confronta i progressivi dei passaggi annunciati da PICUS con le righe di completezza_trimestri del servizio. Attesi,
# ricevuti e stato non si confrontano: dipendono anche dagli account di PICUS, che le scritture sospese non fermano.
verifica_completezza() {
    local picus servizio
    picus=$(impronta "$PICUS_DB_URI" "($COMPLETEZZA_PICUS) p (anno, trimestre, progressivo, attesi, ricevuti)" \
        "anno, trimestre, progressivo" 'r.anno, r.trimestre') || exit 1
    servizio=$(impronta "$RENDICONTAZIONE_DB_URI" completezza_trimestri "anno, trimestre, progressivo" \
        'r.anno, r.trimestre') || exit 1
    if [ "$picus" = "$servizio" ]; then
        printf '  %-54s uguali: %s righe, md5 %s\n' "passaggi del trimestre = completezza_trimestri" \
            "${picus%% *}" "${picus#* }"
    else
        printf '  %-54s DIVERSE\n      PICUS:    %s righe, md5 %s\n      servizio: %s righe, md5 %s\n' \
            "passaggi del trimestre = completezza_trimestri" "${picus%% *}" "${picus#* }" "${servizio%% *}" \
            "${servizio#* }"
        DATI_DIVERSI=1
    fi
}

echo "Copia del monitoraggio da PICUS al servizio della rendicontazione"
if ! flusso_copia | psql_su "$RENDICONTAZIONE_DB_URI" --file=- \
    --set=colonne_schede="$COLONNE_SCHEDE" --set=colonne_finestre="$COLONNE_FINESTRE"; then
    echo "Copia non riuscita: il database del servizio non è stato modificato." >&2
    exit 1
fi

verifica_dati
verifica_completezza
if [ "$DATI_DIVERSI" -ne 0 ]; then
    echo "Verifica non superata: i dati del servizio non coincidono con quelli di PICUS." >&2
    exit 1
fi
echo "Copia completata e verificata."
