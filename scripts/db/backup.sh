#!/bin/sh
# Backup di PICUS: dump del database PostgreSQL di PICUS e di quello della Rendicontazione (se esiste) e, se il
# servizio di stato è avviato, copia del suo storico. Ogni backup è una cartella backup-ISTANTE/ con i dump, lo
# storico e il manifest, che elenca i database con l'impronta SHA-256 di ogni dump (o dichiara assente quello della
# Rendicontazione). La cartella si prepara accanto con il nome nascosto .in-corso-ISTANTE, che riserva l'istante a un
# solo backup, e si pubblica con un solo rename: o compare completa o non compare. I dump sciolti
# picus-DATABASE-ISTANTE.dump sono solo quelli dei backup di prima.
# Uso, dalla radice del repository e con lo stack avviato (COMPOSE_FILE indica gli override usati):
#   scripts/db/backup.sh [cartella]
# I backup vanno nella sottocartella privata picus/ della cartella indicata (predefinita ./backup), così una
# cartella condivisa con altri servizi resta com'è. Nessuna password passa da qui: pg_dump gira nel container.
# PICUS_COMPOSE è il comando Compose dello stack (predefinito «docker compose»; sul VPS demo /opt/picus-demo/compose).
# PICUS_BACKUP_GIORNI (predefinito 14) è per quanti giorni restano i backup nella cartella; 0 li conserva tutti.
# Procedura di ripristino: docs/altro/esercizio-e-privacy.md, «Backup e ripristino».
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

insieme="backup-$istante"

# Tutto si prepara in una cartella nascosta accanto a quella finale, quindi sullo stesso file system: se un passo
# fallisce o lo script si interrompe, nella cartella dei backup non compare nessun insieme. Due backup nello stesso
# secondo non lavorano mai insieme: l'istante lo riserva il file .riserva-ISTANTE, creato dalla shell con noclobber
# (O_EXCL), quindi da uno solo. Non basta mkdir: quello dei coreutils in Rust (uutils, predefinito da Ubuntu 26.04)
# riesce anche quando un altro crea la stessa cartella nello stesso momento. La riserva sta fuori dalla cartella che
# si pubblica e la toglie solo chi la tiene, all'uscita: copre dump, pubblicazione e pulizia. Chi non la ottiene si
# ferma qui, prima di qualsiasi dump, senza toccare nulla dell'altro.
riserva="$cartella/.riserva-$istante"
temporaneo="$cartella/.in-corso-$istante"
if ! (set -C; : > "$riserva") 2> /dev/null; then
    if [ -e "$riserva" ]; then
        echo "Un altro backup con l'istante $istante è in corso o si è interrotto ($riserva): riprova tra un secondo." >&2
    else
        echo "Backup non riuscito: non riesco a creare $riserva." >&2
    fi
    exit 1
fi
trap 'rm -f "$riserva"' EXIT
trap 'exit 130' INT
trap 'exit 143' TERM HUP
# Una cartella di lavoro con lo stesso istante può essere solo il resto di un backup interrotto prima della riserva.
if [ -e "$temporaneo" ] || ! mkdir "$temporaneo" 2> /dev/null; then
    if [ -e "$temporaneo" ]; then
        echo "Un altro backup con l'istante $istante è in corso o si è interrotto ($temporaneo): riprova tra un secondo." >&2
    else
        echo "Backup non riuscito: non riesco a creare $temporaneo." >&2
    fi
    exit 1
fi
trap 'rm -rf "$temporaneo"; rm -f "$riserva"' EXIT

# Con l'istante riservato basta un controllo: la cartella di lavoro di un backup sparisce solo con il rename che lo
# pubblica (o con la pulizia di un errore), quindi un insieme con lo stesso istante, se c'è, è già visibile.
if [ -e "$cartella/$insieme" ]; then
    echo "Esiste già un backup con l'istante $istante: riprova tra un secondo." >&2
    exit 1
fi

impronta() {
    if command -v sha256sum > /dev/null 2>&1; then
        sha256sum "$1"
    else
        shasum -a 256 "$1"
    fi | cut -d ' ' -f 1
}

# Un dump che pg_restore non sa elencare non vale come backup.
salva() {
    $compose exec -T picus-db pg_dump --format=custom --username=picus --dbname="$1" > "$temporaneo/$2"
    $compose exec -T picus-db pg_restore --list < "$temporaneo/$2" > /dev/null
}

