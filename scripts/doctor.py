"""Controlla i prerequisiti locali per sviluppare e avviare PICUS."""

import argparse
import base64
from dataclasses import dataclass
import json
import math
import os
from pathlib import Path
import re
import shutil
import socket
import subprocess
import sys
from urllib.parse import urlsplit

import terminale


RADICE = Path(__file__).resolve().parents[1]
PORTA_PICUS = 8080
PORTA_STATO = 8090
PORTA_MAILPIT = 8025
GIB = 1024 ** 3
SPAZIO_DOCKER_CONSIGLIATO_GIB = 10
# Gli stessi limiti che all'avvio applicano PasswordImpostazioni e ImpronteDescrizioni.
PASSWORD_IMPOSTAZIONI_MIN_CARATTERI = 12
PASSWORD_IMPOSTAZIONI_MAX_BYTE = 72
CHIAVE_IMPRONTE_MIN_BYTE = 32
# Le variabili senza valore predefinito in Compose, come in .env.example: se ne manca una lo stack non parte.
VARIABILI_OBBLIGATORIE = ("PICUS_DB_PASSWORD", "RENDICONTAZIONE_DB_PASSWORD", "PICUS_BROKER_PASSWORD")
VARIABILI_DEMO = ("PICUS_DEMO_PASSWORD",)
# Inizio di una chiave Ed25519 in DER (PKCS#8 la privata, X.509 la pubblica): i 32 byte della chiave vengono dopo.
ED25519_PRIVATA_DER = bytes.fromhex("302e020100300506032b657004220420")
ED25519_PUBBLICA_DER = bytes.fromhex("302a300506032b6570032100")
CHIAVE_ED25519_BYTE = 32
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
        comando += ["-f", "docker-compose.stato.yml", "-f", "docker-compose.stato-locale.yml"]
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
    informazioni = esegui("docker", "info", "--format", "{{.OperatingSystem}}\n{{.OSType}}\n{{.DockerRootDir}}")
    motore = informazioni is not None
    configurata, rimedio = verifica_configurazione(configurazione) if compose else (False, "")
    esiti = [
        ("Docker Compose", compose, "Installa il plugin Docker Compose o Docker Desktop."),
        ("Motore Docker", motore, "Avvia Docker e controlla il contesto attivo con docker context ls."),
        ("Configurazione Compose", configurata, rimedio or "Installa Docker Compose, poi ripeti il controllo."),
    ]
    return esiti, configurata and motore, informazioni


def casa():
    """Cartella dell'utente; None se il sistema non la indica (per esempio senza USERPROFILE su Windows)."""
    try:
        return Path.home()
    except RuntimeError:
        return None


def cartella_di_sistema(variabile, ripiego):
    """Cartella indicata dalla variabile d'ambiente; altrimenti quella sotto la home, se nota."""
    valore = os.environ.get(variabile)
    if valore:
        return Path(valore)
    utente = casa()
    return utente / ripiego if utente else None


def posizioni_docker_desktop():
    """Impostazioni e immagini disco (WSL 2, VM) di Docker Desktop; None se non si possono individuare."""
    if sys.platform == "win32":
        roaming = cartella_di_sistema("APPDATA", "AppData/Roaming")
        locale = cartella_di_sistema("LOCALAPPDATA", "AppData/Local")
        if roaming is None or locale is None:
            return None
        dati = locale / "Docker"
        dati_hyperv = Path(os.environ.get("PROGRAMDATA") or r"C:\ProgramData") / "DockerDesktop"
        return (roaming / "Docker",
                [dati / "wsl/disk/docker_data.vhdx", dati / "wsl/data/ext4.vhdx"],
                [dati / "vm-data/DockerDesktop.vhdx", dati_hyperv / "vm-data/DockerDesktop.vhdx"])
    utente = casa()
    if utente is None:
        return None
    if sys.platform == "darwin":
        return (utente / "Library/Group Containers/group.com.docker", [],
                [utente / "Library/Containers/com.docker.docker/Data/vms/0/data/Docker.raw"])
    if sys.platform.startswith("linux"):
        impostazioni = utente / ".docker/desktop"
        return impostazioni, [], [impostazioni / "vms/0/data/Docker.raw"]
    return None


