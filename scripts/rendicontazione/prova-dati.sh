#!/usr/bin/env bash
# Prova ripetibile di copia-dati.sh e riporta-dati.sh. Avvia un PostgreSQL 17 usa e getta in Docker, crea i
# database picus e rendicontazione, applica a picus le migrazioni di PICUS (le cartelle che Flyway usa con
# PostgreSQL, in ordine di versione) e a rendicontazione quelle del servizio, carica i dati di prova e controlla
# copia, figure professionali, completezza dei trimestri, attesa della verifica, ritorno, conflitti, avvisi del
# trimestre e ripetibilità.
# Il servizio non gira: la sua verifica si simula. Il container si elimina alla fine, anche se la prova fallisce.
# Uso, da qualsiasi cartella: scripts/rendicontazione/prova-dati.sh
# PROVA_POSTGRES_IMMAGINE indica un'altra immagine di PostgreSQL (predefinita postgres:17).
set -euo pipefail

cartella=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
radice=$(cd "$cartella/../.." && pwd)
prova="$cartella/prova"
immagine=${PROVA_POSTGRES_IMMAGINE:-postgres:17}
contenitore="picus-prova-rendicontazione-$$"

for comando in docker psql; do
    if ! command -v "$comando" > /dev/null 2>&1; then
        echo "$comando non trovato: serve alla prova." >&2
        exit 1
    fi
done

pulisci() {
    docker rm --force "$contenitore" > /dev/null 2>&1 || true
}
trap pulisci EXIT
trap 'exit 130' INT
trap 'exit 143' TERM HUP

passo() {
    printf '\n==> %s\n' "$1"
}

ok() {
    printf '  ok: %s\n' "$1"
}

fallita() {
    printf '\nProva fallita: %s\n' "$1" >&2
    exit 1
}

# Esegue psql sul database indicato (picus, rendicontazione o postgres) e ne scarta l'output.
sql() {
    psql --no-psqlrc --quiet --set=ON_ERROR_STOP=1 --dbname="$base/$1" "${@:2}" > /dev/null
}

valore() {
    psql --no-psqlrc --quiet --set=ON_ERROR_STOP=1 --tuples-only --no-align --dbname="$base/$1" --command="$2"
}

# Uso: atteso descrizione database query valore
atteso() {
    local ottenuto
    ottenuto=$(valore "$2" "$3")
    if [ "$ottenuto" != "$4" ]; then
        fallita "$1: atteso «$4», ottenuto «$ottenuto»"
    fi
    ok "$1"
}

# Tutte le colonne, in ordine di chiave: un confronto che non usa gli elenchi di colonne degli script.
contenuto() {
    psql --no-psqlrc --quiet --set=ON_ERROR_STOP=1 --dbname="$base/$1" \
        --command="\\copy (select * from $2 order by $3) to stdout"
}

stessi_dati() {
    local picus servizio
    picus=$(contenuto picus monitoraggio_schede id)
    servizio=$(contenuto rendicontazione schede id)
    [ "$picus" = "$servizio" ] || fallita "$1: le schede non coincidono"
    picus=$(contenuto picus monitoraggio_finestre_rettifica tipo)
    servizio=$(contenuto rendicontazione finestre_rettifica tipo)
    [ "$picus" = "$servizio" ] || fallita "$1: le finestre di rettifica non coincidono"
    picus=$(contenuto picus monitoraggio_figure id && contenuto picus monitoraggio_elenco_figure id)
    servizio=$(contenuto rendicontazione figure id && contenuto rendicontazione elenco_figure id)
    [ "$picus" = "$servizio" ] || fallita "$1: le figure professionali non coincidono"
    picus=$(contenuto picus monitoraggio_schede_figure 'scheda_id, figura_id')
    servizio=$(contenuto rendicontazione schede_figure 'scheda_id, figura_id')
    [ "$picus" = "$servizio" ] || fallita "$1: le figure dichiarate nelle schede non coincidono"
    ok "$1"
}

conta_avvisi_trimestre() {
    valore picus "select count(*) from comunicazioni_avvisi_operativi
                   where tipo in ('SCHEDE_TRIMESTRE_COMPLETE', 'SCHEDE_TRIMESTRE_RIAPERTO')"
}

