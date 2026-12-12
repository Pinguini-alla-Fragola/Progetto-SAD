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


class BackupRipristino(unittest.TestCase):
    def setUp(self):
        self.lavoro = Path(tempfile.mkdtemp(prefix="backup-prova-"))
        self.addCleanup(subprocess.run, ["rm", "-rf", str(self.lavoro)], check=False)
        compose = self.lavoro / "compose-finto"
        compose.write_text(COMPOSE_FINTO)
        compose.chmod(compose.stat().st_mode | stat.S_IXUSR)
        # Con FINTO_ISTANTE il backup usa un istante noto, per ripristinare proprio quello del tentativo fallito.
        comandi = self.lavoro / "bin"
        comandi.mkdir()
        data = comandi / "date"
        data.write_text(f'#!/bin/sh\n[ -n "${{FINTO_ISTANTE:-}}" ] && {{ echo "$FINTO_ISTANTE"; exit 0; }}\n'
                        f'exec {shutil.which("date")} "$@"\n')
        data.chmod(data.stat().st_mode | stat.S_IXUSR)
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

    def backup(self, **finto):
        return subprocess.run(["sh", str(BACKUP), str(self.radice_backup)], env={**self.ambiente, **finto},
                              capture_output=True, text=True, check=False)

    def ripristina(self, *argomenti, **finto):
        return subprocess.run(["sh", str(RIPRISTINA), *argomenti], env={**self.ambiente, **finto},
                              capture_output=True, text=True, check=False)

    def istante_riuscito(self):
        esito = self.backup()
        self.assertEqual(esito.returncode, 0, esito.stderr)
        return re.search(r"backup-(\d{8}T\d{6}Z)\.manifest", esito.stdout).group(1)

    def file_salvati(self):
        return sorted(p.name for p in self.cartella.iterdir() if not p.name.startswith("."))

    def ripristinati(self):
        return self.ripristini.read_text().splitlines() if self.ripristini.exists() else []

    def test_backup_completo_con_manifest_scritto_per_ultimo(self):
        istante = self.istante_riuscito()

        manifest = (self.cartella / f"backup-{istante}.manifest").read_text().splitlines()
        voci = {riga.split()[0]: riga.split()[1:] for riga in manifest if not riga.startswith("#")}
        self.assertEqual(voci["formato"], ["1"])
        self.assertEqual(voci["istante"], [istante])
        self.assertEqual(voci["picus"][:2], ["picus", f"picus-picus-{istante}.dump"])
        self.assertRegex(voci["picus"][2], r"^[0-9a-f]{64}$")
        self.assertEqual(voci["rendicontazione"][:2], ["rendicontazione", f"rendicontazione-rendicontazione-{istante}.dump"])
        self.assertEqual(self.file_salvati(), [f"backup-{istante}.manifest", f"picus-picus-{istante}.dump",
                                               f"rendicontazione-rendicontazione-{istante}.dump"])

        esito = self.ripristina(istante, str(self.radice_backup))

        self.assertEqual(esito.returncode, 0, esito.stderr)
        self.assertEqual(self.ripristinati(), ["ripristino DUMP-picus", "ripristino DUMP-rendicontazione"])

    def test_secondo_dump_fallito_nessun_file_e_ripristino_rifiutato(self):
        istante = "20261212T010000Z"
        esito = self.backup(FINTO_DUMP_FALLISCE="rendicontazione", FINTO_ISTANTE=istante)

        self.assertNotEqual(esito.returncode, 0)
        self.assertIn("pg_dump: connessione persa", esito.stderr)
        # Nemmeno il dump di PICUS, già riuscito, compare: l'insieme non è completo.
        self.assertEqual(self.file_salvati(), [])
        self.assertEqual([p.name for p in self.cartella.iterdir() if p.name.startswith(".in-corso")], [])
        rifiuto = self.ripristina(istante, str(self.radice_backup))
        self.assertNotEqual(rifiuto.returncode, 0)
        self.assertIn("Nessun database è stato modificato", rifiuto.stderr)
        self.assertEqual(self.ripristinati(), [])

    def test_dump_di_picus_senza_manifest_rifiutato_anche_con_il_dump_del_servizio(self):
        # Il caso della revisione: il dump di PICUS è rimasto, quello della Rendicontazione no, il manifest manca.
        istante = "20261212T010000Z"
        self.cartella.mkdir(parents=True)
        (self.cartella / f"picus-picus-{istante}.dump").write_text("DUMP-picus")

        senza_opzione = self.ripristina(istante, str(self.radice_backup))
        self.assertNotEqual(senza_opzione.returncode, 0)
        self.assertIn("senza manifest", senza_opzione.stderr)
        self.assertIn("--solo-picus", senza_opzione.stderr)

        (self.cartella / f"rendicontazione-rendicontazione-{istante}.dump").write_text("DUMP-rendicontazione")
        con_opzione = self.ripristina("--solo-picus", istante, str(self.radice_backup))
        self.assertNotEqual(con_opzione.returncode, 0)
        self.assertIn("manca il manifest", con_opzione.stderr)
        self.assertEqual(self.ripristinati(), [])

    def test_solo_picus_esplicito_per_un_backup_precedente_al_servizio(self):
        istante = "20261201T010000Z"
        self.cartella.mkdir(parents=True)
        (self.cartella / f"picus-picus-{istante}.dump").write_text("DUMP-picus")

        esito = self.ripristina("--solo-picus", istante, str(self.radice_backup))

        self.assertEqual(esito.returncode, 0, esito.stderr)
        self.assertEqual(self.ripristinati(), ["ripristino DUMP-picus"])

    def test_solo_picus_rifiutato_se_il_backup_ha_il_manifest(self):
        istante = self.istante_riuscito()

        esito = self.ripristina("--solo-picus", istante, str(self.radice_backup))

        self.assertNotEqual(esito.returncode, 0)
        self.assertEqual(self.ripristinati(), [])

    def test_dump_alterato_o_mancante_rifiutato_prima_di_ripristinare(self):
        istante = self.istante_riuscito()
        dump_servizio = self.cartella / f"rendicontazione-rendicontazione-{istante}.dump"
        dump_servizio.write_text("DUMP-rendicontazione-diverso")

        alterato = self.ripristina(istante, str(self.radice_backup))
        self.assertNotEqual(alterato.returncode, 0)
        self.assertIn("impronta", alterato.stderr)

        dump_servizio.unlink()
        mancante = self.ripristina(istante, str(self.radice_backup))
        self.assertNotEqual(mancante.returncode, 0)
        self.assertIn("incompleto", mancante.stderr)
        self.assertEqual(self.ripristinati(), [])

    def test_servizio_assente_dichiarato_nel_manifest(self):
        esito = self.backup(FINTO_DATABASE="picus")
        self.assertEqual(esito.returncode, 0, esito.stderr)
        istante = re.search(r"backup-(\d{8}T\d{6}Z)\.manifest", esito.stdout).group(1)
        manifest = (self.cartella / f"backup-{istante}.manifest").read_text()
        self.assertIn("rendicontazione rendicontazione assente -", manifest)

        ripristino = self.ripristina(istante, str(self.radice_backup), FINTO_DATABASE="picus")

        self.assertEqual(ripristino.returncode, 0, ripristino.stderr)
        self.assertEqual(self.ripristinati(), ["ripristino DUMP-picus"])

    def test_dump_del_servizio_non_elencato_nel_manifest_rifiutato(self):
        esito = self.backup(FINTO_DATABASE="picus")
        istante = re.search(r"backup-(\d{8}T\d{6}Z)\.manifest", esito.stdout).group(1)
        (self.cartella / f"rendicontazione-rendicontazione-{istante}.dump").write_text("DUMP-rendicontazione")

        ripristino = self.ripristina(istante, str(self.radice_backup))

        self.assertNotEqual(ripristino.returncode, 0)
        self.assertIn("non è elencato nel manifest", ripristino.stderr)
        self.assertEqual(self.ripristinati(), [])

    def test_storico_del_servizio_di_stato_nel_manifest(self):
        esito = self.backup(FINTO_AVVIATI="picus-db picus-stato")
        self.assertEqual(esito.returncode, 0, esito.stderr)
        istante = re.search(r"backup-(\d{8}T\d{6}Z)\.manifest", esito.stdout).group(1)

        self.assertIn(f"storico-stato - storico-stato-{istante} -",
                      (self.cartella / f"backup-{istante}.manifest").read_text())
        self.assertTrue((self.cartella / f"storico-stato-{istante}" / "giorni.json").exists())


if __name__ == "__main__":
    unittest.main()