def impostazioni_docker_desktop(cartella):
    """Prima configurazione trovata, con le chiavi senza distinzione di maiuscole; {} se manca, None se non valida."""
    for nome in ("settings-store.json", "settings.json"):
        try:
            configurazione = json.loads((cartella / nome).read_text(encoding="utf-8-sig"))
        except FileNotFoundError:
            continue
        if not isinstance(configurazione, dict):
            return None
        return {chiave.casefold(): valore for chiave, valore in configurazione.items()}
    return {}


def backend_windows(chiavi, immagini_wsl, immagini_vm):
    """Posizione configurata e immagini del backend attivo (WSL 2 o Hyper-V).

    Senza indicazione del backend e con due posizioni discordanti restituisce None."""
    posizione = chiavi.get("datafolder")
    posizione_wsl = chiavi.get("customwsldistrodir")
    usa_wsl = chiavi.get("wslengineenabled")
    if usa_wsl is True:
        return posizione_wsl, immagini_wsl
    if usa_wsl is False:
        return posizione, immagini_vm
    if posizione_wsl and posizione and posizione != posizione_wsl:
        return None
    return posizione_wsl or posizione, immagini_wsl + immagini_vm


def cartella_dati_docker_desktop():
    """Individua il disco fisico che ospita i dati della VM di Docker Desktop."""
    posizioni = posizioni_docker_desktop()
    if posizioni is None:
        return None
    impostazioni, immagini_wsl, immagini_vm = posizioni
    chiavi = impostazioni_docker_desktop(impostazioni)
    if chiavi is None:
        return None
    scelta = (backend_windows(chiavi, immagini_wsl, immagini_vm) if sys.platform == "win32"
              else (chiavi.get("datafolder"), immagini_wsl + immagini_vm))
    if scelta is None:
        return None
    posizione, immagini = scelta
    if posizione:
        return Path(posizione) if isinstance(posizione, str) else None
    dischi = [immagine for immagine in immagini if immagine.is_file()]
    return dischi[0].resolve(strict=True).parent if len(dischi) == 1 else None


def cartella_dati_docker(informazioni):
    righe = informazioni.strip().splitlines()
    if len(righe) != 3:
        return None
    sistema, tipo, radice_dati = righe
    endpoint = os.environ.get("DOCKER_HOST") if not os.environ.get("DOCKER_CONTEXT") else None
    if not endpoint:
        endpoint = esegui("docker", "context", "inspect", "--format", "{{.Endpoints.docker.Host}}")
    if not endpoint or not endpoint.strip().startswith(("unix://", "npipe:////./pipe/")):
        return None
    if sistema == "Docker Desktop" and tipo == "linux":
        return cartella_dati_docker_desktop()
    return Path(radice_dati)


def segnala_spazio_docker(informazioni):
    if informazioni is None:
        return
    avviso = terminale.colora("AVVISO", terminale.GIALLO)
    spazio = None
    try:
        cartella = cartella_dati_docker(informazioni)
        if cartella is not None and cartella.is_absolute():
            cartella = cartella.resolve(strict=True)
            spazio = shutil.disk_usage(cartella).free
    except (OSError, ValueError, RuntimeError):
        # Il controllo è solo informativo: non deve mai fermare l'avvio.
        pass
    if spazio is None:
        print(f"{avviso}  Spazio disco Docker non verificato per il contesto corrente.", flush=True)
        return

    # Troncato e non arrotondato: appena sotto soglia non deve comparire la quantità consigliata.
    liberi = math.floor(spazio * 10 / GIB) / 10
    dettaglio = f"Spazio disco Docker: {liberi:.1f} GiB liberi ({cartella})."
    if spazio < SPAZIO_DOCKER_CONSIGLIATO_GIB * GIB:
        print(f"{avviso}  {dettaglio} Prima della build sono consigliati almeno "
              f"{SPAZIO_DOCKER_CONSIGLIATO_GIB} GiB liberi.", flush=True)
    else:
        ok = terminale.colora("OK", terminale.VERDE)
        print(f"{ok}      {dettaglio}", flush=True)


