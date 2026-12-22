#!/bin/sh
# Ripristina insieme il database di PICUS e quello della Rendicontazione da un backup di scripts/db/backup.sh.
# Uso, dalla radice del repository, con picus-db avviato e webapp e servizio fermi:
#   docker compose stop picus-webapp picus-rendicontazione
#   scripts/db/ripristina.sh [--solo-picus] ISTANTE [cartella]
# ISTANTE è quello del backup (per esempio 20261212T010000Z); la cartella è quella data a backup.sh (predefinita
# ./backup). I due database tornano allo stesso backup, con i dump fatti a pochi secondi di distanza: ripristinarne uno
# solo lascerebbe schede e avvisi della Rendicontazione disallineati dagli account di PICUS.
# Con la Rendicontazione si svuotano anche le sue code su picus-broker, che descrivono uno stato successivo al backup,
# e la replica degli account, che il servizio ricarica da PICUS al riavvio. Conviene quindi lasciare avviato anche
# picus-broker: se una coda non si svuota i database restano ripristinati, ma lo script dice quali code svuotare a mano
# ed esce con 1. Lo stack si riavvia solo dopo un'uscita con 0: ogni altro codice richiede prima un intervento.
# Un backup è la cartella backup-ISTANTE/ che backup.sh pubblica intera con un solo rename. Prima di toccare il primo
# database si controlla il suo manifest: una riga per PICUS e una per la Rendicontazione, ogni dump elencato presente
# con la stessa impronta SHA-256 e leggibile da pg_restore, nient'altro nella cartella. Se il manifest dichiara assente la
# Rendicontazione (stack senza il suo database) si ripristina solo PICUS.
# --solo-picus vale soltanto per i backup di prima della Rendicontazione, cioè un dump sciolto
# picus-DATABASE-ISTANTE.dump: backup.sh non ne scrive più, quindi un insieme nuovo, intero o interrotto, non può mai
# sembrarne uno. Rifiuta se per lo stesso istante c'è anche altro (insieme, dump della Rendicontazione, manifest).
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

insieme="$cartella/backup-$istante"
dump_servizio=
database_servizio=

# Un insieme ancora nella cartella nascosta (backup in corso, o interrotto prima del rename) non è un backup. La
# cartella porta l'istante nel nome; il manifest lo dichiara anche in quelle dei backup precedenti a questa regola.
for in_corso in "$cartella"/.in-corso-*; do
    [ -e "$in_corso" ] || continue
    if [ "${in_corso##*/}" = ".in-corso-$istante" ] \
        || { [ -f "$in_corso/manifest" ] && grep -qx "istante $istante" "$in_corso/manifest"; }; then
        rifiuta "Il backup $istante è in corso o si è interrotto prima della pubblicazione ($in_corso): non è completo e non si ripristina."
    fi
done

