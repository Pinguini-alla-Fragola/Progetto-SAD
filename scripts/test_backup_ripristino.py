"""Backup e ripristino dei database (scripts/db/backup.sh e ripristina.sh) con un Compose simulato.

Il Compose finto registra le chiamate e produce dump di prova: le prove controllano quando un backup è un insieme
completo, quando il ripristino lo accetta e che un rifiuto arrivi prima di toccare qualsiasi database.
"""

import os
import re
import shutil
import signal
import stat
import subprocess
import tempfile
import textwrap
import time
import unittest
from pathlib import Path

RADICE = Path(__file__).resolve().parent.parent
BACKUP = RADICE / "scripts" / "db" / "backup.sh"
RIPRISTINA = RADICE / "scripts" / "db" / "ripristina.sh"

# Simula «docker compose» per quanto serve agli script: configurazione, pg_dump, pg_restore, psql, ps e cp.
COMPOSE_FINTO = textwrap.dedent(
    r"""
    #!/bin/sh
    echo "$*" >> "$FINTO_LOG"
    case "$1" in
        config)
            if [ "$2" = picus-rendicontazione ]; then
                echo "      RENDICONTAZIONE_DB_URL: jdbc:postgresql://picus-db:5432/rendicontazione"
            fi
            exit 0 ;;
        ps)
            printf '%s\n' ${FINTO_AVVIATI:-picus-db}
            exit 0 ;;
        cp)
            mkdir -p "$3" && echo giorni > "$3/giorni.json"
            exit 0 ;;
        exec)
            shift 3 ;;
    esac
    case "$1" in
        sh) printf picus ;;
        pg_dump)
            for argomento in "$@"; do
                case $argomento in --dbname=*) database=${argomento#--dbname=} ;; esac
            done
            # Con FINTO_DUMP_ATTENDE il dump segnala l'arrivo e aspetta il file «via»: un backup resta fermo a metà.
            # L'attesa di sicurezza (FINTO_DUMP_ATTESE_MAX passi da 50 ms) supera quella della prova: se scade, il dump
            # fallisce in modo esplicito invece di lasciar proseguire il backup verso il dump successivo.
            if [ -n "${FINTO_DUMP_ATTENDE:-}" ]; then
                : > "$FINTO_DUMP_ATTENDE/arrivato-$database-$$"
                attese=0
                until [ -e "$FINTO_DUMP_ATTENDE/via" ]; do
                    if [ "$attese" -ge "${FINTO_DUMP_ATTESE_MAX:-2400}" ]; then
                        : > "$FINTO_DUMP_ATTENDE/scaduto-$database-$$"
                        echo "pg_dump finto: «via» non arrivato" >&2
                        exit 1
                    fi
                    sleep 0.05
                    attese=$((attese + 1))
                done
            fi
            if [ "$database" = "${FINTO_DUMP_FALLISCE:-}" ]; then
                printf 'DUMP-%s-parziale' "$database"
                echo "pg_dump: connessione persa" >&2
                exit 1
            fi
            printf 'DUMP-%s' "$database" ;;
        pg_restore)
            contenuto=$(cat)
            case $contenuto in DUMP-*) ;; *) echo "pg_restore: archivio non valido" >&2; exit 1 ;; esac
            case " $* " in *" --list "*) ;; *) echo "ripristino $contenuto" >> "$FINTO_RIPRISTINI" ;; esac ;;
        psql)
            case "$*" in
                *pg_get_userbyid*) echo rendicontazione ;;
                *ON_ERROR_STOP*)
                    [ -z "${FINTO_SQL_FALLISCE:-}" ] || { echo "psql: connessione persa" >&2; exit 3; }
                    { echo "$*"; cat; } >> "$FINTO_SQL" ;;
                *"datname = '"*)
                    nome=$(printf '%s' "$*" | sed -n "s/.*datname = '\([A-Za-z0-9_]*\)'.*/\1/p")
                    case " ${FINTO_DATABASE:-picus rendicontazione} " in *" $nome "*) echo 1 ;; esac ;;
            esac ;;
        rabbitmqctl)
            # Con FINTO_BROKER=fermo ogni comando fallisce; con «non-svuota» si leggono le code ma non si svuotano; con
            # «senza-elenco» fallisce solo la lettura delle code. FINTO_CODA_GUASTA è la sola coda che non si svuota.
            [ "${FINTO_BROKER:-}" != fermo ] || { echo "service picus-broker is not running" >&2; exit 1; }
            case "$*" in
                *list_queues*)
                    [ "${FINTO_BROKER:-}" != senza-elenco ] || exit 1
                    printf '%s\n' ${FINTO_CODE-rendicontazione.utenze picus.rendicontazione altra.coda} ;;
                *purge_queue*)
                    [ "${FINTO_BROKER:-}" != non-svuota ] || exit 1
                    for ultimo; do :; done
                    [ "${FINTO_CODA_GUASTA:-}" != "$ultimo" ] || exit 1 ;;
            esac ;;
    esac
    """
).lstrip()