passo "Avvio di $immagine nel container $contenitore"
docker run --detach --rm --name "$contenitore" --env POSTGRES_PASSWORD=prova \
    --publish 127.0.0.1::5432 "$immagine" > /dev/null
porta=$(docker port "$contenitore" 5432/tcp | head -n 1)
porta=${porta##*:}
base="postgresql://postgres:prova@127.0.0.1:$porta"
export PICUS_DB_URI="$base/picus"
export RENDICONTAZIONE_DB_URI="$base/rendicontazione"
# L'immagine inizializza il database con un server raggiungibile solo dal socket locale: la porta risponde quando
# parte il server definitivo.
pronto=no
for _ in $(seq 1 60); do
    if psql --no-psqlrc --quiet --dbname="$base/postgres" --command='select 1' > /dev/null 2>&1; then
        pronto=si
        break
    fi
    sleep 1
done
[ "$pronto" = si ] || fallita "PostgreSQL non risponde dopo 60 secondi"
ok "PostgreSQL $(valore postgres 'show server_version') sulla porta $porta"

passo "Database, migrazioni e dati di prova"
sql postgres --command='create database picus' --command='create database rendicontazione'
# Applica al database $1 i file V*__*.sql delle cartelle indicate, in ordine di versione come fa Flyway: V22_1 è la
# versione 22.1, dopo V22 e prima di V23.
migra() {
    local database=$1 file versione
    shift
    mapfile -t migrazioni < <(
        for cartella_migrazioni in "$@"; do
            for file in "$cartella_migrazioni"/V*__*.sql; do
                [ -e "$file" ] || continue
                versione=${file##*/V}
                versione=${versione%%__*}
                printf '%s\t%s\n' "${versione//_/.}" "$file"
            done
        done | sort -t "$(printf '\t')" -k1,1V | cut -f2-
    )
    [ "${#migrazioni[@]}" -gt 0 ] || fallita "nessuna migrazione trovata per $database"
    for file in "${migrazioni[@]}"; do
        PGOPTIONS='-c client_min_messages=warning' sql "$database" --single-transaction --file="$file" ||
            fallita "migrazione ${file##*/} non applicata a $database"
    done
    ok "${#migrazioni[@]} migrazioni applicate a $database, da ${migrazioni[0]##*/} a ${migrazioni[-1]##*/}"
}

# PICUS: Flyway legge db/migration e db/{vendor} (application.yml); db/demo serve solo al profilo demo. Il servizio
# ha solo db/migration.
migra picus "$radice/src/main/resources/db/migration" "$radice/src/main/resources/db/postgresql"
migra rendicontazione "$radice/rendicontazione/src/main/resources/db/migration"
sql picus --single-transaction --file="$prova/dati-monolite.sql"
ok "dati di prova caricati in picus"

passo "Senza --scritture-sospese gli script non partono"
for script in copia-dati.sh riporta-dati.sh; do
    if uscita=$("$cartella/$script" 2>&1); then
        fallita "$script è partito senza --scritture-sospese"
    fi
    case $uscita in
        *'manca --scritture-sospese'*) ok "$script rifiutato" ;;
        *) fallita "$script non ha spiegato il rifiuto: $uscita" ;;
    esac
done
atteso "il servizio è ancora vuoto" rendicontazione 'select count(*) from schede' 0
atteso "PICUS ha ancora le sue 6 schede" picus 'select count(*) from monitoraggio_schede' 6

passo "Copia da PICUS al servizio"
# Il servizio non gira: niente attesa della sua verifica, provata più avanti.
"$cartella/copia-dati.sh" --scritture-sospese --attesa-verifica=0 || fallita "copia-dati.sh non è riuscito"
stessi_dati "schede, finestre e figure uguali sui due database"
atteso "6 schede nel servizio" rendicontazione 'select count(*) from schede' 6
atteso "figure del Banco copiate, con la revisione e la figura spenta" rendicontazione \
    "select format('%s %s %s', count(*), count(*) filter (where not attiva),
        (select versione_record from elenco_figure)) from figure" '4 1 2'
