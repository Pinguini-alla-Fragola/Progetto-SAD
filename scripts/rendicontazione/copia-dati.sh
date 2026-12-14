#!/usr/bin/env bash
# Copia le schede del monitoraggio trimestrale, le finestre di rettifica e le figure professionali da PICUS al servizio
# della rendicontazione: in una sola transazione sul database del servizio il contenuto di schede, finestre_rettifica,
# figure, elenco_figure e schede_figure diventa quello delle tabelle monitoraggio_ di PICUS, e completezza_trimestri
# riparte dall'ultimo passaggio di trimestre annunciato da PICUS, controllata prima del commit. Poi confronta i due
# database, aspetta che il servizio verifichi i trimestri rimasti da verificare e controlla i progressivi che ha fatto
# avanzare.
# Si può rilanciare: ogni esecuzione riporta il servizio allo stato di PICUS. Opzioni: copia-dati.sh --help.
set -euo pipefail

uso() {
    cat <<'TESTO'
Uso: PICUS_DB_URI=... RENDICONTAZIONE_DB_URI=... scripts/rendicontazione/copia-dati.sh --scritture-sospese
       [--attesa-verifica=SECONDI]

Copia schede, finestre di rettifica e figure professionali del monitoraggio da PICUS al servizio della
rendicontazione. Il contenuto delle tabelle schede, finestre_rettifica, figure, elenco_figure e schede_figure del
servizio viene sostituito, in una sola transazione, con quello di monitoraggio_schede,
monitoraggio_finestre_rettifica, monitoraggio_figure, monitoraggio_elenco_figure e monitoraggio_schede_figure di
PICUS. Nella stessa transazione completezza_trimestri
riparte dall'ultimo stato noto a PICUS, per ogni trimestre con schede o con avvisi del trimestre:
  - progressivo: il più alto fra gli avvisi SCHEDE_TRIMESTRE_COMPLETE e SCHEDE_TRIMESTRE_RIAPERTO del trimestre
    (0 senza avvisi; quelli registrati prima del servizio valgono 1), così il primo passaggio che il servizio
    annuncia ha un progressivo che PICUS non ha ancora visto;
  - attesi e ricevuti come li calcola il servizio: attesi gli operatori attivi in PICUS più chi ha già inviato,
    ricevuti chi ha inviato;
  - stato: COMPLETO, con verificato_il all'istante della copia, solo se mancano zero schede e l'ultimo passaggio
    annunciato da PICUS è un completamento (progressivo dispari). Ogni altro trimestre resta IN_ATTESA_DI_VERIFICA,
    senza verificato_il: il lavoro periodico del servizio lo rivaluta al primo giro con gli operatori attivi di
    Utenze e annuncia il passaggio mancante con il progressivo successivo (per esempio un trimestre annunciato
    completo, con un operatore attivato dopo, si riapre con il progressivo 2).
Prima del commit, con le tabelle del servizio ancora bloccate, il progressivo importato di ogni trimestre deve
essere quello letto da PICUS: altrimenti la copia si annulla. Dopo il commit il numero di righe e l'md5 delle righe
di schede, finestre e figure devono coincidere sui due database. Poi lo script aspetta che il servizio non abbia più
trimestri in attesa di verifica: le scritture si riattivano solo dopo, così il primo invio trova già annunciato il
passaggio mancante. Infine ogni trimestre deve avere nel servizio il progressivo di PICUS, o uno più alto solo se
l'outbox del servizio ha un passaggio annunciato per ogni progressivo in più. Ogni controllo non superato fa
terminare lo script con errore. Rilanciarlo dà lo stesso risultato.

Variabili d'ambiente (URI libpq, per esempio postgresql://utente@host:5432/picus; la password può stare in
~/.pgpass invece che nell'URI):
  PICUS_DB_URI            database di PICUS, da cui si leggono i dati
  RENDICONTAZIONE_DB_URI  database del servizio della rendicontazione, in cui si scrivono

Opzioni:
  --scritture-sospese  obbligatoria: conferma che le scritture del monitoraggio sono sospese. PICUS deve girare
                       con picus.rendicontazione.scritture-sospese=true (variabile d'ambiente
                       PICUS_RENDICONTAZIONE_SCRITTURE_SOSPESE=true): così POST e PUT su /api/monitoraggio/**
                       rispondono 503 su entrambi i percorsi, in PICUS e verso il servizio.
  --attesa-verifica=SECONDI
                       quanto aspettare la verifica del servizio, che gira ogni minuto (predefinito 180); 0 non
                       aspetta. Se allo scadere restano trimestri in attesa, lo script termina con errore: il servizio
                       deve girare e Utenze rispondere.
  -h, --help           mostra questo testo
TESTO
}

ATTESA_VERIFICA=180

# Opzioni di questo script, lette da leggi_argomenti di comune.sh.
opzione_dello_script() {
    case $1 in
        --attesa-verifica=*)
            ATTESA_VERIFICA=${1#*=}
            if ! [[ $ATTESA_VERIFICA =~ ^[0-9]+$ ]]; then
                echo "--attesa-verifica vuole un numero di secondi: $1" >&2
                exit 2
            fi
            ;;
        *) return 1 ;;
    esac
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
lock table schede, finestre_rettifica, figure, elenco_figure, schede_figure, completezza_trimestri
    in exclusive mode;
create temp table arrivo_schede on commit drop as select :colonne_schede from schede with no data;
create temp table arrivo_finestre on commit drop as select :colonne_finestre from finestre_rettifica with no data;
create temp table arrivo_figure on commit drop as select :colonne_figure from figure with no data;
create temp table arrivo_elenco_figure on commit drop as select :colonne_elenco_figure from elenco_figure with no data;
create temp table arrivo_schede_figure on commit drop as select :colonne_schede_figure from schede_figure with no data;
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
    printf '%s\n' '\.' '\copy arrivo_figure from stdin'
    esporta "$PICUS_DB_URI" "select $COLONNE_FIGURE from monitoraggio_figure order by id" || exit 1
    printf '%s\n' '\.' '\copy arrivo_elenco_figure from stdin'
    esporta "$PICUS_DB_URI" "select $COLONNE_ELENCO_FIGURE from monitoraggio_elenco_figure order by id" || exit 1
    printf '%s\n' '\.' '\copy arrivo_schede_figure from stdin'
    esporta "$PICUS_DB_URI" \
        "select $COLONNE_SCHEDE_FIGURE from monitoraggio_schede_figure order by scheda_id, figura_id" || exit 1
    printf '%s\n' '\.' '\copy arrivo_completezza from stdin'
    esporta "$PICUS_DB_URI" "$COMPLETEZZA_PICUS" || exit 1
    printf '%s\n' '\.'
    cat <<'SQL'
-- Le figure dichiarate prima delle schede e delle figure: una figura usata non si elimina. I nomi e le posizioni
-- unici si controllano al commit.
delete from schede_figure;
delete from schede;
delete from figure;
insert into figure (:colonne_figure) select :colonne_figure from arrivo_figure;
update elenco_figure e set versione_record = a.versione_record from arrivo_elenco_figure a where a.id = e.id;
insert into schede (:colonne_schede) select :colonne_schede from arrivo_schede;
insert into schede_figure (:colonne_schede_figure) select :colonne_schede_figure from arrivo_schede_figure;
delete from finestre_rettifica;
insert into finestre_rettifica (:colonne_finestre) select :colonne_finestre from arrivo_finestre;
-- Come Completezza.verificata del servizio: completo se ci sono attesi e tutti hanno inviato. È confermato solo il
-- completamento già annunciato da PICUS (progressivo dispari); ogni altro trimestre resta in attesa di verifica,
-- con il progressivo di PICUS, e il lavoro periodico del servizio lo rivaluta.
delete from completezza_trimestri;
insert into completezza_trimestri (anno, trimestre, stato, attesi, ricevuti, progressivo, verificato_il)
select anno, trimestre, case when annunciato then 'COMPLETO' else 'IN_ATTESA_DI_VERIFICA' end,
       attesi, ricevuti, progressivo, case when annunciato then now() end
  from (select *, attesi > 0 and ricevuti = attesi and progressivo % 2 = 1 as annunciato
          from arrivo_completezza) c;
-- Con le tabelle ancora bloccate il lavoro periodico del servizio non può far avanzare i progressivi: ogni trimestre
-- importato deve avere quello letto da PICUS. L'avanzamento dopo il commit si controlla a parte, dopo l'attesa.
\set VERBOSITY terse
create function pg_temp.controlla(riuscito boolean, messaggio text) returns boolean language plpgsql as $controlla$
begin
    if not riuscito then
        raise exception '%', messaggio;
    end if;
    return true;
end
$controlla$;
with letti as (select anno, trimestre, progressivo from arrivo_completezza),
importati as (select anno, trimestre, progressivo from completezza_trimestri),
diversi as (
    select 'letto in PICUS' as dove, d.* from (select * from letti except all select * from importati) d
    union all
    select 'importato', d.* from (select * from importati except all select * from letti) d
)
select pg_temp.controlla(count(*) = 0, format('Completezza importata diversa da quella letta in PICUS: %s',
           string_agg(format('%s/%s progressivo %s %s', anno, trimestre, progressivo, dove), '; '
                      order by anno, trimestre, dove))) as controllo
  from diversi \gset
\set VERBOSITY default
select count(*) as schede from arrivo_schede \gset
select count(*) as finestre from arrivo_finestre \gset
select count(*) as figure from arrivo_figure \gset
select count(*) as figure_dichiarate from arrivo_schede_figure \gset
select count(*) as trimestri from arrivo_completezza \gset
select count(*) as da_verificare from completezza_trimestri where stato = 'IN_ATTESA_DI_VERIFICA' \gset
commit;
\echo '  schede copiate:' :schede
\echo '  finestre di rettifica copiate:' :finestre
\echo '  figure professionali copiate:' :figure
\echo '  figure dichiarate nelle schede copiate:' :figure_dichiarate
\echo '  trimestri con la completezza di PICUS:' :trimestri
\echo '  trimestri da verificare dal servizio:' :da_verificare
SQL
}

echo "Copia del monitoraggio da PICUS al servizio della rendicontazione"
if ! flusso_copia | psql_su "$RENDICONTAZIONE_DB_URI" --file=- \
    --set=colonne_schede="$COLONNE_SCHEDE" --set=colonne_finestre="$COLONNE_FINESTRE" \
    --set=colonne_figure="$COLONNE_FIGURE" --set=colonne_elenco_figure="$COLONNE_ELENCO_FIGURE" \
    --set=colonne_schede_figure="$COLONNE_SCHEDE_FIGURE"; then
    echo "Copia non riuscita: il database del servizio non è stato modificato." >&2
    exit 1
fi

trimestri_in_attesa() {
    psql_su "$RENDICONTAZIONE_DB_URI" --tuples-only --no-align \
        --command="select count(*) from completezza_trimestri where stato = 'IN_ATTESA_DI_VERIFICA'"
}

# Il lavoro periodico del servizio verifica ogni minuto i trimestri in attesa. Finché ne restano, un invio
# potrebbe completare un trimestre prima che il servizio annunci il passaggio mancante: le scritture si
# riattivano solo dopo.
attendi_verifica() {
    local in_attesa scadenza=$((SECONDS + ATTESA_VERIFICA))
    in_attesa=$(trimestri_in_attesa) || exit 1
    if [ "$in_attesa" -gt 0 ] && [ "$ATTESA_VERIFICA" -eq 0 ]; then
        echo "Trimestri in attesa della verifica del servizio: $in_attesa. Attesa saltata: riattiva le scritture" \
            "solo quando il servizio li ha verificati."
        return
    fi
    while [ "$in_attesa" -gt 0 ] && [ "$SECONDS" -lt "$scadenza" ]; do
        sleep 2
        in_attesa=$(trimestri_in_attesa) || exit 1
    done
    if [ "$in_attesa" -gt 0 ]; then
        echo "Dopo $ATTESA_VERIFICA secondi i trimestri in attesa della verifica del servizio sono ancora" \
            "$in_attesa: il servizio deve girare e Utenze rispondere. Non riattivare le scritture; rilancia lo" \
            "script." >&2
        exit 1
    fi
    echo "Nessun trimestre in attesa della verifica del servizio: i passaggi da annunciare sono nell'outbox."
}

# Dopo il commit il lavoro periodico può far avanzare il progressivo di un trimestre, annunciando ogni passaggio
# nell'outbox nella stessa transazione. Il servizio deve avere ogni trimestre di PICUS con lo stesso progressivo, o con
# uno più alto e un passaggio annunciato per ogni progressivo in più; lo stesso vale, da 0, per i trimestri che il
# servizio ha registrato da sé dopo la copia. Attesi, ricevuti e stato non si confrontano: dipendono anche dagli
# account di PICUS, che le scritture sospese non fermano.
flusso_avanzamento() {
    printf '%s\n' "$PREAMBOLO"
    cat <<'SQL'
create temp table letti (
    anno integer not null,
    trimestre integer not null,
    progressivo integer not null,
    attesi integer not null,
    ricevuti integer not null
);
\copy letti from stdin
SQL
    esporta "$PICUS_DB_URI" "$COMPLETEZZA_PICUS" || exit 1
    printf '%s\n' '\.'
    cat <<'SQL'
\set VERBOSITY terse
create function pg_temp.controlla(riuscito boolean, messaggio text) returns boolean language plpgsql as $controlla$
begin
    if not riuscito then
        raise exception '%', messaggio;
    end if;
    return true;
end
$controlla$;
create temp table confronto as
select coalesce(l.anno, c.anno) as anno, coalesce(l.trimestre, c.trimestre) as trimestre,
       coalesce(l.progressivo, 0) as picus, c.progressivo as servizio,
       (select count(distinct o.dati ->> 'progressivo') from outbox o
         where o.tipo in ('TrimestreCompletato', 'TrimestreRiaperto')
           and o.dati ->> 'anno' = coalesce(l.anno, c.anno)::text
           and o.dati ->> 'trimestre' = coalesce(l.trimestre, c.trimestre)::text
           and (o.dati ->> 'progressivo')::integer between coalesce(l.progressivo, 0) + 1 and c.progressivo)
           as annunciati
  from letti l full join completezza_trimestri c on c.anno = l.anno and c.trimestre = l.trimestre;
select count(*) filter (where servizio = picus) as uguali,
       count(*) filter (where servizio > picus and annunciati = servizio - picus) as avanzati
  from confronto \gset
\echo '  trimestri con il progressivo di PICUS:' :uguali
\echo '  trimestri avanzati dal servizio con i passaggi annunciati:' :avanzati
\pset tuples_only on
\pset format unaligned
select format('    %s/%s: progressivo %s in PICUS, %s nel servizio', anno, trimestre, picus, servizio)
  from confronto where servizio > picus and annunciati = servizio - picus order by anno, trimestre;
with errati as (
    select anno, trimestre, case
               when servizio is null then 'manca nel servizio'
               when servizio < picus then format('progressivo %s nel servizio, %s in PICUS', servizio, picus)
               else format('progressivo %s nel servizio, %s in PICUS, passaggi annunciati %s', servizio, picus,
                           annunciati)
           end as motivo
      from confronto
     where servizio is null or servizio < picus or (servizio > picus and annunciati <> servizio - picus)
)
select pg_temp.controlla(count(*) = 0, format('Progressivi del servizio non spiegati da PICUS e dall''outbox: %s',
           string_agg(format('%s/%s, %s', anno, trimestre, motivo), '; ' order by anno, trimestre))) as controllo
  from errati \gset
SQL
}

verifica_avanzamento() {
    echo "Progressivi dei trimestri (PICUS e passaggi annunciati dal servizio dopo la copia):"
    if ! flusso_avanzamento | psql_su "$RENDICONTAZIONE_DB_URI" --file=-; then
        echo "Verifica non superata: i progressivi del servizio non sono quelli di PICUS né avanzati con i" \
            "passaggi annunciati." >&2
        exit 1
    fi
}

verifica_dati
if [ "$DATI_DIVERSI" -ne 0 ]; then
    echo "Verifica non superata: i dati del servizio non coincidono con quelli di PICUS." >&2
    exit 1
fi
attendi_verifica
verifica_avanzamento
echo "Copia completata e verificata."