# Comandi finti messi davanti nel PATH: con FINTO_ISTANTE il backup usa un istante noto; con FINTO_MV il rename che
# pubblica l'insieme (destinazione backup-*) fallisce («errore»), uccide lo script con SIGKILL («kill»), come uno
# spegnimento durante la pubblicazione, senza che la trap di pulizia possa girare, oppure trova la destinazione
# appena creata da altri («occupa»), così il vero mv sposterebbe la cartella di lavoro dentro quella esistente.
DATE_FINTO = """#!/bin/sh
[ -n "${{FINTO_ISTANTE:-}}" ] && {{ echo "$FINTO_ISTANTE"; exit 0; }}
exec {date} "$@"
"""
# Attesa comune dei comandi finti: segnala l'arrivo con il file $1 e aspetta il file $2; se l'attesa di sicurezza
# (FINTO_ATTESE_MAX passi da 50 ms) scade lo dichiara con il file $1-scaduto ed esce con errore.
ATTESA_FINTA = """attendi() {{
    : > "$1"
    attese=0
    until [ -e "$2" ]; do
        if [ "$attese" -ge "${{FINTO_ATTESE_MAX:-2400}}" ]; then
            : > "$1-scaduto"
            echo "comando finto: $2 non arrivato" >&2
            exit 1
        fi
        sleep 0.05
        attese=$((attese + 1))
    done
}}
"""
# Con FINTO_MKDIR_CORSA (una cartella di segnali) il mkdir senza opzioni si comporta come quello dei coreutils in Rust
# (uutils fino alla 0.8.0): controlla che la cartella manchi, segnala mkdir-visto-PID e aspetta mkdir-via, poi la crea
# e non segnala l'errore se nel frattempo l'ha creata un altro. La prova decide così l'ordine dei due backup.
MKDIR_FINTO = """#!/bin/sh
""" + ATTESA_FINTA + """
if [ -n "${{FINTO_MKDIR_CORSA:-}}" ] && [ "$#" = 1 ]; then
    if [ -e "$1" ]; then echo "mkdir: $1: esiste già" >&2; exit 1; fi
    attendi "$FINTO_MKDIR_CORSA/mkdir-visto-$$" "$FINTO_MKDIR_CORSA/mkdir-via"
    {mkdir} "$1" 2> /dev/null || [ -d "$1" ]
    exit
fi
exec {mkdir} "$@"
"""
# Con FINTO_MV=attendi il rename che pubblica segnala mv-visto e aspetta mv-via nella cartella FINTO_MV_SEGNALI.
MV_FINTO = """#!/bin/sh
""" + ATTESA_FINTA + """
for ultimo; do :; done
case "${{FINTO_MV:-}}:${{ultimo##*/}}" in
    attendi:backup-*) attendi "$FINTO_MV_SEGNALI/mv-visto" "$FINTO_MV_SEGNALI/mv-via" ;;
    errore:backup-*) echo "mv: spazio esaurito" >&2; exit 1 ;;
    kill:backup-*) kill -9 "$PPID"; exit 137 ;;
    occupa:backup-*) mkdir -p "$ultimo" && echo "formato 2" > "$ultimo/manifest" ;;
esac
exec {mv} "$@"
"""


