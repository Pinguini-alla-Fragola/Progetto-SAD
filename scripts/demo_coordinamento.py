"""Avvia PICUS in locale e, in modalità demo, carica i dati di prova."""

import argparse
from dataclasses import dataclass, replace
import csv
from functools import partial
from http.client import HTTPConnection, HTTPException
from io import StringIO
import json
import re
import subprocess
import sys
from time import monotonic, sleep


import doctor
import terminale
from doctor import ConfigurazioneCompose, RADICE


PSQL = ("exec", "-T", "picus-db", "psql", "-X", "-U", "picus", "-d", "picus", "-v", "ON_ERROR_STOP=1")
FOTO_OPT = ("verdure.jpg", "lettura.jpg", "pianta.jpg", "maglia.jpg", "bicicletta.jpg")


def compose(configurazione, *argomenti, **opzioni):
    comando = configurazione.comando
    if argomenti[0] == "up":
        interattivo = terminale.supporta_ansi(sys.stdout) and terminale.supporta_ansi(sys.stderr)
        comando += ["--ansi", "always", "--progress", "tty"] if interattivo else ["--ansi", "never", "--progress", "plain"]
    return subprocess.run([*comando, *argomenti], cwd=RADICE, env=configurazione.ambiente, check=True, **opzioni)


def segnala_errore_webapp(configurazione):
    log = compose(
        configurazione, "logs", "--no-color", "--tail", "200", "picus-webapp",
        capture_output=True, encoding="utf-8", errors="replace", timeout=10,
    )
    if 'password authentication failed for user "picus"' in log.stdout + log.stderr:
        raise RuntimeError(
            "PostgreSQL rifiuta PICUS_DB_PASSWORD. Verifica le credenziali e consulta docs/altro/esercizio-e-privacy.md."
        )
    migrazione = re.search(r"Migration checksum mismatch for migration version ([\d.]+)", log.stdout + log.stderr)
    if migrazione:
        raise RuntimeError(
            f"Il volume contiene una versione diversa della migrazione Flyway {migrazione[1]}. "
            "Consulta docs/reviews/demo-coordinamento.md prima di riusare i dati."
        )
    raise RuntimeError("Il container picus-webapp si è fermato durante l’avvio.")


def stato_container(configurazione, servizio):
    esito = compose(
        configurazione, "ps", "--all", "--format", "{{.State}} {{.Health}}", servizio,
        capture_output=True, text=True, timeout=10,
    )
    return esito.stdout.split()


def attendi_picus(configurazione):
    scadenza = monotonic() + 120
    while monotonic() < scadenza:
        stato = stato_container(configurazione, "picus-webapp")
        if stato == ["running", "healthy"]:
            return
        if stato and (stato[0] in ("exited", "dead") or stato == ["running", "unhealthy"]):
            segnala_errore_webapp(configurazione)
        sleep(2)
    raise TimeoutError("PICUS non è pronto. Controlla i log di avvio.")


def rilevazione_disponibile():
    """Interroga il monitor locale anche quando il link pubblico passa da un proxy."""
    connessione = HTTPConnection("127.0.0.1", doctor.PORTA_STATO, timeout=3)
    try:
        connessione.request("GET", "/stato/stato.json")
        with connessione.getresponse() as risposta:
            if risposta.status != 200:
                return False
            dati = json.load(risposta)
        # Anche un disservizio è una rilevazione valida.
        return (isinstance(dati, dict) and bool(dati.get("ultimaRilevazione"))
                and dati.get("riepilogo") not in (None, "RILEVAZIONE_SCADUTA"))
    except (OSError, HTTPException, ValueError):
        return False
    finally:
        connessione.close()


def attendi_stato(configurazione):
    scadenza = monotonic() + 60
    while monotonic() < scadenza:
        stato = stato_container(configurazione, "picus-stato")
        if stato == ["running", "healthy"] and rilevazione_disponibile():
            return
        if stato and (stato[0] in ("exited", "dead", "restarting") or "unhealthy" in stato):
            raise RuntimeError("Il monitor picus-stato non è riuscito ad avviarsi.")
        sleep(2)
    raise TimeoutError("Il monitor picus-stato non ha pubblicato una rilevazione valida entro 60 secondi.")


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