atteso "due figure nella scheda di Anna del terzo trimestre" rendicontazione \
    "select string_agg(format('%s %s', f.nome, v.ore), ', ' order by f.posizione) from schede_figure v
       join figure f on f.id = v.figura_id where v.scheda_id = '20000000-0000-4000-8000-000000000002'" \
    "Assistente sociale 100.50, Educatrice d'àmbito 30.00"
atteso "scheda rettificata copiata con versione e data" rendicontazione \
    "select format('%s %s', numero_versione, rettificata_il is not null) from schede
      where id = '20000000-0000-4000-8000-000000000002'" '2 t'
atteso "finestra degli operatori copiata" rendicontazione \
    "select format('%s %s', correzioni_abilitate, versione_record) from finestre_rettifica where tipo = 'OPERATORE'" \
    't 3'
# Terzo trimestre: annunciato completo (progressivo 1), Anna e Nicolò attivi e entrambi hanno inviato. Secondo
# trimestre: mai annunciato, ha inviato Anna e Ciro (ora revocato), manca Nicolò: lo rivaluta il servizio.
completezza_di() {
    valore rendicontazione "select format('%s %s %s %s %s', stato, attesi, ricevuti, progressivo,
        verificato_il is not null) from completezza_trimestri where anno = $1 and trimestre = $2"
}
[ "$(completezza_di 2026 3)" = 'COMPLETO 2 2 1 t' ] ||
    fallita "terzo trimestre: atteso «COMPLETO 2 2 1 t», ottenuto «$(completezza_di 2026 3)»"
ok "completezza del terzo trimestre confermata: il completamento è già annunciato da PICUS"
[ "$(completezza_di 2026 2)" = 'IN_ATTESA_DI_VERIFICA 3 2 0 f' ] ||
    fallita "secondo trimestre: atteso «IN_ATTESA_DI_VERIFICA 3 2 0 f», ottenuto «$(completezza_di 2026 2)»"
ok "completezza del secondo trimestre in attesa della verifica del servizio, con il progressivo di PICUS"
atteso "una riga per ogni trimestre con schede o avvisi" rendicontazione \
    'select count(*) from completezza_trimestri' 2

passo "Seconda copia: stesso risultato"
completezza_servizio() {
    contenuto rendicontazione \
        '(select anno, trimestre, stato, attesi, ricevuti, progressivo from completezza_trimestri) c' 'anno, trimestre'
}
prima=$(contenuto rendicontazione schede id && contenuto rendicontazione finestre_rettifica tipo &&
    contenuto rendicontazione figure id && contenuto rendicontazione schede_figure 'scheda_id, figura_id' &&
    completezza_servizio)
"$cartella/copia-dati.sh" --scritture-sospese --attesa-verifica=0 ||
    fallita "la seconda esecuzione di copia-dati.sh non è riuscita"
dopo=$(contenuto rendicontazione schede id && contenuto rendicontazione finestre_rettifica tipo &&
    contenuto rendicontazione figure id && contenuto rendicontazione schede_figure 'scheda_id, figura_id' &&
    completezza_servizio)
[ "$prima" = "$dopo" ] || fallita "la seconda copia ha cambiato i dati del servizio"
ok "il servizio è identico a prima della seconda copia"

passo "La copia aspetta la verifica del servizio"
if uscita=$("$cartella/copia-dati.sh" --scritture-sospese --attesa-verifica=2 2>&1); then
    fallita "copia-dati.sh è riuscito con un trimestre ancora in attesa di verifica"
fi
case $uscita in
    *'Dopo 2 secondi i trimestri in attesa della verifica del servizio sono ancora 1'*'Non riattivare le scritture'*)
        ok "senza la verifica del servizio la copia termina con errore" ;;
    *) fallita "copia-dati.sh non ha spiegato l'attesa: $uscita" ;;