def variabili_servizi(configurazione):
    """Variabili d'ambiente di ogni servizio come le risolve Compose; None se la configurazione non si legge."""
    testo = esegui(*configurazione.comando, "config", "--format", "json", env=configurazione.ambiente)
    try:
        servizi = json.loads(testo)["services"]
        variabili = {nome: servizio.get("environment") or {} for nome, servizio in servizi.items()}
        return variabili if "picus-webapp" in variabili else None
    except (TypeError, ValueError, KeyError, AttributeError):
        return None


def password_impostazioni_valida(password):
    """Come PasswordImpostazioni: almeno 12 punti di codice, al massimo 72 byte UTF-8, non solo spazi."""
    return (bool(password.strip())
            and len(password) >= PASSWORD_IMPOSTAZIONI_MIN_CARATTERI
            and len(password.encode("utf-8")) <= PASSWORD_IMPOSTAZIONI_MAX_BYTE)


def chiave_impronte_valida(chiave):
    """Come ImpronteDescrizioni, ma in esercizio la chiave è obbligatoria: almeno 32 byte UTF-8."""
    return bool(chiave.strip()) and len(chiave.encode("utf-8")) >= CHIAVE_IMPRONTE_MIN_BYTE


def chiave_ed25519_valida(chiave, prefisso_der):
    """Come ChiaviEd25519: PEM, anche su una riga con gli a capo scritti come \\n, che contiene una chiave Ed25519 di quel tipo."""
    base64_der = re.sub(r"-----(?:BEGIN|END) [A-Z ]+-----|\\n|\s", "", chiave)
    try:
        der = base64.b64decode(base64_der, validate=True)
    except ValueError:
        return False
    return der.startswith(prefisso_der) and len(der) == len(prefisso_der) + CHIAVE_ED25519_BYTE


def controlli_chiavi_rendicontazione(webapp, rendicontazione):
    """Con la Rendicontazione remota servono chiavi stabili: vuote, ognuno ne genera una nuova a ogni avvio."""
    if (webapp.get("PICUS_RENDICONTAZIONE_REMOTA") or "").strip().lower() != "true":
        return []
    chiavi = (
        ("PICUS_CHIAVE_INTERNA", webapp, "privata", ED25519_PRIVATA_DER),
        ("RENDICONTAZIONE_CHIAVE", rendicontazione, "privata", ED25519_PRIVATA_DER),
        ("PICUS_RENDICONTAZIONE_CHIAVE_PUBBLICA", webapp, "pubblica", ED25519_PUBBLICA_DER),
    )
    return [(nome, chiave_ed25519_valida(variabili.get(nome) or "", prefisso),
             f"Con PICUS_RENDICONTAZIONE_REMOTA=true imposta in .env la chiave {tipo} Ed25519 in formato PEM: "
             "i comandi per generarla sono in .env.example.")
            for nome, variabili, tipo, prefisso in chiavi]


def indirizzo_locale(indirizzo):
    """Vero solo per un indirizzo completo che porta al computer di chi lo apre; un percorso relativo non lo è."""
    try:
        host = urlsplit(indirizzo).hostname
    except ValueError:
        return False
    return host in ("localhost", "127.0.0.1", "::1")