def scegli(domanda, predefinito, risposte):
    while True:
        risposta = input(f"{domanda} ").strip().lower() or predefinito
        if risposta in risposte:
            return risposta
        print(terminale.colora(f"Valori ammessi: {', '.join(risposte)}.", terminale.GIALLO))


def scegli_si_no(domanda):
    indicatori = terminale.colora("[s/N]", terminale.AZZURRO)
    return scegli(f"  {domanda} {indicatori}", "n", ("s", "n")) == "s"


def menu():
    picus = terminale.colora("PICUS", terminale.AZZURRO)
    print(f"\n  {picus}  |  Avvio locale")
    linea = "──────────────────────────" if terminale.supporta_ansi(sys.stdout) else "--------------------------"
    print("  " + terminale.colora(linea, terminale.AZZURRO))
    print()
    print(f"  {terminale.colora('[1]', terminale.AZZURRO)}  Demo di coordinamento")
    print("       Account e dati di prova")
    print()
    print(f"  {terminale.colora('[2]', terminale.AZZURRO)}  Esercizio")
    print("       Database e posta configurati in .env")
    print()
    indicatori = terminale.colora("[1/2, Invio = 1]", terminale.AZZURRO)
    demo = scegli(f"  Modalità {indicatori}", "1", ("1", "2")) == "1"
    print()
    mailpit = demo and scegli_si_no("Avvia Mailpit per le email di prova?")
    dati_fittizi = demo and scegli_si_no("Carica anche la simulazione Campania?")
    return ConfigurazioneCompose(demo=demo, mailpit=mailpit), dati_fittizi


def arresta_opzioni_disattivate(configurazione):
    # Compose conserva i container già avviati quando si esclude un servizio dal comando up.
    if configurazione.demo and not configurazione.mailpit:
        compose(replace(configurazione, mailpit=True), "stop", "mailpit")
    if configurazione.oscuramento is False:
        compose(replace(configurazione, oscuramento=True), "stop", "picus-oscuramento")


def prepara_picus(configurazione, sql, sql_simulazione, sql_profili):
    avvio = "Avvio della webapp e degli account demo" if configurazione.demo else "Avvio della webapp"
    fasi = [(avvio, partial(attendi_picus, configurazione))]
    if sql is not None:
        fasi.append(("Preparazione della demo di coordinamento",
                     partial(compose, configurazione, *PSQL, input=sql, capture_output=True, timeout=30)))
    if sql_simulazione is not None:
        fasi.extend([
            ("Caricamento della simulazione Campania",
             partial(compose, configurazione, *PSQL, input=sql_simulazione, capture_output=True, timeout=120)),
            ("Preparazione di sedi e foto delle OPT",
             partial(compose, configurazione, *PSQL, input=sql_profili, capture_output=True, timeout=30)),
        ])

    fasi.append(("Prima rilevazione dello stato dei servizi", partial(attendi_stato, configurazione)))
    totale = len(fasi)
    dinamica = terminale.supporta_ansi(sys.stdout)
    for completate, (nome, avvia) in enumerate(fasi):
        stato = f"{terminale.barra(completate, totale)}  {nome}" if dinamica else nome
        with terminale.attivita(stato):
            avvia()
    terminale.completa_barra(totale)


def arresta_picus(configurazione):
    # Anche i servizi esclusi dall'ultimo avvio possono essere ancora presenti nel progetto.
    stack = replace(configurazione, mailpit=configurazione.demo, oscuramento=None)
    print("\nArresto dei servizi di PICUS...", flush=True)
    try:
        compose(stack, "--profile", "*", "down", "--timeout", "45")
    except (OSError, subprocess.SubprocessError, KeyboardInterrupt) as errore:
        print(f"Arresto interrotto: {errore}", file=sys.stderr)
        return 1
    print(terminale.colora("PICUS arrestato. I volumi sono conservati.", terminale.VERDE))
    return 0


@dataclass(frozen=True)
class Scelte:
    configurazione: ConfigurazioneCompose
    dati_fittizi: bool
    detach: bool


