"""Controlla i prerequisiti locali per sviluppare e avviare PICUS."""

import argparse
from dataclasses import dataclass
import json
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
# Gli stessi limiti che all'avvio applicano PasswordImpostazioni e ImpronteDescrizioni.
PASSWORD_IMPOSTAZIONI_MIN_CARATTERI = 12
PASSWORD_IMPOSTAZIONI_MAX_BYTE = 72
CHIAVE_IMPRONTE_MIN_BYTE = 32
# Le variabili senza valore predefinito in Compose, come in .env.example: se ne manca una lo stack non parte.
VARIABILI_OBBLIGATORIE = ("PICUS_DB_PASSWORD", "RENDICONTAZIONE_DB_PASSWORD", "PICUS_BROKER_PASSWORD")
VARIABILI_DEMO = ("PICUS_DEMO_PASSWORD",)
VARIABILE_MANCANTE = re.compile(r"required variable (\w+) is missing a value")


@dataclass(frozen=True)
class ConfigurazioneCompose:
    demo: bool = False
    mailpit: bool = False
    oscuramento: bool | None = None

    @classmethod
    def da_opzioni(cls, parser, opzioni, *, dati_fittizi=False):
        richiede_demo = opzioni.mailpit or dati_fittizi
        if opzioni.demo is False and richiede_demo:
            opzione = "--dati-fittizi" if dati_fittizi else "--mailpit"
            parser.error(f"{opzione} richiede la modalità demo.")
        demo = richiede_demo if opzioni.demo is None else opzioni.demo
        return cls(demo, opzioni.mailpit, opzioni.oscuramento)

    @property
    def comando(self):
        comando = ["docker", "compose", "-f", "docker-compose.yml"]
        if self.demo:
            comando += ["-f", "docker-compose.demo.yml", "-p", "picus-demo-coordinamento"]
        if self.mailpit:
            comando += ["-f", "docker-compose.mailpit.yml"]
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


def avvia_comando(*comando, env=None):
    """Esito del comando con l'output unito agli errori; None se non parte o supera i 10 secondi."""
    try:
        return subprocess.run(
            comando, cwd=RADICE, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
            encoding="utf-8", errors="replace", timeout=10, env=env,
        )
    except (OSError, subprocess.TimeoutExpired):
        return None


def esegui(*comando, env=None):
    esito = avvia_comando(*comando, env=env)
    return esito.stdout if esito is not None and esito.returncode == 0 else None


def versione(comando, formato):
    risultato = re.search(formato, esegui(*comando) or "")
    return risultato[1] if risultato else None


def porta_libera(numero):
    with socket.socket() as porta:
        if os.name == "nt":
            porta.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
        else:
            porta.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        try:
            porta.bind(("127.0.0.1", numero))
            return True
        except OSError:
            return False


def controlli_strumenti():
    java_home = os.environ.get("JAVA_HOME")
    java = "java"
    if java_home:
        java = Path(java_home) / "bin" / ("java.exe" if os.name == "nt" else "java")
    java_major = versione((java, "-version"), r'\b(?:openjdk|java)\s+(?:version\s+)?"?(\d+)')
    node_major = versione(("node", "--version"), r"^v(\d+)")
    return [
        ("Java 25", java_major == "25",
         f"Rilevata versione {java_major or 'sconosciuta'}. Imposta JAVA_HOME sul JDK 25."),
        ("Node.js 24", node_major == "24",
         f"Rilevata versione {node_major or 'sconosciuta'}. Installa Node.js 24."),
    ]


def elenco(nomi):
    return nomi[0] if len(nomi) == 1 else f"{', '.join(nomi[:-1])} e {nomi[-1]}"


def variabili_obbligatorie(configurazione):
    return VARIABILI_OBBLIGATORIE + (VARIABILI_DEMO if configurazione.demo else ())


def verifica_configurazione(configurazione):
    """Esito di docker compose config e rimedio: nomina le variabili obbligatorie che Compose segnala mancanti."""
    esito = avvia_comando(*configurazione.comando, "config", "--quiet", env=configurazione.ambiente)
    if esito is not None and esito.returncode == 0:
        return True, ""
    segnalate = set(VARIABILE_MANCANTE.findall(esito.stdout if esito is not None else ""))
    if not segnalate:
        return False, (f"Controlla Compose e imposta in .env {elenco(variabili_obbligatorie(configurazione))} "
                       "come in .env.example.")
    conosciute = [nome for nome in variabili_obbligatorie(configurazione) if nome in segnalate]
    mancanti = conosciute + sorted(segnalate.difference(conosciute))
    if len(mancanti) == 1:
        return False, f"Manca {mancanti[0]}: impostala in .env come in .env.example."
    return False, f"Mancano {elenco(mancanti)}: impostale in .env come in .env.example."


def controlli_compose(configurazione):
    compose = esegui("docker", "compose", "version") is not None
    motore = esegui("docker", "info", "--format", "{{.ServerVersion}}") is not None
    configurata, rimedio = verifica_configurazione(configurazione) if compose else (False, "")
    esiti = [
        ("Docker Compose", compose, "Installa il plugin Docker Compose o Docker Desktop."),
        ("Motore Docker", motore, "Avvia Docker e controlla il contesto attivo con docker context ls."),
        ("Configurazione Compose", configurata, rimedio or "Installa Docker Compose, poi ripeti il controllo."),
    ]
    return esiti, configurata and motore


def variabili_webapp(configurazione):
    """Variabili d'ambiente di picus-webapp come le risolve Compose; None se la configurazione non si legge."""
    testo = esegui(*configurazione.comando, "config", "--format", "json", env=configurazione.ambiente)
    try:
        return json.loads(testo)["services"]["picus-webapp"].get("environment") or {}
    except (TypeError, ValueError, KeyError):
        return None