def segnala_pagina_stato(configurazione):
    """Senza PICUS_STATO_URL lo stack locale rimanda a localhost: dietro un dominio pubblico il link non funziona."""
    if configurazione.demo:
        return
    webapp = (variabili_servizi(configurazione) or {}).get("picus-webapp", {})
    pubblico = (webapp.get("PICUS_APP_BASE_URL") or "").strip()
    if pubblico and not indirizzo_locale(pubblico) and indirizzo_locale(webapp.get("PICUS_STATO_URL") or ""):
        avviso = terminale.colora("AVVISO", terminale.GIALLO)
        print(f"{avviso}  La pagina di accesso rimanda allo stato dei servizi su localhost. Imposta in .env "
              "PICUS_STATO_URL con l'indirizzo pubblico della pagina di stato.", flush=True)


def controlli_variabili(configurazione, compose_configurata):
    """In demo controlla la password del Banco e le chiavi degli assistenti solo se impostate."""
    if not compose_configurata:
        return []
    servizi = variabili_servizi(configurazione)
    if servizi is None:
        return [("Variabili della webapp", False,
                 "Non riesco a leggere la configurazione Compose, quindi non le ho verificate: "
                 "controlla docker compose config e riprova.")]

    variabili = servizi["picus-webapp"]

    def valore(nome):
        return variabili.get(nome) or ""

    nome_password = "PICUS_IMPOSTAZIONI_PASSWORD"
    password = valore(nome_password)
    controllo_password = (
        nome_password, password_impostazioni_valida(password),
        f"Imposta in .env una password per le impostazioni del Banco di almeno {PASSWORD_IMPOSTAZIONI_MIN_CARATTERI} "
        f"caratteri e al massimo {PASSWORD_IMPOSTAZIONI_MAX_BYTE} byte UTF-8. Non può contenere solo spazi.",
    )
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
        controlli = ((controllo_password, password), (controllo_chiave, chiave), (controllo_firma, chiave_firma))
        return [controllo for controllo, valorizzata in controlli if valorizzata]

    indirizzo = valore("PICUS_APP_BASE_URL").strip()
    return [
        ("PICUS_APP_BASE_URL in https", indirizzo.startswith("https://"),
         "Imposta in .env l'indirizzo pubblico in https://: lo usano i link delle email e le passkey."),
        ("PICUS_MAIL_FROM", not valore("PICUS_MAIL_HOST").strip() or bool(valore("PICUS_MAIL_FROM").strip()),
         "Con PICUS_MAIL_HOST impostato, imposta in .env un mittente del tuo dominio."),
        controllo_password,
        controllo_chiave,
        controllo_firma,
        ("PICUS_OSCURAMENTO_CHIAVE_IMPRONTE", chiave_impronte_valida(valore("PICUS_OSCURAMENTO_CHIAVE_IMPRONTE")),
         f"Imposta in .env una chiave di almeno {CHIAVE_IMPRONTE_MIN_BYTE} byte, "
         "per esempio da openssl rand -base64 32."),
        *controlli_chiavi_rendicontazione(variabili, servizi.get("picus-rendicontazione", {})),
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
    esiti_compose, compose_pronto, informazioni = controlli_compose(configurazione)
    esiti.extend(esiti_compose)
    esiti.extend(controlli_variabili(configurazione, esiti_compose[-1][1]))
    esiti.append(esito_porta(configurazione, "picus-webapp", 8080, PORTA_PICUS, compose_pronto))
    esiti.append(esito_porta(configurazione, "picus-stato", 8090, PORTA_STATO, compose_pronto))
    if configurazione.mailpit:
        esiti.append(esito_porta(configurazione, "mailpit", 8025, PORTA_MAILPIT, compose_pronto))
    stampa_esiti(esiti)
    segnala_spazio_docker(informazioni)
    if esiti_compose[-1][1]:
        segnala_pagina_stato(configurazione)
    return 0 if all(riuscito for _, riuscito, _ in esiti) else 1


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--solo-avvio", action="store_true", help="Controlla solo i requisiti per Docker Compose.")
    aggiungi_opzioni_compose(parser)
    opzioni = parser.parse_args()
    return controlla(ConfigurazioneCompose.da_opzioni(parser, opzioni), solo_avvio=opzioni.solo_avvio)


if __name__ == "__main__":
    sys.exit(main())
