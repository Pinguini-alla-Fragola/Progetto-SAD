# Parti comuni di copia-dati.sh e riporta-dati.sh, che includono questo file con «source»: non si esegue da solo.
# I due script spostano le schede del monitoraggio trimestrale, le finestre di rettifica e le figure professionali tra
# il database di PICUS (monitoraggio_schede da V71, monitoraggio_finestre_rettifica da V79, monitoraggio_figure,
# monitoraggio_elenco_figure e monitoraggio_schede_figure da V89) e quello del servizio della rendicontazione (schede,
# finestre_rettifica, figure, elenco_figure e schede_figure, con le stesse colonne). I dati passano da un psql
# all'altro con \copy, senza file intermedi e senza dblink o postgres_fdw.

# Le colonne si elencano sempre, nello stesso ordine sui due database: l'ordine fisico delle tabelle non conta.
# Ogni elenco resta su una sola riga, perché \copy legge il comando fino a fine riga.
COLONNE_DATI_SCHEDE='autore_id, tipo, anno, trimestre, inviata_il, numero_versione, rettificata_il, '\
'nome, cognome, codice_fiscale, luogo_nascita, data_nascita, tipologia_contratto, livello, costo_orario, ore, '\
'nuclei_incontrati, nuclei_servizi_pubblici, nuclei_servizi_privati, donne, uomini, '\
'eta_minori, eta_18_29, eta_30_64, eta_da_65, disabilita, paesi_terzi, stranieri_minoranze, senza_dimora'
COLONNE_SCHEDE="id, $COLONNE_DATI_SCHEDE"
COLONNE_DATI_FINESTRE='correzioni_abilitate, scadenza_correzioni, versione_record'
COLONNE_FINESTRE="tipo, $COLONNE_DATI_FINESTRE"
# nome_confronto si calcola dal nome in ogni database: non si copia.
COLONNE_FIGURE='id, nome, posizione, attiva'
COLONNE_ELENCO_FIGURE='id, versione_record'
COLONNE_SCHEDE_FIGURE='scheda_id, figura_id, ore'

# Ogni sessione usa lo stesso fuso, lo stesso formato delle date e la stessa codifica: il testo che passa da un
# database all'altro, e quello su cui si calcolano le impronte, non dipende dalla configurazione dei server.
PREAMBOLO="set timezone = 'UTC'; set datestyle = 'ISO, YMD'; set client_encoding = 'UTF8';"

# Il primo argomento è l'URI libpq; gli altri vanno a psql. Al primo errore psql si ferma con un codice diverso da 0.
psql_su() {
    local uri=$1
    shift
    psql --no-psqlrc --quiet --set=ON_ERROR_STOP=1 --dbname="$uri" "$@"
}

# Scrive su stdout, nel formato testo di COPY, il risultato di una query su una sola riga.
esporta() {
    local uri=$1 query=$2
    psql_su "$uri" <<SQL
$PREAMBOLO
\copy ($query) to stdout
SQL
}

# Senza --scritture-sospese lo script non parte: chi lo lancia conferma di aver sospeso le scritture del
# monitoraggio. Le funzioni uso() e, se ha opzioni sue, opzione_dello_script() sono dello script che include questo
# file: opzione_dello_script riceve un argomento e restituisce 1 se non lo conosce.
leggi_argomenti() {
    local sospese=no
    while [ $# -gt 0 ]; do
        case $1 in
            --scritture-sospese) sospese=si ;;
            -h | --help)
                uso
                exit 0
                ;;
            *)
                if ! declare -F opzione_dello_script > /dev/null || ! opzione_dello_script "$1"; then
                    echo "Argomento sconosciuto: $1" >&2
                    uso >&2
                    exit 2
                fi
                ;;
        esac
        shift
    done
    if [ "$sospese" != si ]; then
        echo "Rifiutato: manca --scritture-sospese. Sospendi prima le scritture del monitoraggio in PICUS." >&2
        echo >&2
        uso >&2
        exit 2
    fi
}

# L'URI non si stampa mai: può contenere la password.
controlla_connessione() {
    local uri=$1 nome=$2
    if ! psql_su "$uri" --tuples-only --command='select 1' > /dev/null; then
        echo "Connessione al database $nome non riuscita." >&2
        exit 1
    fi
}

controlla_ambiente() {
    if ! command -v psql > /dev/null 2>&1; then
        echo "psql non trovato: installa il client di PostgreSQL." >&2
        exit 1
    fi
    if [ -z "${PICUS_DB_URI:-}" ] || [ -z "${RENDICONTAZIONE_DB_URI:-}" ]; then
        echo "Imposta PICUS_DB_URI e RENDICONTAZIONE_DB_URI con gli URI libpq dei due database." >&2
        exit 2
    fi
    controlla_connessione "$PICUS_DB_URI" "di PICUS"
    controlla_connessione "$RENDICONTAZIONE_DB_URI" "del servizio della rendicontazione"
}

# Stampa «righe md5»: il numero di righe e l'md5 del testo di ogni riga, una per riga, nell'ordine della chiave.
impronta() {
    local uri=$1 tabella=$2 colonne=$3 ordine=$4
    psql_su "$uri" --tuples-only --no-align <<SQL
$PREAMBOLO
select count(*) || ' ' || md5(coalesce(string_agg(r::text, E'\n' order by $ordine), ''))
  from (select $colonne from $tabella) r;
SQL
}

# Confronta una tabella di PICUS con quella del servizio; se differiscono stampa i due valori e imposta DATI_DIVERSI.
confronta_tabella() {
    local tabella_picus=$1 tabella_servizio=$2 colonne=$3 ordine=$4
    local picus servizio
    picus=$(impronta "$PICUS_DB_URI" "$tabella_picus" "$colonne" "$ordine") || exit 1
    servizio=$(impronta "$RENDICONTAZIONE_DB_URI" "$tabella_servizio" "$colonne" "$ordine") || exit 1
    if [ "$picus" = "$servizio" ]; then
        printf '  %-54s uguali: %s righe, md5 %s\n' "$tabella_picus = $tabella_servizio" \
            "${picus%% *}" "${picus#* }"
    else
        printf '  %-54s DIVERSE\n      PICUS:    %s righe, md5 %s\n      servizio: %s righe, md5 %s\n' \
            "$tabella_picus = $tabella_servizio" "${picus%% *}" "${picus#* }" "${servizio%% *}" "${servizio#* }"
        DATI_DIVERSI=1
    fi
}

# Le finestre si ordinano con la collation C, così l'ordine non dipende da quella dei due database.
verifica_dati() {
    DATI_DIVERSI=0
    echo "Verifica (numero di righe e md5 delle righe in ordine di chiave primaria):"
    confronta_tabella monitoraggio_schede schede "$COLONNE_SCHEDE" 'r.id'
    confronta_tabella monitoraggio_finestre_rettifica finestre_rettifica "$COLONNE_FINESTRE" 'r.tipo collate "C"'
    confronta_tabella monitoraggio_figure figure "$COLONNE_FIGURE" 'r.id'
    confronta_tabella monitoraggio_elenco_figure elenco_figure "$COLONNE_ELENCO_FIGURE" 'r.id'
    confronta_tabella monitoraggio_schede_figure schede_figure "$COLONNE_SCHEDE_FIGURE" 'r.scheda_id, r.figura_id'
}