def password_impostazioni_valida(password):
    """Come PasswordImpostazioni: almeno 12 punti di codice, al massimo 72 byte UTF-8, non solo spazi."""
    return (bool(password.strip())
            and len(password) >= PASSWORD_IMPOSTAZIONI_MIN_CARATTERI
            and len(password.encode("utf-8")) <= PASSWORD_IMPOSTAZIONI_MAX_BYTE)


def chiave_impronte_valida(chiave):
    """Come ImpronteDescrizioni, ma in esercizio la chiave è obbligatoria: almeno 32 byte UTF-8."""
    return bool(chiave.strip()) and len(chiave.encode("utf-8")) >= CHIAVE_IMPRONTE_MIN_BYTE


def controlli_variabili(configurazione, compose_configurata):
    """Controlla le chiavi configurate anche in demo e richiede valori stabili in esercizio."""
    if not compose_configurata:
        return []
    variabili = variabili_webapp(configurazione)
    if variabili is None:
        return [("Variabili della webapp", False,
                 "Non riesco a leggere la configurazione Compose, quindi non le ho verificate: "
                 "controlla docker compose config e riprova.")]

    def valore(nome):
        return variabili.get(nome) or ""

    nome = "PICUS_AGENTI_CHIAVE_PSEUDONIMI"
    chiave = valore(nome).strip()
    controllo_chiave = (nome, len(chiave.encode("utf-8")) >= 32,
                        "Imposta in .env una chiave stabile di almeno 32 byte per gli pseudonimi degli operatori.")
    nome_firma = "PICUS_AGENTI_CHIAVE_FIRMA"
    chiave_firma = valore(nome_firma).strip()
    controllo_firma = (nome_firma, len(chiave_firma.encode("utf-8")) >= 32,
                       "Imposta in .env una chiave stabile di almeno 32 byte per la firma dei token degli assistenti, "
                       "per esempio da openssl rand -base64 32.")
    if configurazione.demo:
        return [c for c, valorizzata in ((controllo_chiave, chiave), (controllo_firma, chiave_firma)) if valorizzata]

    indirizzo = valore("PICUS_APP_BASE_URL").strip()
    return [
        ("PICUS_APP_BASE_URL in https", indirizzo.startswith("https://"),
         "Imposta in .env l'indirizzo pubblico in https://: lo usano i link delle email e le passkey."),
        ("PICUS_MAIL_FROM", not valore("PICUS_MAIL_HOST").strip() or bool(valore("PICUS_MAIL_FROM").strip()),
         "Con PICUS_MAIL_HOST impostato, imposta in .env un mittente del tuo dominio."),
        ("PICUS_IMPOSTAZIONI_PASSWORD", password_impostazioni_valida(valore("PICUS_IMPOSTAZIONI_PASSWORD")),
         f"Imposta in .env la password delle impostazioni del Banco: almeno {PASSWORD_IMPOSTAZIONI_MIN_CARATTERI} "
         f"caratteri e al massimo {PASSWORD_IMPOSTAZIONI_MAX_BYTE} byte, altrimenti l'applicazione non si avvia."),
        controllo_chiave,
        controllo_firma,
        ("PICUS_OSCURAMENTO_CHIAVE_IMPRONTE", chiave_impronte_valida(valore("PICUS_OSCURAMENTO_CHIAVE_IMPRONTE")),
         f"Imposta in .env una chiave di almeno {CHIAVE_IMPRONTE_MIN_BYTE} byte, "
         "per esempio da openssl rand -base64 32."),
    ]


def esito_porta(configurazione, servizio, interna, locale, compose_pronto):
    nome = f"Porta locale {locale}"
    if porta_libera(locale):
        return nome, True, ""
    if compose_pronto:
        pubblicata = esegui(*configurazione.comando, "port", servizio, str(interna), env=configurazione.ambiente)
        if pubblicata and f"127.0.0.1:{locale}" in pubblicata.splitlines():
            return f"{nome} (già usata da {servizio} in questo progetto)", True, ""
    return nome, False, f"Libera la porta {locale} arrestando l'applicazione che la usa."


def stampa_esiti(esiti):
    for nome, riuscito, rimedio in esiti:
        if riuscito:
            stato = terminale.colora("OK", terminale.VERDE)
            print(f"{stato}      {nome}", flush=True)
        else:
            stato = terminale.colora("ERRORE", terminale.ROSSO)
            print(f"{stato}  {nome}. {rimedio}", flush=True)


def controlla(configurazione, *, solo_avvio=False):
    esiti = [] if solo_avvio else controlli_strumenti()
    esiti_compose, compose_pronto = controlli_compose(configurazione)
    esiti.extend(esiti_compose)
    esiti.extend(controlli_variabili(configurazione, esiti_compose[-1][1]))
    esiti.append(esito_porta(configurazione, "picus-webapp", 8080, PORTA_PICUS, compose_pronto))
    if configurazione.mailpit:
        esiti.append(esito_porta(configurazione, "mailpit", 8025, PORTA_MAILPIT, compose_pronto))
    stampa_esiti(esiti)
    return 0 if all(riuscito for _, riuscito, _ in esiti) else 1


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--solo-avvio", action="store_true", help="Controlla solo i requisiti per Docker Compose.")
    aggiungi_opzioni_compose(parser)
    opzioni = parser.parse_args()
    return controlla(ConfigurazioneCompose.da_opzioni(parser, opzioni), solo_avvio=opzioni.solo_avvio)


if __name__ == "__main__":
    sys.exit(main())