if [ -d "$insieme" ]; then
    [ -z "$solo_picus" ] || rifiuta "Il backup $istante è un insieme di backup.sh: si ripristina per intero, senza --solo-picus."
    manifest="$insieme/manifest"
    [ -f "$manifest" ] || rifiuta "Backup $istante senza manifest in $insieme: non è un insieme di backup.sh."
    [ "$(awk '$1 == "formato" { print $2 }' "$manifest")" = 2 ] \
        || rifiuta "Manifest $manifest: formato non riconosciuto."
    [ "$(awk '$1 == "istante" { print $2 }' "$manifest")" = "$istante" ] \
        || rifiuta "Manifest $manifest: l'istante non è $istante."
    for componente in picus rendicontazione; do
        [ "$(awk -v c="$componente" '$1 == c' "$manifest" | wc -l)" -eq 1 ] \
            || rifiuta "Manifest $manifest: serve una sola riga $componente."
    done
    campo() {
        awk -v c="$1" -v n="$2" '$1 == c { print $n }' "$manifest"
    }
    attesi=
    # Ogni dump elencato deve esistere con il nome atteso e la stessa impronta registrata dal backup.
    for componente in picus rendicontazione; do
        nome=$(campo "$componente" 2)
        file=$(campo "$componente" 3)
        nome_valido "$nome" || rifiuta "Manifest $manifest: nome del database non valido per $componente."
        if [ "$componente" = rendicontazione ] && [ "$file" = assente ]; then
            continue
        fi
        [ "$file" = "$componente-$nome.dump" ] || rifiuta "Manifest $manifest: file inatteso «$file» per $componente."
        [ -f "$insieme/$file" ] || rifiuta "Backup $istante incompleto: manca $insieme/$file, elencato nel manifest."
        [ "$(impronta "$insieme/$file")" = "$(campo "$componente" 4)" ] \
            || rifiuta "Backup $istante non valido: $insieme/$file non corrisponde all'impronta del manifest."
        attesi="$attesi $file"
        if [ "$componente" = picus ]; then
            database=$nome
            dump_picus="$insieme/$file"
        else
            database_servizio=$nome
            dump_servizio="$insieme/$file"
        fi
    done
    # Nell'insieme c'è solo ciò che il manifest elenca, file nascosti compresi: un dump in più o una cartella annidata
    # (per esempio un secondo backup finito dentro questo) lo renderebbero ambiguo.
    [ "$(campo storico-stato 3)" != storico-stato ] || attesi="$attesi storico-stato"
    for percorso in "$insieme"/* "$insieme"/.[!.]* "$insieme"/..?*; do
        [ -e "$percorso" ] || continue
        case " manifest $attesi " in
            *" ${percorso##*/} "*) ;;
            *) rifiuta "Backup $istante non coerente: $percorso non è elencato nel manifest." ;;
        esac
    done
    # Un dump sciolto con lo stesso istante accanto all'insieme renderebbe ambiguo che cosa si ripristina.
    for percorso in "$cartella"/*-"$istante".dump; do
        [ ! -e "$percorso" ] || rifiuta "Accanto all'insieme $insieme c'è anche $percorso con lo stesso istante: toglilo e riprova."
    done
else
    # Backup di prima della Rendicontazione: un solo dump sciolto di PICUS e niente altro con lo stesso istante.
    for percorso in "$cartella/backup-$istante.manifest" "$cartella"/rendicontazione-*-"$istante".dump; do
        [ ! -e "$percorso" ] \
            || rifiuta "Per l'istante $istante c'è $percorso senza un insieme backup-$istante/: backup incompleto, non si ripristina."
    done
    dump_picus=
    for percorso in "$cartella"/picus-*-"$istante".dump; do
        [ -e "$percorso" ] || continue
        [ -z "$dump_picus" ] || rifiuta "Più dump di PICUS per l'istante $istante in $cartella."
        dump_picus=$percorso
    done
    [ -n "$dump_picus" ] || rifiuta "Nessun backup per l'istante $istante in $cartella."
    if [ -z "$solo_picus" ]; then
        rifiuta "Per l'istante $istante c'è solo il dump sciolto $dump_picus, il formato dei backup di prima della Rendicontazione. Per ripristinare il solo database di PICUS rilancia con --solo-picus."
    fi
    database=${dump_picus##*/picus-}
    database=${database%-"$istante".dump}
    nome_valido "$database" || rifiuta "Nome del database non valido nel file $dump_picus."
    echo "Backup di prima della Rendicontazione, --solo-picus: si ripristina solo il database $database di PICUS."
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

    # La replica degli account scarta gli eventi con una sequenza non maggiore della propria, e quella di PICUS è
    # tornata indietro: si svuota, così al riavvio il servizio la ricarica intera da PICUS. In un backup preso prima
    # delle migrazioni del servizio le tabelle possono mancare.
    $compose exec -T picus-db psql -Xq --username=picus --dbname="$database_servizio" --set=ON_ERROR_STOP=1 <<'SQL' \
        || { echo "Replica degli account non svuotata: rilancia il ripristino prima di riavviare lo stack." >&2; exit 1; }
do $$
begin
    if to_regclass('public.compilatori') is not null then
        delete from compilatori;
    end if;
    if to_regclass('public.fotografia_compilatori') is not null then
        delete from fotografia_compilatori;
    end if;
end
$$;
SQL

    # Un messaggio rimasto in coda porterebbe nei database ripristinati dati successivi al backup. Una coda che il
    # broker non ha ancora (volume nuovo) non è da svuotare.
    code=$($compose exec -T picus-broker rabbitmqctl --quiet list_queues -p picus name) || code=sconosciute
    in_sospeso=
    for coda in rendicontazione.utenze picus.rendicontazione; do
        if [ "$code" != sconosciute ] && ! printf '%s\n' "$code" | grep -qxF "$coda"; then
            continue
        fi
        if $compose exec -T picus-broker rabbitmqctl --quiet purge_queue -p picus "$coda"; then
            echo "Coda $coda svuotata."
        else
            in_sospeso="$in_sospeso $coda"
            echo "Coda $coda non svuotata: prima di riavviare lo stack avvia solo picus-broker ed esegui" \
                "$compose exec -T picus-broker rabbitmqctl purge_queue -p picus $coda" >&2
        fi
    done
    if [ -n "$in_sospeso" ]; then
        echo "I database sono stati ripristinati, ma restano code da svuotare:$in_sospeso. Non riavviare webapp e" \
            "servizio prima di averlo fatto: riceverebbero eventi successivi al backup." >&2
        exit 1
    fi
fi
echo "Riavvia lo stack: docker compose up -d"
