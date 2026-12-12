"""Backup e ripristino dei database (scripts/db/backup.sh e ripristina.sh) con un Compose simulato.

Il Compose finto registra le chiamate e produce dump di prova: le prove controllano quando un backup è un insieme
completo, quando il ripristino lo accetta e che un rifiuto arrivi prima di toccare qualsiasi database.
"""

import os
import re
import shutil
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
                *"datname = '"*)
                    nome=$(printf '%s' "$*" | sed -n "s/.*datname = '\([A-Za-z0-9_]*\)'.*/\1/p")
                    case " ${FINTO_DATABASE:-picus rendicontazione} " in *" $nome "*) echo 1 ;; esac ;;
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
# Con FINTO_MKDIR_CORSA il mkdir senza opzioni si comporta come quello dei coreutils in Rust (uutils): controlla che la
# cartella manchi, aspetta i secondi indicati, poi la crea e non segnala l'errore se nel frattempo l'ha creata un altro.
MKDIR_FINTO = """#!/bin/sh
if [ -n "${{FINTO_MKDIR_CORSA:-}}" ] && [ "$#" = 1 ]; then
    if [ -e "$1" ]; then echo "mkdir: $1: esiste già" >&2; exit 1; fi
    sleep "$FINTO_MKDIR_CORSA"
    {mkdir} "$1" 2> /dev/null || [ -d "$1" ]
    exit
fi
exec {mkdir} "$@"
"""
MV_FINTO = """#!/bin/sh
for ultimo; do :; done
case "${{FINTO_MV:-}}:${{ultimo##*/}}" in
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
            "PICUS_RIPRISTINO_CONFERMA": "RIPRISTINA",
        }

    @staticmethod
    def raccogli(processi, termine):
        """Raccoglie i processi entro un termine comune; chi lo supera viene terminato e segnato come scaduto."""
        esiti = []
        for processo in processi:
            esito = {"scaduto": False}
            try:
                uscita, errore = processo.communicate(timeout=max(termine - time.monotonic(), 0.1))
            except subprocess.TimeoutExpired:
                esito["scaduto"] = True
                processo.kill()
                uscita, errore = processo.communicate(timeout=10)
            esiti.append({**esito, "codice": processo.returncode, "uscita": uscita, "errore": errore})
        attivi = [processo.pid for processo in processi if processo.poll() is None]
        if attivi:
            raise AssertionError(f"processi ancora attivi dopo la raccolta: {attivi}")
        return esiti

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

    def test_riserva_dell_istante_regge_un_mkdir_che_ignora_la_corsa(self):
        # Sui runner Ubuntu 26.04 mkdir è quello di uutils: due esecuzioni che lo chiamano insieme riescono entrambe.
        # La riserva deve comunque lasciar passare una sola delle due.
        self.verifica_due_backup_concorrenti(ritardo_secondo=0, limite=60, attese_dump=2400, FINTO_MKDIR_CORSA="0.5")

    def verifica_due_backup_concorrenti(self, ritardo_secondo, limite, attese_dump, **finto):
        istante = "20261212T010000Z"
        barriera = self.lavoro / "barriera"
        barriera.mkdir()
        ambiente = {**self.ambiente, "FINTO_ISTANTE": istante, "FINTO_DUMP_ATTENDE": str(barriera),
                    "FINTO_DUMP_ATTESE_MAX": str(attese_dump), **finto}

        def avvia():
            return subprocess.Popen(["sh", str(BACKUP), str(self.radice_backup)], env=ambiente,
                                    stdout=subprocess.PIPE, stderr=subprocess.PIPE, text=True)

        def marcatori():
            return sorted(p.name.rsplit("-", 1)[0] for p in barriera.iterdir() if p.name != "via")

        inizio = time.monotonic()
        processi = [avvia()]
        try:
            if ritardo_secondo:
                time.sleep(ritardo_secondo)
            processi.append(avvia())
            # Si aspetta che una delle due esca e che l'altra sia ferma nel dump; il limite serve solo a non restare
            # bloccati e il dump finto aspetta più a lungo, quindi la scadenza qui si distingue dalla condizione.
            scadenza = inizio + limite
            raggiunta = False
            while not raggiunta and time.monotonic() < scadenza:
                raggiunta = any(processo.poll() is not None for processo in processi) and bool(marcatori())
                if not raggiunta:
                    time.sleep(0.05)
            osservati = {"condizione": "raggiunta" if raggiunta else f"non raggiunta entro {limite} s",
                         "usciti": [processo.poll() for processo in processi], "marcatori": marcatori()}
        finally:
            (barriera / "via").touch()
            esiti = self.raccogli(processi, termine=time.monotonic() + 60)

        dettagli = f"prima del rilascio: {osservati}; dopo: {esiti}"
        self.assertTrue(raggiunta, dettagli)
        self.assertEqual(sum(codice is not None for codice in osservati["usciti"]), 1,
                         f"una delle due esecuzioni doveva fermarsi subito ({dettagli})")
        self.assertEqual(osservati["marcatori"], ["arrivato-picus"],
                         f"solo chi ha riservato l'istante arriva al dump, e resta fermo nel primo ({dettagli})")
        self.assertTrue(all(esito["scaduto"] is False for esito in esiti), dettagli)
        esiti = [((esito["uscita"], esito["errore"]), esito["codice"]) for esito in esiti]
        codici = sorted(codice for _, codice in esiti)
        self.assertEqual(codici, [0, 1], esiti)
        (uscita_ok, _), _ = next(esito for esito in esiti if esito[1] == 0)
        (_, errore_rifiutata), _ = next(esito for esito in esiti if esito[1] == 1)
        self.assertIn(f"Backup {istante}:", uscita_ok)
        self.assertIn("in corso o si è interrotto", errore_rifiutata)
        self.assertEqual(self.visibili(), [f"backup-{istante}"])
        self.assertEqual(self.nascosti(), [])
        self.assertEqual(self.contenuto(istante),
                         ["manifest", "picus-picus.dump", "rendicontazione-rendicontazione.dump"])
        self.assertEqual(self.ripristina(istante).returncode, 0)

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
