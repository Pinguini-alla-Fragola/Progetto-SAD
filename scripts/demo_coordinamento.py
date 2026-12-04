"""Avvia PICUS e prepara il database dedicato alla demo di coordinamento."""

import argparse
from contextlib import closing
import csv
from http.client import HTTPConnection, HTTPException
from io import StringIO
import json
from pathlib import Path
import subprocess
import sys
from time import monotonic, sleep


RADICE = Path(__file__).resolve().parents[1]
PROGETTO = "picus-demo-coordinamento"
# Il file principale è lo stack di esercizio: gli account di prova arrivano dall'override del profilo demo.
COMPOSE = ("docker", "compose", "-f", "docker-compose.yml", "-f", "docker-compose.demo.yml", "-p", PROGETTO)
MAILPIT = ("-f", "docker-compose.mailpit.yml", "--profile", "mailpit")
PSQL = ("exec", "-T", "picus-db", "psql", "-X", "-U", "picus", "-d", "picus", "-v", "ON_ERROR_STOP=1")
FOTO_OPT = ("verdure.jpg", "lettura.jpg", "pianta.jpg", "maglia.jpg", "bicicletta.jpg")


def compose(*argomenti, mailpit=False, **opzioni):
    configurazione = COMPOSE + MAILPIT if mailpit else COMPOSE
    return subprocess.run([*configurazione, *argomenti], cwd=RADICE, check=True, **opzioni)


def login_disponibile():
    with closing(HTTPConnection("127.0.0.1", 8080, timeout=2)) as connessione:
        try:
            connessione.request("GET", "/login")
            return connessione.getresponse().status == 200
        except (OSError, HTTPException):
            return False


def attendi_demo():
    scadenza = monotonic() + 90
    while monotonic() < scadenza:
        if login_disponibile():
            # Il profilo demo crea gli account in una transazione dopo l'avvio HTTP.
            esito = compose(
                *PSQL, "-At", "-c",
                "select exists (select 1 from utenze_account where email = 'banco@picus.test' and ruolo = 'BANCO')",
                stdout=subprocess.PIPE, text=True, timeout=10,
            )
            if esito.stdout.strip() == "t":
                return
        sleep(2)
    raise TimeoutError("PICUS non è pronto. Controlla i log del progetto della demo.")


def sedi_comune(strade, municipio):
    """Sceglie fino a 12 strade distinte, privilegiando quelle urbane vicine al municipio."""
    candidati = []
    for tratto in strade["features"]:
        nome = tratto["properties"].get("n", "").strip()
        if not nome or len(nome) > 160:
            continue
        geometria = tratto["geometry"]
        linee = [geometria["coordinates"]] if geometria["type"] == "LineString" else geometria["coordinates"]
        punti = (
            ((a[0] + b[0]) / 2, (a[1] + b[1]) / 2)
            for linea in linee
            for a, b in zip(linea, linea[1:])
        )
        distanza, lon, lat = min(
            ((lon - municipio[0]) ** 2 + (lat - municipio[1]) ** 2, lon, lat)
            for lon, lat in punti
        )
        candidati.append((tratto["properties"]["c"] != "u", distanza, nome, lat, lon))

    sedi = {}
    for _, _, nome, lat, lon in sorted(candidati):
        sedi.setdefault(nome, (nome, lat, lon))
        if len(sedi) == 12:
            break
    return sedi.values()


def sql_profili_opt(cartella_fixture):
    dati = RADICE / "src/main/resources/static/dati"
    municipi = json.loads((dati / "municipi-campania.json").read_text(encoding="utf-8"))["municipi"]
    ingresso = StringIO()
    scrivi = csv.writer(ingresso, lineterminator="\n")
    ingresso.write("create temporary table demo_strade (istat text, slot integer, indirizzo text, "
                   "latitudine double precision, longitudine double precision);\n"
                   "copy demo_strade from stdin csv;\n")
    for istat, municipio in sorted(municipi.items()):
        strade = json.loads((dati / "strade" / f"{istat}.json").read_text(encoding="utf-8"))
        scrivi.writerows((istat, slot, *sede) for slot, sede in enumerate(sedi_comune(strade, municipio), 1))
    ingresso.write("\\.\ncreate temporary table demo_foto (numero integer, contenuto bytea);\n"
                   "copy demo_foto from stdin csv;\n")
    for numero, nome in enumerate(FOTO_OPT, 1):
        contenuto = (cartella_fixture / "foto-opt" / nome).read_bytes()
        scrivi.writerow((numero, "\\x" + contenuto.hex()))
    ingresso.write("\\.\n")
    return ingresso.getvalue().encode("utf-8") + (cartella_fixture / "demo-profili-opt.sql").read_bytes()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mailpit", action="store_true", help="Avvia anche la casella email locale.")
    parser.add_argument(
        "--dati-fittizi", action="store_true", help="Carica una simulazione di utilizzo PICUS in Campania."
    )
    opzioni = parser.parse_args()
    cartella_fixture = RADICE / "scripts/db"
    try:
        sql = (cartella_fixture / "demo-coordinamento.sql").read_bytes()
        sql_simulazione = (cartella_fixture / "demo-opt-mappa.sql").read_bytes() if opzioni.dati_fittizi else None
        sql_profili = sql_profili_opt(cartella_fixture) if opzioni.dati_fittizi else None
    except OSError as errore:
        print(f"Impossibile leggere i dati della demo: {errore}", file=sys.stderr)
        return 1

    try:
        compose("up", "--build", "--detach", mailpit=opzioni.mailpit)
        print("Attendo l'avvio di PICUS e degli account demo...", flush=True)
        attendi_demo()
        compose(*PSQL, input=sql, timeout=30)
        if sql_simulazione is not None:
            print("Carico la simulazione Campania con OPT, richieste, avvisi e monitoraggio...", flush=True)
            compose(*PSQL, input=sql_simulazione, timeout=120)
            compose(*PSQL, input=sql_profili, timeout=30)
    except FileNotFoundError:
        print("Docker non trovato. Installa e avvia Docker con Docker Compose.", file=sys.stderr)
        return 1
    except (subprocess.SubprocessError, TimeoutError) as errore:
        print(f"Preparazione della demo interrotta: {errore}", file=sys.stderr)
        configurazione = COMPOSE + MAILPIT if opzioni.mailpit else COMPOSE
        print(f"Log: {' '.join(configurazione)} logs picus-webapp", file=sys.stderr)
        return 1

    print("Demo pronta su http://localhost:8080")
    if opzioni.mailpit:
        print("Casella email locale su http://localhost:8025")
    return 0


if __name__ == "__main__":
    sys.exit(main())