dump="picus-$database.dump"
salva "$database" "$dump"
voce_picus="picus $database $dump $(impronta "$temporaneo/$dump")"

# Database della Rendicontazione: il nome viene dall'URL JDBC del servizio nella configurazione effettiva, altrimenti
# è quello predefinito. Un cluster che non lo ha ancora (servizio mai avviato) non è un errore: il manifest lo
# dichiara assente, così il ripristino sa che il backup contiene solo PICUS.
servizio=$($compose config picus-rendicontazione 2>/dev/null || true)
database_servizio=$(printf '%s\n' "$servizio" \
    | sed -n 's|^ *RENDICONTAZIONE_DB_URL: *jdbc:postgresql://[^/]*/\([A-Za-z0-9_]*\).*|\1|p' | head -n 1)
database_servizio=${database_servizio:-rendicontazione}
esiste=$($compose exec -T picus-db psql -XAt --username=picus --dbname=postgres \
    -c "select 1 from pg_database where datname = '$database_servizio'")
dump_servizio=
if [ "$esiste" = 1 ]; then
    dump_servizio="rendicontazione-$database_servizio.dump"
    salva "$database_servizio" "$dump_servizio"
    voce_servizio="rendicontazione $database_servizio $dump_servizio $(impronta "$temporaneo/$dump_servizio")"
else
    voce_servizio="rendicontazione $database_servizio assente -"
fi

# Senza l'elenco dei servizi non si sa se lo storico andava copiato: il backup non è completo.
if ! avviati=$($compose ps --services --status running); then
    echo "Backup non riuscito: Compose non ha elencato i servizi avviati. Nessun file salvato." >&2
    exit 1
fi
storico=
if printf '%s\n' "$avviati" | grep -qx picus-stato; then
    storico="storico-stato"
    $compose cp picus-stato:/var/lib/picus-stato "$temporaneo/$storico"
    # docker cp conserva i permessi del container: si tolgono quelli di gruppo e degli altri.
    chmod -R go-rwx "$temporaneo/$storico"
fi

# Il manifest completa l'insieme, poi un solo rename lo pubblica: chi trova backup-ISTANTE/ lo trova intero.
{
    echo "# Backup di PICUS scritto da scripts/db/backup.sh: componente, database, file, SHA-256."
    echo "formato 2"
    echo "istante $istante"
    echo "$voce_picus"
    echo "$voce_servizio"
    [ -z "$storico" ] || echo "storico-stato - $storico -"
} > "$temporaneo/manifest"
mv "$temporaneo" "$cartella/$insieme"
# Da qui la cartella di lavoro è l'insieme pubblicato: la pulizia non deve più toccare .in-corso-ISTANTE, mentre la
# riserva resta fino all'uscita.
trap 'rm -f "$riserva"' EXIT
# Se la destinazione fosse comparsa per altre vie (non da un backup, che passa per la riserva), mv avrebbe messo la
# cartella di lavoro dentro quella cartella invece di pubblicarla: si toglie e il backup non vale.
annidata="$cartella/$insieme/${temporaneo##*/}"
if [ -e "$annidata" ]; then
    rm -rf "$annidata"
    echo "Backup non riuscito: $cartella/$insieme esisteva già, creato da altro. Nessun insieme pubblicato." >&2
    exit 1
fi

echo "Backup $istante: $cartella/$insieme"
echo "Database $database: $dump"
if [ -n "$dump_servizio" ]; then
    echo "Database $database_servizio della Rendicontazione: $dump_servizio"
else
    echo "Database $database_servizio della Rendicontazione assente: nessun dump, dichiarato nel manifest."
fi
[ -z "$storico" ] || echo "Storico del servizio di stato: $storico"

# Resti di un backup interrotto in modo brusco (kill -9, spegnimento).
find "$cartella" -maxdepth 1 \( -name '.in-corso-*' -o -name '.riserva-*' \) -mtime +0 -exec rm -rf {} +

if [ "$giorni" -gt 0 ]; then
    find "$cartella" -maxdepth 1 \( -name 'picus-*.dump' -o -name 'rendicontazione-*.dump' \
        -o -name 'storico-stato-*' -o -name 'backup-*' \) -mtime "+$giorni" -exec rm -rf {} +
fi