esac
# Lancia copia-dati.sh in sottofondo e, quando la copia ha lasciato il secondo trimestre da verificare, esegue sul
# servizio l'SQL indicato al posto del lavoro periodico. L'uscita dello script finisce in $uscita_copia; restituisce
# il suo codice di uscita.
uscita_copia=$(mktemp)
copia_con_lavoro_periodico() {
    local copia
    "$cartella/copia-dati.sh" --scritture-sospese --attesa-verifica=60 > "$uscita_copia" 2>&1 &
    copia=$!
    for _ in $(seq 1 60); do
        grep -q 'trimestri da verificare dal servizio: 1' "$uscita_copia" && break
        sleep 1
    done
    grep -q 'trimestri da verificare dal servizio: 1' "$uscita_copia" || fallita "la copia non è arrivata all'attesa"
    sql rendicontazione --single-transaction --command="$1"
    wait "$copia"
}

# Come il lavoro periodico: il secondo trimestre, mai annunciato, risulta completo e il servizio annuncia il
# passaggio 1 nella stessa transazione.
copia_con_lavoro_periodico "update completezza_trimestri set stato = 'COMPLETO', progressivo = 1, verificato_il = now()
        where anno = 2026 and trimestre = 2;
    insert into outbox (id, tipo, chiave, dati, creato_il, tentativi) values
        ('41000000-0000-4000-8000-000000000001', 'TrimestreCompletato', '2026-2',
         '{\"anno\": 2026, \"trimestre\": 2, \"attesi\": 2, \"ricevuti\": 2, \"progressivo\": 1}', now(), 0)" ||
    fallita "copia-dati.sh non è riuscito dopo la verifica: $(cat "$uscita_copia")"
case $(cat "$uscita_copia") in
    *'Nessun trimestre in attesa della verifica del servizio'*'trimestri con il progressivo di PICUS: 1'*'trimestri avanzati dal servizio con i passaggi annunciati: 1'*'2026/2: progressivo 0 in PICUS, 1 nel servizio'*'Copia completata e verificata.'*)
        ok "il passaggio annunciato dopo il commit non è una differenza: la copia termina senza errori" ;;
    *) fallita "copia-dati.sh non ha accettato l'avanzamento annunciato: $(cat "$uscita_copia")" ;;
esac
sql rendicontazione --command="delete from outbox where id = '41000000-0000-4000-8000-000000000001'"

# Lo stesso avanzamento senza il passaggio nell'outbox non viene dal lavoro periodico: è un errore.
if copia_con_lavoro_periodico "update completezza_trimestri set stato = 'COMPLETO', progressivo = 1,
        verificato_il = now() where anno = 2026 and trimestre = 2"; then
    fallita "copia-dati.sh è riuscito con un progressivo avanzato senza passaggi annunciati"
fi
case $(cat "$uscita_copia") in
    *'Progressivi del servizio non spiegati da PICUS e dall'"'"'outbox: 2026/2, progressivo 1 nel servizio, 0 in PICUS, passaggi annunciati 0'*)
        ok "un progressivo avanzato senza passaggi annunciati fa terminare la copia con errore" ;;
    *) fallita "copia-dati.sh non ha segnalato l'avanzamento senza passaggi: $(cat "$uscita_copia")" ;;
esac
rm -f "$uscita_copia"

passo "Un errore di importazione annulla la copia"
# Un trigger altera il progressivo importato del terzo trimestre: il controllo prima del commit lo trova.
sql rendicontazione --single-transaction --file=- <<'SQL'
create function importazione_errata() returns trigger language plpgsql as $f$
begin
    new.progressivo := new.progressivo + 1;
    return new;
end
$f$;
create trigger importazione_errata before insert on completezza_trimestri
    for each row when (new.anno = 2026 and new.trimestre = 3) execute function importazione_errata();
SQL
istantanea_servizio() {
    contenuto rendicontazione schede id && contenuto rendicontazione finestre_rettifica tipo &&
        contenuto rendicontazione completezza_trimestri 'anno, trimestre'
}
prima=$(istantanea_servizio)
if uscita=$("$cartella/copia-dati.sh" --scritture-sospese --attesa-verifica=0 2>&1); then
    fallita "copia-dati.sh è riuscito con un progressivo importato diverso da PICUS"
fi
case $uscita in
    *'Completezza importata diversa da quella letta in PICUS: 2026/3 progressivo 2 importato; 2026/3 progressivo 1 letto in PICUS'*'Copia non riuscita: il database del servizio non è stato modificato.'*)
        ok "copia annullata con il trimestre diverso nel messaggio" ;;
    *) fallita "copia-dati.sh non ha segnalato l'importazione errata: $uscita" ;;