class BackupRipristino(unittest.TestCase):
    def setUp(self):
        self.lavoro = Path(tempfile.mkdtemp(prefix="backup-prova-"))
        self.addCleanup(subprocess.run, ["rm", "-rf", str(self.lavoro)], check=False)
        compose = self.lavoro / "compose-finto"
        compose.write_text(COMPOSE_FINTO)
        compose.chmod(compose.stat().st_mode | stat.S_IXUSR)
        comandi = self.lavoro / "bin"
        comandi.mkdir()
        for nome, testo in (("date", DATE_FINTO.format(date=shutil.which("date"))),
                            ("mv", MV_FINTO.format(mv=shutil.which("mv"))),
                            ("mkdir", MKDIR_FINTO.format(mkdir=shutil.which("mkdir")))):
            comando = comandi / nome
            comando.write_text(testo)
            comando.chmod(comando.stat().st_mode | stat.S_IXUSR)
        self.radice_backup = self.lavoro / "backup"
        self.cartella = self.radice_backup / "picus"
        self.ripristini = self.lavoro / "ripristini.log"
        self.ambiente = {
            **os.environ,
            "PATH": f"{comandi}{os.pathsep}{os.environ['PATH']}",
            "PICUS_COMPOSE": str(compose),
            "FINTO_LOG": str(self.lavoro / "chiamate.log"),
            "FINTO_RIPRISTINI": str(self.ripristini),
            "FINTO_SQL": str(self.lavoro / "sql.log"),
            "PICUS_RIPRISTINO_CONFERMA": "RIPRISTINA",
        }

    @staticmethod
    def termina(processo):
        """Termina il processo con tutto il suo gruppo, così nessun discendente tiene aperte le sue pipe."""
        try:
            os.killpg(processo.pid, signal.SIGKILL)
        except (AttributeError, ProcessLookupError, PermissionError):
            processo.kill()

    @classmethod
    def raccogli(cls, processi, termine):
        """Raccoglie i processi entro un termine comune. Chi lo supera viene terminato e segnato come scaduto, con il
        codice reale separato; un timeout non interrompe la raccolta degli altri."""
        esiti = []
        for processo in processi:
            esito = {"scaduto": False, "uscita": None, "errore": None}
            try:
                esito["uscita"], esito["errore"] = processo.communicate(timeout=max(termine - time.monotonic(), 0.1))
            except subprocess.TimeoutExpired:
                esito["scaduto"] = True
                cls.termina(processo)
                try:
                    esito["uscita"], esito["errore"] = processo.communicate(timeout=5)
                except subprocess.TimeoutExpired:
                    # Un discendente fuori dal gruppo tiene ancora le pipe: si chiudono e si aspetta solo il processo.
                    for pipe in (processo.stdout, processo.stderr):
                        if pipe:
                            pipe.close()
                    try:
                        processo.wait(timeout=5)
                    except subprocess.TimeoutExpired:
                        pass
            esito["codice"] = processo.poll()
            esiti.append(esito)
        attivi = [processo.pid for processo in processi if processo.poll() is None]
        if attivi:
            raise AssertionError(f"processi ancora attivi dopo la raccolta: {attivi}; esiti: {esiti}")
        return esiti

    def avvia_backup(self, **finto):
        return subprocess.Popen(["sh", str(BACKUP), str(self.radice_backup)], env={**self.ambiente, **finto},
                                stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True, start_new_session=True)

    @staticmethod
    def aspetta(condizione, limite):
        """Vero se la condizione si verifica entro il limite in secondi, falso se il limite scade."""
        scadenza = time.monotonic() + limite
        while not condizione():
            if time.monotonic() >= scadenza:
                return False
            time.sleep(0.05)
        return True

    @staticmethod
    def marcatori(cartella, prefisso):
        return sorted(p.name.rsplit("-", 1)[0] for p in cartella.iterdir() if p.name.startswith(prefisso))

    def verifica_un_solo_insieme_ripristinabile(self, esiti, istante, dettagli):
        self.assertTrue(all(esito["scaduto"] is False for esito in esiti), dettagli)
        self.assertEqual(sorted(esito["codice"] for esito in esiti), [0, 1], dettagli)
        riuscito = next(esito for esito in esiti if esito["codice"] == 0)
        rifiutato = next(esito for esito in esiti if esito["codice"] == 1)
        self.assertIn(f"Backup {istante}:", riuscito["uscita"])
        self.assertIn("in corso o si è interrotto", rifiutato["errore"])
        self.assertEqual(self.visibili(), [f"backup-{istante}"])
        self.assertEqual(sorted(p.name for p in self.cartella.iterdir() if p.name.startswith(".")), [".gitignore"])
        self.assertEqual(self.contenuto(istante),
                         ["manifest", "picus-picus.dump", "rendicontazione-rendicontazione.dump"])
        ripristino = self.ripristina(istante)
        self.assertEqual(ripristino.returncode, 0, ripristino.stderr)

    def backup(self, **finto):
        return subprocess.run(["sh", str(BACKUP), str(self.radice_backup)], env={**self.ambiente, **finto},
                              capture_output=True, text=True, check=False)

    def ripristina(self, *argomenti, **finto):
        return subprocess.run(["sh", str(RIPRISTINA), *argomenti, str(self.radice_backup)],
                              env={**self.ambiente, **finto}, capture_output=True, text=True, check=False)

    def istante_riuscito(self, **finto):
        esito = self.backup(**finto)
        self.assertEqual(esito.returncode, 0, esito.stderr)
        return re.search(r"^Backup (\d{8}T\d{6}Z):", esito.stdout, re.MULTILINE).group(1)

    def visibili(self):
        return sorted(p.name for p in self.cartella.iterdir() if not p.name.startswith("."))

    def nascosti(self):
        return sorted(p.name for p in self.cartella.iterdir() if p.name.startswith(".in-corso"))

    def contenuto(self, istante):
        """Tutte le voci dell'insieme, nascoste comprese."""
        return sorted(p.name for p in (self.cartella / f"backup-{istante}").iterdir())

    def ripristinati(self):
        return self.ripristini.read_text().splitlines() if self.ripristini.exists() else []

    def chiamate(self, testo):
        return [riga for riga in (self.lavoro / "chiamate.log").read_text().splitlines() if testo in riga]

    def sql(self):
        registro = self.lavoro / "sql.log"
        return registro.read_text() if registro.exists() else ""

    def dump_legacy(self, istante, nome="picus-picus", contenuto="DUMP-picus"):
        self.cartella.mkdir(parents=True, exist_ok=True)
        (self.cartella / f"{nome}-{istante}.dump").write_text(contenuto)

    def assertRifiutato(self, esito, testo):
        self.assertNotEqual(esito.returncode, 0, esito.stdout)
        self.assertIn(testo, esito.stderr)
        self.assertIn("Nessun database è stato modificato", esito.stderr)
        self.assertEqual(self.ripristinati(), [])

    def test_backup_pubblicato_come_una_sola_cartella_con_manifest(self):
        istante = self.istante_riuscito()

        self.assertEqual(self.visibili(), [f"backup-{istante}"])
        self.assertEqual(self.nascosti(), [])
        insieme = self.cartella / f"backup-{istante}"
        self.assertEqual(sorted(p.name for p in insieme.iterdir()),
                         ["manifest", "picus-picus.dump", "rendicontazione-rendicontazione.dump"])
        voci = {riga.split()[0]: riga.split()[1:]
                for riga in (insieme / "manifest").read_text().splitlines() if not riga.startswith("#")}
        self.assertEqual(voci["formato"], ["2"])
        self.assertEqual(voci["istante"], [istante])
        self.assertEqual(voci["picus"][:2], ["picus", "picus-picus.dump"])
        self.assertRegex(voci["picus"][2], r"^[0-9a-f]{64}$")
        self.assertEqual(voci["rendicontazione"][:2], ["rendicontazione", "rendicontazione-rendicontazione.dump"])

        esito = self.ripristina(istante)

        self.assertEqual(esito.returncode, 0, esito.stderr)
        self.assertEqual(self.ripristinati(), ["ripristino DUMP-picus", "ripristino DUMP-rendicontazione"])

    def test_secondo_dump_fallito_nessun_file_e_ripristino_rifiutato(self):
        istante = "20261212T010000Z"
        esito = self.backup(FINTO_DUMP_FALLISCE="rendicontazione", FINTO_ISTANTE=istante)

        self.assertNotEqual(esito.returncode, 0)
        self.assertIn("pg_dump: connessione persa", esito.stderr)
        self.assertEqual(self.visibili(), [])
        self.assertEqual(self.nascosti(), [])
        self.assertRifiutato(self.ripristina(istante), "Nessun backup")
        self.assertRifiutato(self.ripristina("--solo-picus", istante), "Nessun backup")

    def test_rename_di_pubblicazione_fallito_nessun_insieme(self):
        istante = "20261212T010000Z"
        esito = self.backup(FINTO_MV="errore", FINTO_ISTANTE=istante)

        self.assertNotEqual(esito.returncode, 0)
        self.assertEqual(self.visibili(), [])
        self.assertEqual(self.nascosti(), [])
        self.assertRifiutato(self.ripristina("--solo-picus", istante), "Nessun backup")

    def test_interruzione_durante_la_pubblicazione_rifiutata_anche_con_solo_picus(self):
        # Lo scenario della revisione: lo script muore mentre pubblica. Nessun insieme né dump sciolto compare,
        # resta solo la cartella nascosta, che il ripristino riconosce e rifiuta in entrambi i modi.
        istante = "20261212T010000Z"
        esito = self.backup(FINTO_MV="kill", FINTO_ISTANTE=istante)

        self.assertEqual(esito.returncode, -9)
        self.assertEqual(self.visibili(), [])
        self.assertEqual(self.nascosti(), [f".in-corso-{istante}"])
        self.assertRifiutato(self.ripristina(istante), "interrotto prima della pubblicazione")
        self.assertRifiutato(self.ripristina("--solo-picus", istante), "interrotto prima della pubblicazione")

        # La cartella rimasta tiene riservato quell'istante: un altro backup nello stesso secondo non parte.
        ripetuto = self.backup(FINTO_ISTANTE=istante)
        self.assertNotEqual(ripetuto.returncode, 0)
        self.assertIn("in corso o si è interrotto", ripetuto.stderr)
        self.assertEqual(self.visibili(), [])

        # Anche con un dump sciolto di PICUS dello stesso istante accanto, --solo-picus non lo prende.
        self.dump_legacy(istante)
        self.assertRifiutato(self.ripristina("--solo-picus", istante), "interrotto prima della pubblicazione")

    def test_due_backup_concorrenti_nello_stesso_istante_uno_solo_riesce(self):
        # Lo scenario della revisione: due esecuzioni nello stesso secondo. Chi riserva l'istante si ferma nel primo
        # dump; l'altra deve uscire prima di qualsiasi dump, senza aspettare né finire dentro l'insieme del primo.
        self.verifica_due_backup_concorrenti(ritardo_secondo=0, limite=60, attese_dump=2400)

    def test_secondo_backup_in_ritardo_trova_il_primo_ancora_fermo_nel_dump(self):
        # Il secondo parte dopo più della metà del limite (la vecchia attesa del dump finto era metà del limite):
        # il primo deve essere ancora fermo nel primo dump, non arrivato al dump della Rendicontazione.
        self.verifica_due_backup_concorrenti(ritardo_secondo=7, limite=10, attese_dump=400)

    def verifica_due_backup_concorrenti(self, ritardo_secondo, limite, attese_dump):
        istante = "20261212T010000Z"
        barriera = self.lavoro / "barriera"
        barriera.mkdir()
        finto = {"FINTO_ISTANTE": istante, "FINTO_DUMP_ATTENDE": str(barriera),
                 "FINTO_DUMP_ATTESE_MAX": str(attese_dump)}
        inizio = time.monotonic()
        processi = [self.avvia_backup(**finto)]
        try:
            if ritardo_secondo:
                time.sleep(ritardo_secondo)
            processi.append(self.avvia_backup(**finto))
            # Si aspetta che una delle due esca e che l'altra sia ferma nel dump; il limite serve solo a non restare
            # bloccati e il dump finto aspetta più a lungo, quindi la scadenza qui si distingue dalla condizione.
            raggiunta = self.aspetta(lambda: any(processo.poll() is not None for processo in processi)
                                     and bool(self.marcatori(barriera, "arrivato")),
                                     max(inizio + limite - time.monotonic(), 0))
            osservati = {"condizione": "raggiunta" if raggiunta else f"non raggiunta entro {limite} s",
                         "usciti": [processo.poll() for processo in processi],
                         "marcatori": self.marcatori(barriera, "arrivato") + self.marcatori(barriera, "scaduto")}
        finally:
            (barriera / "via").touch()
            esiti = self.raccogli(processi, termine=time.monotonic() + 60)

        dettagli = f"prima del rilascio: {osservati}; dopo: {esiti}"
        self.assertTrue(raggiunta, dettagli)
        self.assertEqual(sum(codice is not None for codice in osservati["usciti"]), 1,
                         f"una delle due esecuzioni doveva fermarsi subito ({dettagli})")
        self.assertEqual(osservati["marcatori"], ["arrivato-picus"],
                         f"solo chi ha riservato l'istante arriva al dump, e resta fermo nel primo ({dettagli})")
        self.verifica_un_solo_insieme_ripristinabile(esiti, istante, dettagli)

    def test_riserva_dell_istante_regge_un_mkdir_che_ignora_la_corsa(self):
        # Sui runner Ubuntu 26.04 mkdir è quello di uutils: due esecuzioni che lo chiamano insieme riescono entrambe.
        # Il primo backup resta dentro mkdir dopo aver visto la cartella assente; il secondo parte un secondo dopo.
        # Senza la riserva entrerebbe anch'esso in mkdir con la cartella ancora assente: con la riserva esce prima.
        istante = "20261212T010000Z"
        segnali = self.lavoro / "segnali"
        dump = self.lavoro / "dump"
        segnali.mkdir()
        dump.mkdir()
        finto = {"FINTO_ISTANTE": istante, "FINTO_MKDIR_CORSA": str(segnali), "FINTO_DUMP_ATTENDE": str(dump)}
        processi = [self.avvia_backup(**finto)]
        osservati = {}
        try:
            osservati["primo in mkdir"] = self.aspetta(lambda: self.marcatori(segnali, "mkdir-visto"), 60)
            time.sleep(1)
            processi.append(self.avvia_backup(**finto))
            osservati["secondo uscito o in mkdir"] = self.aspetta(
                lambda: processi[1].poll() is not None or len(self.marcatori(segnali, "mkdir-visto")) == 2, 60)
            osservati["in mkdir"] = len(self.marcatori(segnali, "mkdir-visto"))
            (segnali / "mkdir-via").touch()
            osservati["primo al dump"] = self.aspetta(
                lambda: len(self.marcatori(dump, "arrivato")) == 2
                or (processi[1].poll() is not None and self.marcatori(dump, "arrivato")), 60)
            osservati["usciti"] = [processo.poll() for processo in processi]
            osservati["marcatori"] = self.marcatori(dump, "arrivato") + self.marcatori(segnali, "mkdir-visto-scaduto")
        finally:
            (segnali / "mkdir-via").touch()
            (dump / "via").touch()
            esiti = self.raccogli(processi, termine=time.monotonic() + 60)

        dettagli = f"prima del rilascio: {osservati}; dopo: {esiti}"
        self.assertTrue(osservati["primo in mkdir"] and osservati["secondo uscito o in mkdir"], dettagli)
        self.assertEqual(osservati["in mkdir"], 1, f"il secondo doveva fermarsi alla riserva ({dettagli})")
        self.assertEqual(osservati["usciti"], [None, 1], dettagli)
        self.assertEqual(osservati["marcatori"], ["arrivato-picus"], dettagli)
        self.verifica_un_solo_insieme_ripristinabile(esiti, istante, dettagli)

    def test_riserva_tenuta_fino_alla_pubblicazione(self):
        # Lo scenario della revisione: B vede la cartella di lavoro assente dentro mkdir e aspetta; A arriva al rename
        # che pubblica e si ferma lì; poi B riprende e infine A pubblica. Chi ha la riserva la tiene fino all'uscita,
        # quindi l'altro esce prima di qualsiasi dump e l'unico insieme pubblicato si ripristina.
        istante = "20261212T010000Z"
        segnali_b = self.lavoro / "segnali-b"
        segnali_a = self.lavoro / "segnali-a"
        dump = self.lavoro / "dump"
        for cartella in (segnali_b, segnali_a, dump):
            cartella.mkdir()
        (dump / "via").touch()
        processi = []
        osservati = {}
        try:
            processi.append(self.avvia_backup(FINTO_ISTANTE=istante, FINTO_MKDIR_CORSA=str(segnali_b),
                                              FINTO_DUMP_ATTENDE=str(dump)))
            osservati["B in mkdir o uscito"] = self.aspetta(
                lambda: processi[0].poll() is not None or self.marcatori(segnali_b, "mkdir-visto"), 60)
            processi.append(self.avvia_backup(FINTO_ISTANTE=istante, FINTO_MV="attendi",
                                              FINTO_MV_SEGNALI=str(segnali_a), FINTO_DUMP_ATTENDE=str(dump)))
            osservati["A al rename o uscito"] = self.aspetta(
                lambda: processi[1].poll() is not None or (segnali_a / "mv-visto").exists(), 60)
            (segnali_b / "mkdir-via").touch()
            osservati["B uscito o al rename"] = self.aspetta(lambda: processi[0].poll() is not None, 60)
            (segnali_a / "mv-via").touch()
            osservati["usciti"] = [processo.poll() for processo in processi]
        finally:
            for segnale in (segnali_b / "mkdir-via", segnali_a / "mv-via"):
                segnale.touch()
            esiti = self.raccogli(processi, termine=time.monotonic() + 60)

        dettagli = f"prima del rilascio: {osservati}; dopo: {esiti}; dump: {self.marcatori(dump, 'arrivato')}"
        self.assertTrue(all(osservati[chiave] for chiave in osservati if chiave != "usciti"), dettagli)
        self.assertEqual(self.marcatori(dump, "arrivato"), ["arrivato-picus", "arrivato-rendicontazione"],
                         f"solo il titolare della riserva arriva ai dump ({dettagli})")
        self.verifica_un_solo_insieme_ripristinabile(esiti, istante, dettagli)

    def test_raccolta_limitata_anche_con_un_figlio_che_tiene_le_pipe(self):
        # Una shell in attesa di un figlio che eredita le pipe e un altro processo vivo: la raccolta resta limitata,
        # entrambi risultano scaduti con il loro codice e a fine raccolta nessuno è ancora attivo.
        processi = [subprocess.Popen(comando, stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True,
                                     start_new_session=True)
                    for comando in (["sh", "-c", "sleep 17 & wait"], ["sleep", "17"])]
        inizio = time.monotonic()
        esiti = self.raccogli(processi, termine=inizio + 0.35)
        self.assertLess(time.monotonic() - inizio, 12, esiti)
        self.assertEqual([esito["scaduto"] for esito in esiti], [True, True], esiti)
        self.assertTrue(all(esito["codice"] is not None and esito["codice"] != 0 for esito in esiti), esiti)

    def test_secondo_backup_dello_stesso_istante_dopo_il_primo_rifiutato(self):
        istante = "20261212T010000Z"
        self.assertEqual(self.istante_riuscito(FINTO_ISTANTE=istante), istante)
        manifest = (self.cartella / f"backup-{istante}" / "manifest").read_text()

        esito = self.backup(FINTO_ISTANTE=istante)

        self.assertNotEqual(esito.returncode, 0)
        self.assertIn("Esiste già un backup", esito.stderr)
        self.assertEqual(self.visibili(), [f"backup-{istante}"])
        self.assertEqual(self.nascosti(), [])
        self.assertEqual(self.contenuto(istante),
                         ["manifest", "picus-picus.dump", "rendicontazione-rendicontazione.dump"])
        self.assertEqual((self.cartella / f"backup-{istante}" / "manifest").read_text(), manifest)

    def test_destinazione_creata_da_altri_durante_la_pubblicazione_non_annida(self):
        # Il vero mv sposterebbe la cartella di lavoro dentro la destinazione esistente: il backup lo riconosce,
        # toglie la cartella annidata e non dichiara riuscito un insieme che non ha pubblicato.
        istante = "20261212T010000Z"
        esito = self.backup(FINTO_MV="occupa", FINTO_ISTANTE=istante)

        self.assertNotEqual(esito.returncode, 0)
        self.assertIn("esisteva già", esito.stderr)
        self.assertNotIn("Backup " + istante + ":", esito.stdout)
        self.assertEqual(self.contenuto(istante), ["manifest"])
        self.assertEqual(self.nascosti(), [])

    def test_insieme_con_voci_non_elencate_rifiutato(self):
        istante = self.istante_riuscito()
        annidata = self.cartella / f"backup-{istante}" / ".in-corso-20261212T010000Z"
        annidata.mkdir()
        (annidata / "manifest").write_text("formato 2\n")
        self.assertRifiutato(self.ripristina(istante), "non è elencato nel manifest")

        shutil.rmtree(annidata)
        (self.cartella / f"backup-{istante}" / "note.txt").write_text("altro")
        self.assertRifiutato(self.ripristina(istante), "non è elencato nel manifest")

    def test_solo_picus_accetta_solo_un_dump_di_prima_della_rendicontazione(self):
        istante = "20261201T010000Z"
        self.dump_legacy(istante)

        senza_opzione = self.ripristina(istante)
        self.assertRifiutato(senza_opzione, "--solo-picus")

        esito = self.ripristina("--solo-picus", istante)
        self.assertEqual(esito.returncode, 0, esito.stderr)
        self.assertEqual(self.ripristinati(), ["ripristino DUMP-picus"])

    def test_ripristino_svuota_le_code_e_fa_ricaricare_la_replica(self):
        istante = self.istante_riuscito()

        esito = self.ripristina(istante)

        self.assertEqual(esito.returncode, 0, esito.stderr)
        self.assertEqual(esito.stderr, "")
        self.assertIn("Riavvia lo stack", esito.stdout)
        self.assertEqual(self.chiamate("purge_queue"), [
            "exec -T picus-broker rabbitmqctl --quiet purge_queue -p picus rendicontazione.utenze",
            "exec -T picus-broker rabbitmqctl --quiet purge_queue -p picus picus.rendicontazione"])
        self.assertIn("--dbname=rendicontazione", self.sql())
        self.assertIn("delete from compilatori", self.sql())
        self.assertIn("delete from fotografia_compilatori", self.sql())
        # Solo dopo che i due database sono stati sostituiti.
        chiamate = self.chiamate("")
        ultimo_ripristino = max(i for i, riga in enumerate(chiamate) if "--single-transaction" in riga)
        self.assertLess(ultimo_ripristino, next(i for i, riga in enumerate(chiamate) if "ON_ERROR_STOP" in riga))
        self.assertLess(ultimo_ripristino, next(i for i, riga in enumerate(chiamate) if "purge_queue" in riga))

    def assertCodeInSospeso(self, esito, in_sospeso):
        """I database sono ripristinati, ma lo script esce con 1, dà i comandi e non invita a riavviare."""
        self.assertEqual(esito.returncode, 1, esito.stderr)
        self.assertNotIn("Riavvia lo stack", esito.stdout + esito.stderr)
        self.assertIn("I database sono stati ripristinati", esito.stderr)
        self.assertIn("Non riavviare", esito.stderr)
        for coda in ("rendicontazione.utenze", "picus.rendicontazione"):
            comando = f"exec -T picus-broker rabbitmqctl purge_queue -p picus {coda}"
            tentativo = f"exec -T picus-broker rabbitmqctl --quiet purge_queue -p picus {coda}"
            # Entrambe le code si provano, anche se la prima non si svuota.
            self.assertIn(tentativo, self.chiamate("purge_queue"))
            if coda in in_sospeso:
                self.assertIn(f"Coda {coda} non svuotata", esito.stderr)
                self.assertIn(comando, esito.stderr)
                self.assertNotIn(f"Coda {coda} svuotata", esito.stdout)
            else:
                self.assertNotIn(coda, esito.stderr)
                self.assertIn(f"Coda {coda} svuotata", esito.stdout)
        self.assertEqual(self.ripristinati(), ["ripristino DUMP-picus", "ripristino DUMP-rendicontazione"])
        self.assertIn("delete from compilatori", self.sql())

    def dimentica_chiamate(self):
        for nome in ("chiamate.log", "sql.log"):
            (self.lavoro / nome).unlink(missing_ok=True)
        self.ripristini.unlink(missing_ok=True)

    def test_ripristino_con_le_code_non_svuotate_e_un_errore(self):
        istante = self.istante_riuscito()
        for guasto in ("fermo", "non-svuota"):
            with self.subTest(guasto):
                self.dimentica_chiamate()
                esito = self.ripristina(istante, FINTO_BROKER=guasto)

                self.assertCodeInSospeso(esito, ("rendicontazione.utenze", "picus.rendicontazione"))

    def test_ripristino_con_una_sola_coda_non_svuotata_e_un_errore(self):
        istante = self.istante_riuscito()
        for guasta in ("rendicontazione.utenze", "picus.rendicontazione"):
            with self.subTest(guasta):
                self.dimentica_chiamate()
                esito = self.ripristina(istante, FINTO_CODA_GUASTA=guasta)

                self.assertCodeInSospeso(esito, (guasta,))

    def test_ripristino_senza_elenco_delle_code_le_prova_entrambe(self):
        istante = self.istante_riuscito()

        # L'elenco non si legge ma le code si svuotano: non resta niente in sospeso.
        riuscito = self.ripristina(istante, FINTO_BROKER="senza-elenco")
        self.assertEqual(riuscito.returncode, 0, riuscito.stderr)
        self.assertEqual(len(self.chiamate("purge_queue")), 2)
        self.assertIn("Riavvia lo stack", riuscito.stdout)

        self.dimentica_chiamate()
        esito = self.ripristina(istante, FINTO_BROKER="senza-elenco", FINTO_CODA_GUASTA="picus.rendicontazione")
        self.assertCodeInSospeso(esito, ("picus.rendicontazione",))

    def test_ripristino_con_un_broker_senza_code_non_avvisa(self):
        istante = self.istante_riuscito()

        esito = self.ripristina(istante, FINTO_CODE="")

        self.assertEqual(esito.returncode, 0, esito.stderr)
        self.assertEqual(esito.stderr, "")
        self.assertIn("Riavvia lo stack", esito.stdout)
        self.assertEqual(self.chiamate("purge_queue"), [])

    def test_replica_non_azzerata_e_un_errore(self):
        istante = self.istante_riuscito()

        esito = self.ripristina(istante, FINTO_SQL_FALLISCE="1")

        self.assertNotEqual(esito.returncode, 0)
        self.assertIn("rilancia il ripristino", esito.stderr)
        self.assertNotIn("Riavvia lo stack", esito.stdout)

    def test_ripristino_del_solo_picus_non_tocca_code_e_replica(self):
        istante = "20261201T010000Z"
        self.dump_legacy(istante)
        legacy = self.ripristina("--solo-picus", istante)
        self.assertEqual(legacy.returncode, 0, legacy.stderr)

        senza_servizio = self.istante_riuscito(FINTO_DATABASE="picus")
        esito = self.ripristina(senza_servizio, FINTO_DATABASE="picus")
        self.assertEqual(esito.returncode, 0, esito.stderr)

        self.assertEqual(self.chiamate("rabbitmqctl"), [])
        self.assertEqual(self.sql(), "")

    def test_solo_picus_rifiuta_un_dump_sciolto_con_altro_dello_stesso_istante(self):
        istante = "20261201T010000Z"
        self.dump_legacy(istante)
        self.dump_legacy(istante, "rendicontazione-rendicontazione", "DUMP-rendicontazione")
        self.assertRifiutato(self.ripristina("--solo-picus", istante), "backup incompleto")

        (self.cartella / f"rendicontazione-rendicontazione-{istante}.dump").unlink()
        (self.cartella / f"backup-{istante}.manifest").write_text("formato 1\n")
        self.assertRifiutato(self.ripristina("--solo-picus", istante), "backup incompleto")

    def test_solo_picus_rifiutato_su_un_insieme(self):
        istante = self.istante_riuscito()

        self.assertRifiutato(self.ripristina("--solo-picus", istante), "senza --solo-picus")

    def test_dump_alterato_o_mancante_rifiutato_prima_di_ripristinare(self):
        istante = self.istante_riuscito()
        dump_servizio = self.cartella / f"backup-{istante}" / "rendicontazione-rendicontazione.dump"
        dump_servizio.write_text("DUMP-rendicontazione-diverso")
        self.assertRifiutato(self.ripristina(istante), "impronta")

        dump_servizio.unlink()
        self.assertRifiutato(self.ripristina(istante), "incompleto")

    def test_dump_non_elencato_o_sciolto_accanto_all_insieme_rifiutato(self):
        istante = self.istante_riuscito(FINTO_DATABASE="picus")
        estraneo = self.cartella / f"backup-{istante}" / "rendicontazione-rendicontazione.dump"
        estraneo.write_text("DUMP-rendicontazione")
        self.assertRifiutato(self.ripristina(istante, FINTO_DATABASE="picus"), "non è elencato nel manifest")

        estraneo.unlink()
        self.dump_legacy(istante)
        self.assertRifiutato(self.ripristina(istante, FINTO_DATABASE="picus"), "con lo stesso istante")

    def test_servizio_assente_dichiarato_nel_manifest(self):
        istante = self.istante_riuscito(FINTO_DATABASE="picus")
        manifest = (self.cartella / f"backup-{istante}" / "manifest").read_text()
        self.assertIn("rendicontazione rendicontazione assente -", manifest)

        ripristino = self.ripristina(istante, FINTO_DATABASE="picus")

        self.assertEqual(ripristino.returncode, 0, ripristino.stderr)
        self.assertEqual(self.ripristinati(), ["ripristino DUMP-picus"])

    def test_storico_del_servizio_di_stato_nell_insieme(self):
        istante = self.istante_riuscito(FINTO_AVVIATI="picus-db picus-stato")
        insieme = self.cartella / f"backup-{istante}"

        self.assertIn("storico-stato - storico-stato -", (insieme / "manifest").read_text())
        self.assertTrue((insieme / "storico-stato" / "giorni.json").exists())


if __name__ == "__main__":
    unittest.main()
