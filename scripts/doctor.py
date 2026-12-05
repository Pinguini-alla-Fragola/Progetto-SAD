"""Controlla i prerequisiti locali per sviluppare e avviare PICUS."""

import argparse
from dataclasses import dataclass
import os
from pathlib import Path
import re
import socket
import subprocess
import sys

import terminale


RADICE = Path(__file__).resolve().parents[1]
PORTA_PICUS = 8080
PORTA_MAILPIT = 8025


@dataclass(frozen=True)
class ConfigurazioneCompose:
    demo: bool = False
    mailpit: bool = False
    oscuramento: bool | None = None

    @property
    def comando(self):
        comando = ["docker", "compose", "-f", "docker-compose.yml"]
        if self.demo:
            comando += ["-f", "docker-compose.demo.yml", "-p", "picus-demo-coordinamento"]
        if self.mailpit:
            comando += ["-f", "docker-compose.mailpit.yml", "--profile", "mailpit"]
        if self.oscuramento:
            comando += ["--profile", "oscuramento"]
        return comando

    @property
    def ambiente(self):
        # Una scelta esplicita di spegnere il profilo prevale anche sul valore di .env.
        return {**os.environ, "COMPOSE_PROFILES": ""} if self.oscuramento is False else None


def aggiungi_opzioni_compose(parser):
    modalita = parser.add_mutually_exclusive_group()
    modalita.add_argument("--demo", dest="demo", action="store_true", help="Usa lo stack con gli account di prova.")
    modalita.add_argument("--esercizio", dest="demo", action="store_false", help="Usa lo stack di esercizio.")
    parser.set_defaults(demo=None)
    parser.add_argument("--mailpit", action="store_true", help="Usa la casella email locale nella demo.")
    parser.add_argument(
        "--oscuramento", action=argparse.BooleanOptionalAction,
        help="Attiva o disattiva il container che oscura i dati personali.",
    )


def esegui(*comando, env=None):
    try:
        esito = subprocess.run(
            comando, cwd=RADICE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
            encoding="utf-8", errors="replace", timeout=10, env=env,
        )
    except (OSError, subprocess.TimeoutExpired):
        return None
    return esito.stdout if esito.returncode == 0 else None


def versione(comando, formato):
    risultato = re.search(formato, esegui(*comando) or "")
    return risultato[1] if risultato else None


def porta_libera(numero):
    with socket.socket() as porta:
        if os.name == "nt":
            porta.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
        try:
            porta.bind(("127.0.0.1", numero))
            return True
        except OSError:
            return False


def controlla(configurazione, *, solo_avvio=False):
    esiti = []
    if not solo_avvio:
        java_home = os.environ.get("JAVA_HOME")
        java = Path(java_home) / "bin" / ("java.exe" if os.name == "nt" else "java") if java_home else "java"
        java_major = versione((java, "-version"), r'\b(?:openjdk|java)\s+(?:version\s+)?"?(\d+)')
        node_major = versione(("node", "--version"), r"^v(\d+)")
        esiti += [
            ("Java 25", java_major == "25",
             f"Rilevata versione {java_major or 'sconosciuta'}. Imposta JAVA_HOME sul JDK 25."),
            ("Node.js 24", node_major == "24",
             f"Rilevata versione {node_major or 'sconosciuta'}. Installa Node.js 24."),
        ]

    compose = esegui("docker", "compose", "version") is not None
    motore = esegui("docker", "info", "--format", "{{.ServerVersion}}") is not None
    comando, ambiente = configurazione.comando, configurazione.ambiente
    configurata = compose and esegui(*comando, "config", "--quiet", env=ambiente) is not None
    password = "PICUS_DB_PASSWORD"
    if configurazione.demo:
        password += " e PICUS_DEMO_PASSWORD"
    esiti += [
        ("Docker Compose", compose, "Installa il plugin Docker Compose o Docker Desktop."),
        ("Motore Docker", motore, "Avvia Docker e controlla il contesto attivo con docker context ls."),
        ("Configurazione Compose", configurata, f"Controlla Compose e imposta {password} come in .env.example."),
    ]

    porte = [("picus-webapp", 8080, PORTA_PICUS)]
    if configurazione.mailpit:
        porte.append(("mailpit", 8025, PORTA_MAILPIT))
    for servizio, interna, locale in porte:
        libera = porta_libera(locale)
        in_uso_dal_progetto = False
        if not libera and configurata and motore:
            pubblicata = esegui(*comando, "port", servizio, str(interna), env=ambiente)
            in_uso_dal_progetto = bool(pubblicata and f"127.0.0.1:{locale}" in pubblicata.splitlines())
        nome = f"Porta locale {locale}"
        if in_uso_dal_progetto:
            nome += f" (già usata da {servizio} in questo progetto)"
        esiti.append((nome, libera or in_uso_dal_progetto,
                      f"Libera la porta {locale} arrestando l'applicazione che la usa."))

    for nome, riuscito, rimedio in esiti:
        stato = terminale.colora("OK" if riuscito else "ERRORE", terminale.VERDE if riuscito else terminale.ROSSO)
        if riuscito:
            print(f"{stato}      {nome}", flush=True)
        else:
            print(f"{stato}  {nome}. {rimedio}", flush=True)
    return 0 if all(riuscito for _, riuscito, _ in esiti) else 1


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--solo-avvio", action="store_true", help="Controlla solo i requisiti per Docker Compose.")
    aggiungi_opzioni_compose(parser)
    opzioni = parser.parse_args()
    if opzioni.demo is False and opzioni.mailpit:
        parser.error("--mailpit è disponibile solo nella demo.")
    demo = opzioni.mailpit if opzioni.demo is None else opzioni.demo
    return controlla(ConfigurazioneCompose(demo, opzioni.mailpit, opzioni.oscuramento), solo_avvio=opzioni.solo_avvio)


if __name__ == "__main__":
    sys.exit(main())