esac
dopo=$(istantanea_servizio)
[ "$prima" = "$dopo" ] || fallita "la copia annullata ha cambiato il servizio"
ok "servizio identico a prima della copia annullata"
sql rendicontazione --command="drop trigger importazione_errata on completezza_trimestri;
    drop function importazione_errata()"

passo "Attività nel servizio: scheda nuova, rettifiche, figura nuova, finestra ed eventi dell'outbox"
sql rendicontazione --single-transaction --file="$prova/attivita-servizio.sql"
avvisi_prima=$(conta_avvisi_trimestre)
ok "attività registrata; avvisi del trimestre in PICUS: $avvisi_prima"

passo "Una scheda con autore sconosciuto a PICUS ferma il ritorno"
sql rendicontazione --single-transaction --file=- <<'SQL'
create temp table estranea as select * from schede where id = '20000000-0000-4000-8000-000000000005';
update estranea set id = '20000000-0000-4000-8000-000000000099', autore_id = '10000000-0000-4000-8000-000000000099';
insert into schede select * from estranea;
SQL
if uscita=$("$cartella/riporta-dati.sh" --scritture-sospese 2>&1); then
    fallita "riporta-dati.sh è riuscito con una scheda di autore sconosciuto"
fi
case $uscita in
    *'autore che non è un account di PICUS'*'10000000-0000-4000-8000-000000000099'*)
        ok "riporta-dati.sh si è fermato con l'autore sconosciuto nel messaggio" ;;
    *) fallita "riporta-dati.sh non ha spiegato l'errore: $uscita" ;;
esac
atteso "PICUS ha ancora 6 schede" picus 'select count(*) from monitoraggio_schede' 6
atteso "PICUS non ha avvisi nuovi" picus \
    "select count(*) from comunicazioni_avvisi_operativi
      where tipo in ('SCHEDE_TRIMESTRE_COMPLETE', 'SCHEDE_TRIMESTRE_RIAPERTO')" "$avvisi_prima"
atteso "i tre eventi restano da inviare" rendicontazione 'select count(*) from outbox where inviato_il is null' 3
sql rendicontazione --command="delete from schede where id = '20000000-0000-4000-8000-000000000099'"

passo "Una scheda con la stessa versione ma contenuto diverso ferma il ritorno prima di scrivere"
istantanea_ritorno() {
    contenuto picus monitoraggio_schede id &&
        contenuto picus monitoraggio_finestre_rettifica tipo &&
        contenuto picus monitoraggio_figure id &&
        contenuto picus monitoraggio_elenco_figure id &&
        contenuto picus monitoraggio_schede_figure 'scheda_id, figura_id' &&
        contenuto picus comunicazioni_avvisi_operativi id &&
        contenuto rendicontazione outbox id
}
sql rendicontazione --command="update schede set ore = 99.00
    where id = '20000000-0000-4000-8000-000000000001' and numero_versione = 1"
prima=$(istantanea_ritorno)
if uscita=$("$cartella/riporta-dati.sh" --scritture-sospese 2>&1); then
    fallita "riporta-dati.sh è riuscito con una scheda in conflitto a pari versione"
fi
case $uscita in
    *'Schede in conflitto'*'20000000-0000-4000-8000-000000000001, stessa versione, contenuto diverso'*)
        ok "riporta-dati.sh si è fermato con la scheda in conflitto nel messaggio" ;;
    *) fallita "riporta-dati.sh non ha spiegato il conflitto: $uscita" ;;
esac
dopo=$(istantanea_ritorno)
[ "$prima" = "$dopo" ] || fallita "il ritorno fallito ha cambiato PICUS o l'outbox"
ok "PICUS (schede, finestre, figure, avvisi) e outbox identici a prima"
atteso "i tre eventi restano da inviare" rendicontazione 'select count(*) from outbox where inviato_il is null' 3
sql rendicontazione --command="update schede set ore = 120.00 where id = '20000000-0000-4000-8000-000000000001'"