def leggi_scelte(argv):
    parser = argparse.ArgumentParser(description=__doc__)
    doctor.aggiungi_opzioni_compose(parser)
    parser.add_argument(
        "--dati-fittizi", action="store_true", help="Carica una simulazione di utilizzo PICUS in Campania nella demo."
    )
    parser.add_argument("--detach", action="store_true", help="Lascia PICUS in esecuzione e restituisce il terminale.")
    opzioni = parser.parse_args(argv)
    configurazione = ConfigurazioneCompose.da_opzioni(parser, opzioni, dati_fittizi=opzioni.dati_fittizi)
    if opzioni.demo is None and not configurazione.demo and sys.stdin.isatty() and sys.stdout.isatty():
        scelta, dati = menu()
        return Scelte(replace(scelta, oscuramento=opzioni.oscuramento), dati, opzioni.detach)
    return Scelte(configurazione, opzioni.dati_fittizi, opzioni.detach)


def leggi_fixture(scelte):
    cartella = RADICE / "scripts/db"
    coordinamento = (cartella / "demo-coordinamento.sql").read_bytes() if scelte.configurazione.demo else None
    simulazione = (cartella / "demo-opt-mappa.sql").read_bytes() if scelte.dati_fittizi else None
    profili = sql_profili_opt(cartella) if scelte.dati_fittizi else None
    return coordinamento, simulazione, profili


def stampa_errore_avvio(configurazione, errore):
    titolo = terminale.colora("Avvio interrotto", terminale.ROSSO, flusso=sys.stderr)
    print(f"{titolo}: {errore}", file=sys.stderr)
    dettaglio = getattr(errore, "stderr", None)
    if isinstance(dettaglio, bytes):
        dettaglio = dettaglio.decode(errors="replace")
    if dettaglio:
        print(dettaglio.rstrip(), file=sys.stderr)
    servizi = "picus-db-credenziali picus-webapp" if configurazione.demo else "picus-webapp"
    print(f"Log: {' '.join(configurazione.comando)} logs {servizi} picus-stato", file=sys.stderr)


def avvia(configurazione, fixture):
    try:
        print("\n" + terminale.colora("[2/3] Avvio con Docker Compose", terminale.AZZURRO), flush=True)
        compose(configurazione, "up", "--build", "--detach")
        arresta_opzioni_disattivate(configurazione)
        print("\n" + terminale.colora("[3/3] Preparazione di PICUS", terminale.AZZURRO), flush=True)
        prepara_picus(configurazione, *fixture)
    except KeyboardInterrupt:
        return arresta_picus(configurazione) or 130
    except (OSError, RuntimeError, subprocess.SubprocessError) as errore:
        stampa_errore_avvio(configurazione, errore)
        return 1
    return 0


def stampa_indirizzi(configurazione):
    nome = terminale.colora("Demo pronta" if configurazione.demo else "PICUS pronto", terminale.VERDE)
    url = terminale.colora(f"http://localhost:{doctor.PORTA_PICUS}", terminale.BLU)
    print(f"{nome} su {url}")
    url = terminale.colora(f"http://localhost:{doctor.PORTA_STATO}/stato/", terminale.BLU)
    print(f"Stato dei servizi locale su {url}")
    if configurazione.mailpit:
        url = terminale.colora(f"http://localhost:{doctor.PORTA_MAILPIT}", terminale.BLU)
        print(f"Casella email locale su {url}")


def attendi_arresto(configurazione):
    try:
        input("\nPremi Invio per arrestare PICUS. ")
    except (EOFError, KeyboardInterrupt):
        pass
    return arresta_picus(configurazione)


def main(argv=None):
    try:
        scelte = leggi_scelte(argv)
    except (EOFError, KeyboardInterrupt):
        print("\nAvvio annullato.", file=sys.stderr)
        return 130

    configurazione = scelte.configurazione
    print("\n" + terminale.colora("[1/3] Verifica dei requisiti di avvio", terminale.AZZURRO), flush=True)
    if doctor.controlla(configurazione, solo_avvio=True):
        return 1
    try:
        fixture = leggi_fixture(scelte)
    except (OSError, ValueError) as errore:
        print(f"Impossibile leggere i dati della demo: {errore}", file=sys.stderr)
        return 1

    esito = avvia(configurazione, fixture)
    if esito:
        return esito
    stampa_indirizzi(configurazione)
    if scelte.detach or not (sys.stdin.isatty() and sys.stdout.isatty()):
        return 0
    return attendi_arresto(configurazione)


if __name__ == "__main__":
    sys.exit(main())
