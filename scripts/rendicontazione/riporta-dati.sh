#!/usr/bin/env bash
# Riporta in PICUS il monitoraggio trimestrale registrato dal servizio della rendicontazione: schede nuove e
# rettificate con le loro figure, finestre di rettifica cambiate, elenco delle figure professionali cambiato e avvisi
# dei passaggi di trimestre ancora nell'outbox. Le scritture su
# PICUS stanno in una sola transazione, che prima del commit controlla i conflitti e che PICUS coincida con il
# servizio: altrimenti si annulla. Dopo il commit confronta i due database e solo se coincidono marca come inviati
# gli eventi dell'outbox. Si può rilanciare: un'esecuzione ripetuta non cambia nulla e non crea avvisi.
set -euo pipefail

uso() {
    cat <<'TESTO'
Uso: PICUS_DB_URI=... RENDICONTAZIONE_DB_URI=... scripts/rendicontazione/riporta-dati.sh --scritture-sospese

Riporta in PICUS i dati del monitoraggio registrati dal servizio della rendicontazione, in una sola transazione
sul database di PICUS:
  - inserisce le schede del servizio che PICUS non ha;
  - aggiorna, in tutte le colonne, le schede con numero_versione più alto nel servizio;
  - per le schede inserite o aggiornate, sostituisce le figure dichiarate con quelle del servizio;
  - aggiorna le finestre di rettifica con versione_record più alta nel servizio;
  - se l'elenco delle figure professionali ha versione_record più alta nel servizio, aggiunge, aggiorna ed elimina
    le figure come nel servizio;
  - per gli eventi TrimestreCompletato e TrimestreRiaperto dell'outbox non ancora inviati, registra gli avvisi
    SCHEDE_TRIMESTRE_COMPLETE e SCHEDE_TRIMESTRE_RIAPERTO per ogni account attivo del Banco, solo se il
    progressivo dell'evento supera l'ultimo già registrato per quel trimestre.
Prima del commit lo script controlla i conflitti e si ferma senza scrivere nulla se:
  - una scheda ha un autore che non è un account di PICUS;
  - una scheda o una finestra ha la stessa versione nei due database ma contenuto diverso, è più recente in PICUS
    oppure c'è solo in PICUS (il contenuto di una scheda comprende le sue figure);
  - l'elenco delle figure ha la stessa versione nei due database ma figure diverse, oppure è più recente in PICUS;
  - dopo le scritture PICUS non coinciderebbe, riga per riga, con il servizio.
Dopo il commit il numero di righe e l'md5 delle righe di schede, finestre e figure devono coincidere sui due database:
solo allora gli eventi consegnati si marcano come inviati nel servizio, altrimenti lo script termina con errore e
gli eventi restano da inviare. Rilanciarlo non cambia nulla e non crea avvisi doppi.

Variabili d'ambiente (URI libpq, per esempio postgresql://utente@host:5432/picus; la password può stare in
~/.pgpass invece che nell'URI):
  PICUS_DB_URI            database di PICUS, in cui si scrivono i dati
  RENDICONTAZIONE_DB_URI  database del servizio della rendicontazione, da cui si leggono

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

# Gli eventi da consegnare si leggono una volta sola: le stesse righe vanno a PICUS e poi, per identificativo, si
# marcano come inviate. Un evento scritto nel frattempo resta da inviare.
da_inviare="select id, tipo, dati, creato_il from outbox where inviato_il is null"
da_inviare+=" and tipo in ('TrimestreCompletato', 'TrimestreRiaperto') order by creato_il, id"
eventi=$(esporta "$RENDICONTAZIONE_DB_URI" "$da_inviare")

# Il flusso letto dal psql di PICUS: comandi SQL e, dopo ogni \copy from stdin, le righe del servizio chiuse da
# «\.». Il commit si scrive solo dopo che le esportazioni sono riuscite: se il servizio non risponde, il flusso si
# interrompe prima, la transazione resta aperta e il server la annulla quando psql si scollega.
flusso_ritorno() {
    printf '%s\n' "$PREAMBOLO"
    cat <<'SQL'
set lock_timeout = '10s';
begin;
lock table monitoraggio_schede, monitoraggio_finestre_rettifica, monitoraggio_figure, monitoraggio_elenco_figure,
    monitoraggio_schede_figure in exclusive mode;
create temp table arrivo_schede on commit drop
    as select :colonne_schede from monitoraggio_schede with no data;
create temp table arrivo_finestre on commit drop
    as select :colonne_finestre from monitoraggio_finestre_rettifica with no data;
create temp table arrivo_figure on commit drop
    as select :colonne_figure from monitoraggio_figure with no data;
create temp table arrivo_elenco_figure on commit drop
    as select :colonne_elenco_figure from monitoraggio_elenco_figure with no data;
create temp table arrivo_schede_figure on commit drop
    as select :colonne_schede_figure from monitoraggio_schede_figure with no data;
create temp table arrivo_eventi (
    id uuid primary key,
    tipo varchar(64) not null,
    dati jsonb not null,
    creato_il timestamp with time zone
) on commit drop;
\copy arrivo_schede from stdin
SQL
    esporta "$RENDICONTAZIONE_DB_URI" "select $COLONNE_SCHEDE from schede order by id" || exit 1
    printf '%s\n' '\.' '\copy arrivo_finestre from stdin'
    esporta "$RENDICONTAZIONE_DB_URI" "select $COLONNE_FINESTRE from finestre_rettifica order by tipo" || exit 1
    printf '%s\n' '\.' '\copy arrivo_figure from stdin'
    esporta "$RENDICONTAZIONE_DB_URI" "select $COLONNE_FIGURE from figure order by id" || exit 1
    printf '%s\n' '\.' '\copy arrivo_elenco_figure from stdin'
    esporta "$RENDICONTAZIONE_DB_URI" "select $COLONNE_ELENCO_FIGURE from elenco_figure order by id" || exit 1
    printf '%s\n' '\.' '\copy arrivo_schede_figure from stdin'
    esporta "$RENDICONTAZIONE_DB_URI" \
        "select $COLONNE_SCHEDE_FIGURE from schede_figure order by scheda_id, figura_id" || exit 1
    printf '%s\n' '\.' '\copy arrivo_eventi from stdin'
    if [ -n "$eventi" ]; then
        printf '%s\n' "$eventi"
    fi
    printf '%s\n' '\.'
    cat <<'SQL'
-- Controlli prima di ogni scrittura: un errore annulla la transazione e PICUS resta com'era.
\set VERBOSITY terse
create function pg_temp.controlla(riuscito boolean, messaggio text) returns boolean language plpgsql as $controlla$
begin
    if not riuscito then
        raise exception '%', messaggio;
    end if;
    return true;
end
$controlla$;

do $controlli$
declare
    quante bigint;
    elenco text;
begin
    select count(*), string_agg(distinct a.autore_id::text, ', ')
      into quante, elenco
      from arrivo_schede a
     where not exists (select 1 from utenze_account u where u.id = a.autore_id);
    if quante > 0 then
        raise exception 'Il servizio ha % schede con un autore che non è un account di PICUS (autori: %)',
            quante, elenco;
    end if;

    select count(*), string_agg(e.id::text, ', ' order by e.id)
      into quante, elenco
      from arrivo_eventi e
     where not (coalesce(e.dati ->> 'anno', '') ~ '^[0-9]{4}$'
            and coalesce(e.dati ->> 'trimestre', '') ~ '^[1-4]$'
            and coalesce(e.dati ->> 'progressivo', '') ~ '^[1-9][0-9]{0,8}$');
    if quante > 0 then
        raise exception 'Eventi dell''outbox senza anno, trimestre o progressivo validi (id: %)', elenco;
    end if;
end
$controlli$;

-- Il ritorno porta in PICUS solo schede nuove o con numero_versione più alto, e finestre ed elenco delle figure con
-- versione_record più alto. Le altre differenze sono conflitti: la copia non le sovrascriverebbe e PICUS resterebbe
-- diverso dal servizio. L'impronta di una scheda comprende le figure che dichiara.
with servizio as (
    select r.id, r.numero_versione, md5(r::text || coalesce((
               select string_agg(f::text, ',' order by f.figura_id)
                 from (select v.figura_id, v.ore from arrivo_schede_figure v where v.scheda_id = r.id) f), ''))
               as impronta
      from (select :colonne_schede from arrivo_schede) r
),
picus as (
    select r.id, r.numero_versione, md5(r::text || coalesce((
               select string_agg(f::text, ',' order by f.figura_id)
                 from (select v.figura_id, v.ore from monitoraggio_schede_figure v where v.scheda_id = r.id) f), ''))
               as impronta
      from (select :colonne_schede from monitoraggio_schede) r
),
conflitti as (
    select p.id, case when s.id is null then 'solo in PICUS'
                      when p.numero_versione > s.numero_versione then 'versione più recente in PICUS'
                      else 'stessa versione, contenuto diverso' end as motivo
      from picus p
      left join servizio s on s.id = p.id
     where s.id is null or p.numero_versione > s.numero_versione
        or (p.numero_versione = s.numero_versione and p.impronta <> s.impronta)
)
select pg_temp.controlla(count(*) = 0, format('Schede in conflitto fra PICUS e il servizio: %s',
           string_agg(format('%s, %s', id, motivo), '; ' order by id))) as controllo
  from conflitti \gset

with servizio as (
    select r.tipo, r.versione_record, md5(r::text) as impronta
      from (select :colonne_finestre from arrivo_finestre) r
),
picus as (
    select r.tipo, r.versione_record, md5(r::text) as impronta
      from (select :colonne_finestre from monitoraggio_finestre_rettifica) r
),
conflitti as (
    select p.tipo, case when s.tipo is null then 'solo in PICUS'
                        when p.versione_record > s.versione_record then 'versione più recente in PICUS'
                        else 'stessa versione, contenuto diverso' end as motivo
      from picus p
      left join servizio s on s.tipo = p.tipo
     where s.tipo is null or p.versione_record > s.versione_record
        or (p.versione_record = s.versione_record and p.impronta <> s.impronta)
)
select pg_temp.controlla(count(*) = 0, format('Finestre di rettifica in conflitto fra PICUS e il servizio: %s',
           string_agg(format('%s, %s', tipo, motivo), '; ' order by tipo collate "C"))) as controllo
  from conflitti \gset

with diverse as (
    (select :colonne_figure from monitoraggio_figure except all select :colonne_figure from arrivo_figure)
    union all
    (select :colonne_figure from arrivo_figure except all select :colonne_figure from monitoraggio_figure)
)
select pg_temp.controlla(s.versione_record > p.versione_record
           or (s.versione_record = p.versione_record and not exists (select 1 from diverse)),
           format('Figure professionali in conflitto fra PICUS e il servizio: versione %s in PICUS, %s nel servizio%s',
               p.versione_record, s.versione_record,
               case when s.versione_record = p.versione_record then ', figure diverse' else '' end)) as controllo
  from monitoraggio_elenco_figure p
  join arrivo_elenco_figure s on s.id = p.id \gset
\set VERBOSITY default

-- Decisi prima di scrivere: le schede da portare in PICUS e se l'elenco delle figure del servizio è più recente.
create temp table schede_cambiate on commit drop as
select a.id
  from arrivo_schede a
  left join monitoraggio_schede m on m.id = a.id
 where m.id is null or a.numero_versione > m.numero_versione;
create temp table elenco_cambiato on commit drop as
select s.versione_record > p.versione_record as cambiato
  from monitoraggio_elenco_figure p
  join arrivo_elenco_figure s on s.id = p.id;

-- Le figure nuove o cambiate prima delle schede che le dichiarano; i nomi e le posizioni unici si controllano al
-- commit, così due figure possono scambiarsi nome o posizione.
with scritte as (
    insert into monitoraggio_figure (:colonne_figure)
    select :colonne_figure from arrivo_figure where (select cambiato from elenco_cambiato)
    on conflict (id) do update
       set nome = excluded.nome, posizione = excluded.posizione, attiva = excluded.attiva
     where (monitoraggio_figure.nome, monitoraggio_figure.posizione, monitoraggio_figure.attiva)
           is distinct from (excluded.nome, excluded.posizione, excluded.attiva)
    returning 1
)
select count(*) as figure_scritte from scritte \gset

with inserite as (
    insert into monitoraggio_schede (:colonne_schede)
    select :colonne_schede
      from arrivo_schede a
     where not exists (select 1 from monitoraggio_schede m where m.id = a.id)
    returning 1
)
select count(*) as schede_inserite from inserite \gset

-- Nella sottoquery le colonne senza prefisso sono quelle di arrivo_schede.
with aggiornate as (
    update monitoraggio_schede m
       set (:colonne_dati_schede) = (select :colonne_dati_schede from arrivo_schede a where a.id = m.id)
     where exists (select 1 from arrivo_schede a where a.id = m.id and a.numero_versione > m.numero_versione)
    returning 1
)
select count(*) as schede_aggiornate from aggiornate \gset

with aggiornate as (
    update monitoraggio_finestre_rettifica m
       set (:colonne_dati_finestre) = (select :colonne_dati_finestre from arrivo_finestre a where a.tipo = m.tipo)
     where exists (select 1 from arrivo_finestre a where a.tipo = m.tipo and a.versione_record > m.versione_record)
    returning 1
)
select count(*) as finestre_aggiornate from aggiornate \gset

-- Le figure dichiarate dalle schede inserite o aggiornate sono quelle del servizio.
delete from monitoraggio_schede_figure v using schede_cambiate c where v.scheda_id = c.id;
with inserite as (
    insert into monitoraggio_schede_figure (:colonne_schede_figure)
    select :colonne_schede_figure
      from arrivo_schede_figure a
     where a.scheda_id in (select id from schede_cambiate)
    returning 1
)
select count(*) as figure_dichiarate from inserite \gset

-- Le figure eliminate nel servizio, dopo le schede: se una scheda di PICUS ne dichiara ancora una, la chiave esterna
-- annulla il ritorno.
with eliminate as (
    delete from monitoraggio_figure m
     where (select cambiato from elenco_cambiato)
       and not exists (select 1 from arrivo_figure a where a.id = m.id)
    returning 1
)
select count(*) as figure_eliminate from eliminate \gset
update monitoraggio_elenco_figure m
   set versione_record = a.versione_record
  from arrivo_elenco_figure a
 where a.id = m.id and a.versione_record > m.versione_record;

-- Avvisi dei passaggi di trimestre (V84). Elaborare gli eventi uno alla volta, in ordine di progressivo, e
-- registrarne uno solo se supera l'ultimo progressivo registrato per il suo trimestre equivale a tenere un evento
-- per progressivo (il primo creato) e soltanto i progressivi oltre l'ultimo già registrato: ognuno di essi, una
-- volta registrato, è superato dal successivo.
with eventi as (
    select distinct on (anno, trimestre, progressivo) tipo, anno, trimestre, progressivo
      from (select tipo, (dati ->> 'anno')::integer as anno, (dati ->> 'trimestre')::integer as trimestre,
                   (dati ->> 'progressivo')::integer as progressivo, creato_il, id
              from arrivo_eventi) e
     order by anno, trimestre, progressivo, creato_il, id
),
ultimi as (
    select anno, trimestre, max(progressivo) as progressivo
      from comunicazioni_avvisi_operativi
     where tipo in ('SCHEDE_TRIMESTRE_COMPLETE', 'SCHEDE_TRIMESTRE_RIAPERTO')
     group by anno, trimestre
),
nuovi as (
    select e.tipo, e.anno, e.trimestre, e.progressivo
      from eventi e
      left join ultimi u on u.anno = e.anno and u.trimestre = e.trimestre
     where e.progressivo > coalesce(u.progressivo, 0)
),
registrati as (
    insert into comunicazioni_avvisi_operativi
        (id, destinatario_id, tipo, registrato_il, anno, trimestre, progressivo)
    select gen_random_uuid(), b.id,
           case n.tipo when 'TrimestreCompletato' then 'SCHEDE_TRIMESTRE_COMPLETE' else 'SCHEDE_TRIMESTRE_RIAPERTO' end,
           now(), n.anno, n.trimestre, n.progressivo
      from nuovi n
     cross join utenze_account b
     where b.ruolo = 'BANCO' and b.stato = 'ATTIVO'
     order by n.anno, n.trimestre, n.progressivo
    on conflict do nothing
    returning anno, trimestre, progressivo
)
select count(*) as avvisi_registrati, count(distinct (anno, trimestre, progressivo)) as passaggi_registrati
  from registrati \gset
select count(*) as eventi_letti from arrivo_eventi \gset

-- Prima del commit: PICUS deve coincidere riga per riga con quello che il servizio ha mandato.
\set VERBOSITY terse
with differenze as (
    (select :colonne_schede from monitoraggio_schede except all select :colonne_schede from arrivo_schede)
    union all
    (select :colonne_schede from arrivo_schede except all select :colonne_schede from monitoraggio_schede)
)
select pg_temp.controlla(count(*) = 0,
           format('Dopo il ritorno %s righe delle schede non coinciderebbero con il servizio', count(*))) as controllo
  from differenze \gset
with differenze as (
    (select :colonne_finestre from monitoraggio_finestre_rettifica
     except all select :colonne_finestre from arrivo_finestre)
    union all
    (select :colonne_finestre from arrivo_finestre
     except all select :colonne_finestre from monitoraggio_finestre_rettifica)
)
select pg_temp.controlla(count(*) = 0,
           format('Dopo il ritorno %s righe delle finestre non coinciderebbero con il servizio', count(*)))
           as controllo
  from differenze \gset
with differenze as (
    (select :colonne_figure from monitoraggio_figure except all select :colonne_figure from arrivo_figure)
    union all
    (select :colonne_figure from arrivo_figure except all select :colonne_figure from monitoraggio_figure)
)
select pg_temp.controlla(count(*) = 0
           and (select versione_record from monitoraggio_elenco_figure)
               = (select versione_record from arrivo_elenco_figure),
           format('Dopo il ritorno %s figure non coinciderebbero con il servizio, o la versione dell''elenco',
               count(*))) as controllo
  from differenze \gset
with differenze as (
    (select :colonne_schede_figure from monitoraggio_schede_figure
     except all select :colonne_schede_figure from arrivo_schede_figure)
    union all
    (select :colonne_schede_figure from arrivo_schede_figure
     except all select :colonne_schede_figure from monitoraggio_schede_figure)
)
select pg_temp.controlla(count(*) = 0,
           format('Dopo il ritorno %s figure dichiarate non coinciderebbero con il servizio', count(*)))
           as controllo
  from differenze \gset
\set VERBOSITY default

commit;
\echo '  schede inserite:' :schede_inserite
\echo '  schede aggiornate (numero_versione più alto nel servizio):' :schede_aggiornate
\echo '  finestre di rettifica aggiornate (versione_record più alta nel servizio):' :finestre_aggiornate
\echo '  figure professionali aggiunte o cambiate:' :figure_scritte
\echo '  figure professionali eliminate:' :figure_eliminate
\echo '  figure dichiarate nelle schede riportate:' :figure_dichiarate
\echo '  eventi del trimestre da consegnare:' :eventi_letti
\echo '  passaggi di trimestre registrati:' :passaggi_registrati
\echo '  avvisi registrati per il Banco:' :avvisi_registrati
SQL
}

echo "Ritorno del monitoraggio dal servizio della rendicontazione a PICUS"
if ! flusso_ritorno | psql_su "$PICUS_DB_URI" --file=- \
    --set=colonne_schede="$COLONNE_SCHEDE" --set=colonne_dati_schede="$COLONNE_DATI_SCHEDE" \
    --set=colonne_finestre="$COLONNE_FINESTRE" --set=colonne_dati_finestre="$COLONNE_DATI_FINESTRE" \
    --set=colonne_figure="$COLONNE_FIGURE" --set=colonne_elenco_figure="$COLONNE_ELENCO_FIGURE" \
    --set=colonne_schede_figure="$COLONNE_SCHEDE_FIGURE"; then
    echo "Ritorno non riuscito: il database di PICUS non è stato modificato." >&2
    exit 1
fi

# Il commit c'è stato: i due database devono coincidere prima di marcare gli eventi come inviati. Se non coincidono
# gli eventi restano da inviare; rilanciando, gli avvisi già registrati non si creano di nuovo.
verifica_dati
if [ "$DATI_DIVERSI" -ne 0 ]; then
    echo "Verifica non superata: i dati di PICUS non coincidono con quelli del servizio." >&2
    echo "Gli eventi dell'outbox non sono stati marcati come inviati." >&2
    exit 1
fi

# Gli identificativi vengono dal servizio stesso e sono uuid: si scrivono così come sono nella query.
marcati=0
if [ -n "$eventi" ]; then
    identificativi=$(printf '%s\n' "$eventi" | cut -f1 | paste -sd, -)
    if ! marcati=$(psql_su "$RENDICONTAZIONE_DB_URI" --tuples-only --no-align <<SQL
with marcati as (
    update outbox set inviato_il = now()
     where id = any ('{$identificativi}'::uuid[]) and inviato_il is null
    returning 1
)
select count(*) from marcati;
SQL
    ); then
        echo "PICUS è aggiornato, ma gli eventi dell'outbox non sono stati marcati come inviati." >&2
        echo "Rilancia lo script: gli avvisi già registrati non vengono creati di nuovo." >&2
        exit 1
    fi
fi
echo "  eventi marcati come inviati nel servizio: $marcati"
echo "Ritorno completato e verificato."