passo "Una finestra più recente in PICUS ferma il ritorno prima di scrivere"
sql picus --command="update monitoraggio_finestre_rettifica set versione_record = 9 where tipo = 'OPERATORE'"
prima=$(istantanea_ritorno)
if uscita=$("$cartella/riporta-dati.sh" --scritture-sospese 2>&1); then
    fallita "riporta-dati.sh è riuscito con una finestra più recente in PICUS"
fi
case $uscita in
    *'Finestre di rettifica in conflitto'*'OPERATORE, versione più recente in PICUS'*)
        ok "riporta-dati.sh si è fermato con la finestra in conflitto nel messaggio" ;;
    *) fallita "riporta-dati.sh non ha spiegato il conflitto: $uscita" ;;
esac
dopo=$(istantanea_ritorno)
[ "$prima" = "$dopo" ] || fallita "il ritorno fallito ha cambiato PICUS o l'outbox"
ok "PICUS e outbox identici a prima"
sql picus --command="update monitoraggio_finestre_rettifica set versione_record = 3 where tipo = 'OPERATORE'"

passo "Le figure dichiarate fanno parte della scheda: una differenza a pari versione ferma il ritorno"
sql rendicontazione --command="update schede_figure set ore = 99.00
    where scheda_id = '20000000-0000-4000-8000-000000000001'"
prima=$(istantanea_ritorno)
if uscita=$("$cartella/riporta-dati.sh" --scritture-sospese 2>&1); then
    fallita "riporta-dati.sh è riuscito con le figure di una scheda in conflitto a pari versione"
fi
case $uscita in
    *'Schede in conflitto'*'20000000-0000-4000-8000-000000000001, stessa versione, contenuto diverso'*)
        ok "riporta-dati.sh si è fermato con la scheda in conflitto nel messaggio" ;;
    *) fallita "riporta-dati.sh non ha spiegato il conflitto sulle figure: $uscita" ;;
esac
dopo=$(istantanea_ritorno)
[ "$prima" = "$dopo" ] || fallita "il ritorno fallito ha cambiato PICUS o l'outbox"
ok "PICUS e outbox identici a prima"
sql rendicontazione --command="update schede_figure set ore = 120.00
    where scheda_id = '20000000-0000-4000-8000-000000000001'"

passo "Un elenco delle figure più recente in PICUS ferma il ritorno prima di scrivere"
sql picus --command="update monitoraggio_elenco_figure set versione_record = 9"
prima=$(istantanea_ritorno)
if uscita=$("$cartella/riporta-dati.sh" --scritture-sospese 2>&1); then
    fallita "riporta-dati.sh è riuscito con un elenco delle figure più recente in PICUS"
fi
case $uscita in
    *'Figure professionali in conflitto fra PICUS e il servizio: versione 9 in PICUS, 3 nel servizio'*)
        ok "riporta-dati.sh si è fermato con le versioni dell'elenco nel messaggio" ;;
    *) fallita "riporta-dati.sh non ha spiegato il conflitto sulle figure: $uscita" ;;
esac
dopo=$(istantanea_ritorno)
[ "$prima" = "$dopo" ] || fallita "il ritorno fallito ha cambiato PICUS o l'outbox"
ok "PICUS e outbox identici a prima"
sql picus --command="update monitoraggio_elenco_figure set versione_record = 2"

passo "Ritorno dal servizio a PICUS"
"$cartella/riporta-dati.sh" --scritture-sospese || fallita "riporta-dati.sh non è riuscito"
stessi_dati "schede, finestre e figure uguali sui due database"
atteso "scheda nuova riportata: 7 schede in PICUS" picus 'select count(*) from monitoraggio_schede' 7
atteso "figura nuova del servizio riportata, con la revisione" picus \
    "select format('%s %s', string_agg(nome, ', ' order by posizione),
        (select versione_record from monitoraggio_elenco_figure)) from monitoraggio_figure where posizione >= 4" \
    "Educatrice d'àmbito, Pedagogista 3"
atteso "figure della rettifica di Nicolò riportate" picus \
    "select string_agg(format('%s %s', f.nome, v.ore), ', ' order by f.posizione) from monitoraggio_schede_figure v
       join monitoraggio_figure f on f.id = v.figura_id where v.scheda_id = '20000000-0000-4000-8000-000000000003'" \
    'Psicologo 40.25, Pedagogista 8.00'
atteso "rettifica riportata" picus \
    "select format('%s %s', numero_versione, nuclei_incontrati) from monitoraggio_schede
      where id = '20000000-0000-4000-8000-000000000006'" '2 9'
atteso "finestra delle OPT riportata" picus \
    "select format('%s %s', correzioni_abilitate, versione_record) from monitoraggio_finestre_rettifica
      where tipo = 'OPT'" 't 2'
atteso "un solo avviso nuovo" picus \
    "select count(*) from comunicazioni_avvisi_operativi
      where tipo in ('SCHEDE_TRIMESTRE_COMPLETE', 'SCHEDE_TRIMESTRE_RIAPERTO')" "$((avvisi_prima + 1))"
atteso "avviso di riapertura (progressivo 2) per l'account del Banco" picus \
    "select string_agg(format('%s %s %s', tipo, destinatario_id, letta_il is null), ', ')
       from comunicazioni_avvisi_operativi where anno = 2026 and trimestre = 3 and progressivo = 2" \
    'SCHEDE_TRIMESTRE_RIAPERTO 10000000-0000-4000-8000-000000000001 t'
atteso "progressivo 1 non registrato di nuovo" picus \
    "select count(*) from comunicazioni_avvisi_operativi where anno = 2026 and trimestre = 3 and progressivo = 1" 1
atteso "evento già inviato ignorato: nessun avviso del secondo trimestre" picus \
    "select count(*) from comunicazioni_avvisi_operativi where anno = 2026 and trimestre = 2" 0
atteso "eventi del trimestre marcati come inviati" rendicontazione \
    'select count(*) from outbox where inviato_il is null' 0
atteso "evento già inviato non toccato" rendicontazione \
    "select inviato_il = '2026-07-15 08:00:05+02' from outbox where id = '40000000-0000-4000-8000-000000000001'" t

passo "Secondo ritorno: nessun cambiamento"
prima=$(istantanea_ritorno)
uscita=$("$cartella/riporta-dati.sh" --scritture-sospese) ||
    fallita "la seconda esecuzione di riporta-dati.sh non è riuscita"
printf '%s\n' "$uscita"
dopo=$(istantanea_ritorno)
[ "$prima" = "$dopo" ] || fallita "il secondo ritorno ha cambiato PICUS o l'outbox"
case $uscita in
    *'avvisi registrati per il Banco: 0'*) ok "nessun avviso nuovo, PICUS e outbox identici a prima" ;;
    *) fallita "il secondo ritorno ha registrato avvisi" ;;
esac

passo "Di nuovo al servizio dopo il ritorno"
# PICUS ha ora la riapertura del terzo trimestre (progressivo 2) con il trimestre di nuovo completo, e la scheda del
# quarto trimestre registrata dal servizio: nessuno dei due ha un completamento annunciato.
uscita=$("$cartella/copia-dati.sh" --scritture-sospese --attesa-verifica=0) ||
    fallita "la copia dopo il ritorno non è riuscita"
case $uscita in
    *'trimestri da verificare dal servizio: 3'*) ok "tre trimestri da verificare dal servizio" ;;
    *) fallita "copia-dati.sh non ha contato i trimestri da verificare: $uscita" ;;
esac
[ "$(completezza_di 2026 3)" = 'IN_ATTESA_DI_VERIFICA 2 2 2 f' ] ||
    fallita "terzo trimestre: atteso «IN_ATTESA_DI_VERIFICA 2 2 2 f», ottenuto «$(completezza_di 2026 3)»"
ok "terzo trimestre completo ma con la riapertura come ultimo passaggio: da verificare, progressivo 2"
[ "$(completezza_di 2026 4)" = 'IN_ATTESA_DI_VERIFICA 2 1 0 f' ] ||
    fallita "quarto trimestre: atteso «IN_ATTESA_DI_VERIFICA 2 1 0 f», ottenuto «$(completezza_di 2026 4)»"
ok "quarto trimestre da verificare, senza passaggi"

printf '\nProva superata\n'
