#!/usr/bin/python3
"""Promuove sul VPS la testa approvata di ops/demo-vps."""

import fcntl
from contextlib import closing
from copy import copy
from datetime import datetime, timedelta, timezone
import http.client
import importlib.util
import json
import os
from pathlib import Path
import re
import secrets
import shutil
import signal
import subprocess
import sys
import tarfile
import tempfile
import time
from http.cookies import SimpleCookie


BASE = Path("/opt/picus-demo")
SOURCE = BASE / "source"
RUNTIME = BASE / "runtime.env"
GIT = ("git", "-C", SOURCE)
INSTALLED = Path("/usr/local/lib/picus-demo-invites")
CADDY = Path("/etc/caddy/Caddyfile")
MCP_LOG_QUERY = (r"[?&](?:token|code|state|access_token|refresh_token|"
                 r"code_verifier|client_secret|client_assertion|id_token)=")
HOST = "demo.picus.strawberrypenguin.it"
INVITE_FILES = ("Caddyfile.routes", "gateway.py", "invito.html", "invito.js",
                "inter-latin.woff2", "inter-OFL.txt", "logo.svg")
DEPLOY_FILES = (RUNTIME, BASE / "compose", BASE / "compose.vps.yml",
                *(INSTALLED / name for name in INVITE_FILES))
SERVICES = ("picus-webapp", "picus-stato")
REPORT = "picus-rendicontazione"
BROKER = "picus-broker"
REMOTE_FILE = "compose.rendicontazione.yml"
JDBC = "jdbc:postgresql://picus-db:5432/"
MAINTENANCE_PAGE = Path("scripts/demo/vps/manutenzione.html")
HEREDOC = "MANUTENZIONE"
ENV = {key: value for key, value in os.environ.items()
       if not key.startswith(("PICUS_", "SPRING_", "COMPOSE_", "STATO_", "DOCKER_", "RENDICONTAZIONE_"))}


def notice(message):
    print(message, flush=True)


def write(path, data, mode=0o600):
    with tempfile.NamedTemporaryFile(dir=path.parent, delete=False) as temp:
        try:
            os.fchmod(temp.fileno(), mode)
            temp.write(data)
            temp.flush()
            os.fsync(temp.fileno())
            os.replace(temp.name, path)
        finally:
            Path(temp.name).unlink(missing_ok=True)


def maintenance_block(page):
    """Blocco Caddy della finestra di manutenzione al posto delle rotte della demo.

    Lo stato dei servizi resta raggiungibile; tutto il resto riceve 503 con la pagina di manutenzione, scritta nel
    Caddyfile come heredoc perché in quel momento PICUS è spento. Senza pagina resta il testo semplice.
    """
    indent = " " * 8
    reply = ['header Retry-After 120', 'header Cache-Control "no-store"']
    if page is None:
        reply.append('respond "PICUS in manutenzione. Riprova tra pochi minuti." 503')
    else:
        lines = page.rstrip("\n").splitlines()
        if any(line.strip() == HEREDOC for line in lines):
            raise RuntimeError(f"La pagina di manutenzione contiene il marcatore {HEREDOC}")
        if "{$" in page:
            raise RuntimeError("La pagina di manutenzione contiene {$, che Caddy legge come variabile d'ambiente")
        reply.append('header Content-Type "text/html; charset=utf-8"')
        # Caddy toglie a ogni riga il rientro del marcatore di chiusura: anche le righe vuote lo devono avere.
        body = "\n".join((indent + line).rstrip() or indent for line in lines)
        reply.append(f"respond <<{HEREDOC}\n{body}\n{indent}{HEREDOC} 503")
    return ("@stato_manutenzione path /stato /stato/*\n"
            "    handle @stato_manutenzione {\n"
            "        reverse_proxy 127.0.0.1:8090\n"
            "    }\n"
            "    handle {\n"
            + "".join(f"{indent}{line}\n" for line in reply)
            + "    }")


def remote_mode(runtime):
    key = "PICUS_RENDICONTAZIONE_REMOTA"
    settings = [line for line in runtime.read_text().splitlines()
                if re.match(rf"^\s*(?:export\s+)?{key}\b", line)]
    if not settings or settings == [key + "=false"]:
        return False
    if settings != [key + "=true"]:
        raise RuntimeError(f"Impostare {key} una sola volta, in forma true o false")
    return True


def db_name(url):
    if not url.startswith(JDBC) or not re.fullmatch("[a-z][a-z0-9_]{0,62}", url[len(JDBC):]):
        raise RuntimeError("URL PostgreSQL attivo inatteso")
    name = url[len(JDBC):]
    if name in ("postgres", "template0", "template1"):
        raise RuntimeError("Database di sistema non ammesso")
    return name


def report_up(host, port):
    with closing(http.client.HTTPConnection(host, port, timeout=10)) as client:
        client.request("GET", "/actuator/rendicontazione")
        response = client.getresponse()
        return response.status == 200 and json.loads(response.read()).get("status") == "UP"


def verify_login(port, password, remote=False, *, host="127.0.0.1"):
    with closing(http.client.HTTPConnection(host, port, timeout=10)) as client:
        client.request("GET", "/api/auth/csrf", headers={"Accept": "application/json"})
        response = client.getresponse()
        cookies = SimpleCookie()
        def session(response):
            for name, value in response.getheaders():
                if name.lower() == "set-cookie":
                    cookies.load(value)
            return "; ".join(f"{key}={value.value}" for key, value in cookies.items())
        cookie = session(response)
        csrf = json.loads(response.read())
        payload = json.dumps({"email": "banco@picus.test", "password": password})
        client.request("POST", "/api/auth/login", payload, {
            "Accept": "application/json", "Content-Type": "application/json",
            "Cookie": cookie, csrf["headerName"]: csrf["token"],
        })
        response = client.getresponse()
        response.read()
        if response.status != 204:
            raise RuntimeError(f"Accesso Banco di prova fallito (HTTP {response.status})")
        if remote:
            # La configurazione delle figure richiede un secondo sblocco sul VPS.
            # Il selettore dei trimestri passa dal servizio con la normale sessione Banco.
            client.request("GET", "/api/monitoraggio/trimestri",
                           headers={"Accept": "application/json", "Cookie": session(response)})
            response = client.getresponse()
            body = response.read()
            periods = json.loads(body) if response.status == 200 else None
            if (not isinstance(periods, dict) or not isinstance(periods.get("anni"), list)
                    or not isinstance(periods.get("ultimoConcluso"), dict)):
                raise RuntimeError(f"Lettura Banco della Rendicontazione fallita (HTTP {response.status})")


class Release:
    def __init__(self, release, work):
        self.release = release
        self.work = work
        self.candidate = work / "source"
        self.log = work / "deploy.log"
        self.project = "picus-demo"
        self.qa = False
        self.report_db = None

    @property
    def db_container(self):
        return f"{self.project}-picus-db-1"

    def run(self, *args, stdin=None, stdout=None, env=None, timeout=180):
        with self.log.open("ab") as log:
            result = subprocess.run(args, stdin=stdin if stdin is not None else subprocess.DEVNULL,
                                    stdout=stdout if stdout is not None else subprocess.PIPE,
                                    stderr=log, env=env or ENV, timeout=timeout)
            if result.returncode:
                if result.stdout:
                    log.write(result.stdout)
                raise RuntimeError(f"{Path(args[0]).name} fallito ({result.returncode})")
            return result.stdout.decode().strip() if result.stdout is not None else ""

    def git(self, *args):
        return self.run(*GIT, *args)

    def require_branch_tip(self):
        self.git("fetch", "--no-tags", "origin",
                 "refs/heads/ops/demo-vps:refs/remotes/origin/ops/demo-vps",
                 "refs/heads/main:refs/remotes/origin/main")
        if self.git("rev-parse", "refs/remotes/origin/ops/demo-vps") != self.release:
            raise RuntimeError("Il commit approvato non è più la testa di ops/demo-vps")
        try:
            self.git("merge-base", "--is-ancestor", "refs/remotes/origin/main", self.release)
        except RuntimeError as error:
            raise RuntimeError("Il commit approvato non contiene main. Rilanciare tutti i job.") from error

    def compose(self, *args, runtime):
        source = self.candidate
        vps = source / "scripts/demo/vps"
        extra = []
        if self.report_db:
            extra.extend(("-f", vps / REMOTE_FILE, "--profile", "rendicontazione-remota"))
        if self.qa:
            extra.extend(("-f", vps / "compose.collaudo.yml"))
        return self.run("docker", "compose", "--project-name", self.project, "--env-file", runtime,
                        "-f", source / "docker-compose.yml", "-f", source / "docker-compose.stato.yml",
                        "-f", vps / "compose.vps.yml", *extra, *args, timeout=900)

    def installed_compose(self, *args):
        return self.run(BASE / "compose", *args, timeout=900)

    def state(self, name):
        return self.run("docker", "inspect", "--format", "{{.State.Health.Status}}", f"{self.project}-{name}-1")

    def volume_db(self):
        return self.run("docker", "inspect", "--format",
                        '{{range .Mounts}}{{if eq .Destination "/var/lib/postgresql/data"}}{{.Name}}{{end}}{{end}}',
                        self.db_container)

    def db(self, *args, **kwargs):
        return self.run("docker", "exec", "-i", self.db_container, *args, **kwargs)

    def dump(self, database, path):
        with path.open("wb") as target:
            self.db("pg_dump", "-U", "picus", "-Fc", database, stdout=target)
        with path.open("rb") as dump:
            self.db("pg_restore", "--list", stdin=dump)

    def restore(self, database, path):
        with path.open("rb") as dump:
            self.db("pg_restore", "-U", "picus", "--exit-on-error", "--single-transaction",
                    "--no-owner", "--no-acl", "-d", database, stdin=dump, timeout=300)

    def env_file(self, path, database, report_db=None):
        keys = (b"PICUS_RELEASE=", b"PICUS_WEBAPP_RELEASE=", b"PICUS_VPS_DB_NAME=",
                b"PICUS_RENDICONTAZIONE_RELEASE=", b"PICUS_VPS_RENDICONTAZIONE_DB_NAME=")
        active = b"\n".join(line for line in RUNTIME.read_bytes().splitlines() if not line.startswith(keys))
        settings = f"\nPICUS_RELEASE={self.release}\nPICUS_VPS_DB_NAME={database}\n"
        if report_db:
            settings += f"PICUS_VPS_RENDICONTAZIONE_DB_NAME={report_db}\n"
        write(path, active + settings.encode())

    def prepare(self, database, runtime):
        self.run("/usr/bin/python3", "-B", self.candidate / "scripts/demo/vps/prepara-ruoli.py",
                 "--database", database, "--runtime-env", runtime, "--container", self.db_container)

    def apply_migrations(self, database, runtime):
        self.compose("run", "--rm", "--no-deps", "picus-migrazioni", runtime=runtime)
        path = self.candidate / "scripts/demo/vps/rollback-webapp.py"
        spec = importlib.util.spec_from_file_location("rollback_webapp", path)
        rollback = importlib.util.module_from_spec(spec)
        spec.loader.exec_module(rollback)
        rollback.verify_migrations(GIT, self.release, self.db_container, database)

    def public_status(self, path, expected, accept="text/html"):
        actual = self.run("curl", "--silent", "--show-error", "--max-time", "8", "--noproxy", "*",
                          "--resolve", f"{HOST}:443:127.0.0.1", "--output", "/dev/null",
                          "--write-out", "%{http_code}", "-H", f"Accept: {accept}", f"https://{HOST}{path}")
        if actual != str(expected):
            raise RuntimeError(f"{path}: HTTP {actual}, atteso {expected}")

    def status_maintenance_request(self, path, payload, expected):
        token = self.run("docker", "exec", f"{self.project}-picus-stato-1", "printenv", "STATO_GESTIONE_TOKEN")
        if not token:
            raise RuntimeError("Chiave di gestione dello stato assente")
        with closing(http.client.HTTPConnection("127.0.0.1", 8090, timeout=5)) as client:
            client.request("POST", path, json.dumps(payload), {
                "Authorization": f"Bearer {token}", "Content-Type": "application/json",
            })
            response = client.getresponse()
            body = response.read()
            if response.status != expected:
                raise RuntimeError(f"API di gestione dello stato: HTTP {response.status}")
        return json.loads(body)

    def open_status_maintenance(self, start):
        try:
            maintenance = self.status_maintenance_request("/gestione/manutenzioni", {
                "titolo": f"Rilascio della demo PICUS ({self.release[:8]})",
                "motivo": "Aggiornamento automatico della demo.",
                "componenti": ["picus", "rendicontazione"],
                "inizio": start.isoformat(),
                "fine": (start + timedelta(minutes=45)).isoformat(),
            }, 201)
            identifier = maintenance.get("id") if isinstance(maintenance, dict) else None
            if not isinstance(identifier, str) or not re.fullmatch(r"man-[0-9a-f-]{36}", identifier):
                raise ValueError("ID della manutenzione inatteso")
            return identifier
        except (OSError, ValueError, RuntimeError, http.client.HTTPException, subprocess.SubprocessError) as error:
            notice(f"Impossibile aprire la manutenzione nello storico: {error}")
            return None

    def close_status_maintenance(self, identifier, message):
        if identifier is None:
            return
        try:
            self.status_maintenance_request(f"/gestione/manutenzioni/{identifier}/chiusura", {"testo": message}, 200)
        except (OSError, ValueError, RuntimeError, http.client.HTTPException, subprocess.SubprocessError) as error:
            notice(f"Manutenzione {identifier} da chiudere nello storico: {error}")

    def finish_status_maintenance(self, identifier):
        if identifier is None:
            return
        try:
            self.status_maintenance_request(f"/gestione/manutenzioni/{identifier}/ripristino", {}, 200)
        except (OSError, ValueError, RuntimeError, http.client.HTTPException, subprocess.SubprocessError) as error:
            notice(f"Monitoraggio dopo il rilascio non confermato per {identifier}: {error}")
            self.close_status_maintenance(identifier, "Rilascio completato. La demo è di nuovo accessibile.")

    def caddy(self, verb, config):
        self.run("caddy", verb, "--config", config, "--adapter", "caddyfile")

    def validate_public_caddy(self, config, routes):
        if not re.search(r"^\s*@clientMcp\s+expression\s", routes.read_text(encoding="utf-8"), re.MULTILINE):
            self.caddy("validate", config)
            return

        adapted = json.loads(self.run("caddy", "adapt", "--config", config, "--adapter", "caddyfile", "--validate"))
        encoder = adapted.get("logging", {}).get("logs", {}).get("default", {}).get("encoder", {})
        fields = encoder.get("fields", {})
        for field, prefix in (("request>uri", "^/email/aperture/|"), ("request>headers>Referer", "")):
            expected = {"filter": "regexp", "regexp": f"({prefix}{MCP_LOG_QUERY})[^?&#]+", "value": "${1}REDACTED"}
            if encoder.get("format") != "filter" or fields.get(field) != expected:
                raise RuntimeError(f"Filtro Caddy dei log MCP mancante o diverso per {field}. "
                                   f"Aggiorna {CADDY} seguendo docs/deploy-demo/README.md e rilancia.")

    def wait_invites(self):
        # OpenRC restituisce il controllo prima che il server abbia aperto la porta.
        self.run("curl", "-fsS", "--max-time", "3", "--retry", "12", "--retry-connrefused",
                 "--retry-delay", "1", "--retry-max-time", "20", "http://127.0.0.1:8787/invito",
                 timeout=25)

    def maintenance_config(self):
        config = CADDY.read_text(encoding="utf-8")
        directive = f"import {INSTALLED}/Caddyfile.routes"
        if config.count(directive) != 1:
            raise RuntimeError("Import Caddy inatteso")
        routes = self.candidate / "scripts/demo/invites/Caddyfile.routes"
        proposed = self.work / "Caddyfile.candidato"
        write(proposed, config.replace(directive, f"import {routes}").encode())
        self.validate_public_caddy(proposed, routes)
        # La pagina è quella della release che si sta installando, così cambia con il resto della demo.
        page = self.candidate / MAINTENANCE_PAGE
        block = maintenance_block(page.read_text(encoding="utf-8") if page.is_file() else None)
        maintenance = self.work / "Caddyfile.manutenzione"
        write(maintenance, config.replace(directive, block).encode())
        self.caddy("validate", maintenance)
        return maintenance

    def build(self):
        archive = self.work / "source.tar"
        self.git("archive", "--format=tar", f"--output={archive}", self.release)
        self.candidate.mkdir()
        with tarfile.open(archive) as tar:
            tar.extractall(self.candidate, filter="data")
        archive.unlink()
        images = [("webapp", "Dockerfile"), ("stato", "servizio-stato/Dockerfile")]
        if self.report_db:
            images.append(("rendicontazione", "rendicontazione/Dockerfile"))
        for service, dockerfile in images:
            notice(f"Build immagine {service} dal commit approvato.")
            self.run("docker", "build", "--tag", f"{self.project}/{service}:{self.release}",
                     "--label", f"org.opencontainers.image.revision={self.release}",
                     "-f", self.candidate / dockerfile, self.candidate, timeout=900)

    def up(self, *services):
        self.installed_compose("up", "-d", "--wait", "--wait-timeout", "180", "--no-deps",
                               "--no-build", "--pull", "never", *services)

    def verify_webapp(self, port, runtime):
        args = ("config", "--format", "json")
        raw = self.installed_compose(*args) if runtime == RUNTIME else self.compose(*args, runtime=runtime)
        env = json.loads(raw)["services"]["picus-webapp"]["environment"]
        if env["PICUS_DB_USER"] != "picus_runtime":
            raise RuntimeError("Ruolo JDBC inatteso")
        if env["PICUS_RENDICONTAZIONE_REMOTA"] != str(bool(self.report_db)).lower():
            raise RuntimeError("La release cambierebbe la modalità di Rendicontazione")
        verify_login(port, env["PICUS_DEMO_PASSWORD"], bool(self.report_db))

    def restore_report(self, database, path):
        # Il proprietario del servizio deve poter applicare le proprie migrazioni Flyway.
        if self.qa:
            with (self.candidate / "scripts/db/crea-database-rendicontazione.sh").open("rb") as script:
                self.db("sh", stdin=script)
        else:
            self.db("createdb", "-U", "picus", "-O", "rendicontazione", database)
            self.db("psql", "-Xw", "-U", "picus", "-d", database, "-v", "ON_ERROR_STOP=1",
                    "-c", f'REVOKE ALL ON DATABASE "{database}" FROM PUBLIC')
        with path.open("rb") as dump:
            self.db("pg_restore", "-U", "picus", "--role=rendicontazione", "--no-owner", "--no-acl",
                    "--exit-on-error", "--single-transaction", "-d", database, stdin=dump, timeout=300)
        self.check_owner(database)

    def check_owner(self, database):
        valid = self.db("psql", "-XAtw", "-U", "picus", "-d", database, "-v", "ON_ERROR_STOP=1",
                        "-c", """SELECT datdba = 'rendicontazione'::regrole AND
                            NOT has_database_privilege('picus_runtime', oid, 'CONNECT') AND
                            NOT has_database_privilege('picus_migrator', oid, 'CONNECT') AND
                            to_regclass('public.schede') IS NOT NULL
                            FROM pg_database WHERE datname=current_database()""")
        if valid != "t":
            raise RuntimeError("Database o permessi della Rendicontazione inattesi")

    def inspect_service(self, name):
        data = json.loads(self.run("docker", "inspect", f"{self.project}-{name}-1"))[0]
        if not data["State"]["Running"] or data["Config"]["Labels"]["com.docker.compose.project"] != self.project:
            raise RuntimeError(f"Container inatteso o fermo: {name}")
        return data

    def check_pair(self, primary, report, runtime):
        args = ("config", "--format", "json")
        raw = self.installed_compose(*args) if runtime == RUNTIME else self.compose(*args, runtime=runtime)
        services = json.loads(raw)["services"]
        for name, prefix, database, role in (("picus-webapp", "PICUS", primary, "picus_runtime"),
                                             (REPORT, "RENDICONTAZIONE", report, "rendicontazione")):
            container = self.inspect_service(name)
            actual = dict(item.split("=", 1) for item in container["Config"]["Env"] if "=" in item)
            expected = services[name]["environment"]
            if (self.state(name) != "healthy" or container["Config"]["Image"] != services[name]["image"]
                    or actual.get(prefix + "_DB_URL") != JDBC + database
                    or actual.get(prefix + "_DB_USER") != role
                    or not actual.get(prefix + "_BROKER_URL")
                    or any(actual.get(key) != value for key, value in expected.items()
                           if key.startswith((prefix + "_DB_", prefix + "_BROKER_", "PICUS_RENDICONTAZIONE_",
                                              "PICUS_CHIAVE_INTERNA", "RENDICONTAZIONE_CHIAVE")))):
                raise RuntimeError(f"Immagine, stato o configurazione incoerente per {name}")
        web = services["picus-webapp"]["environment"]
        if (web["PICUS_RENDICONTAZIONE_REMOTA"] != "true" or primary == report
                or web["PICUS_RENDICONTAZIONE_URL"] != "http://picus-rendicontazione:8081"
                or web["PICUS_RENDICONTAZIONE_SCRITTURE_SOSPESE"] != "false"):
            raise RuntimeError("Passaggio di modalità incompleto o scritture sospese")
        self.check_owner(report)

    def broker_id(self):
        broker = self.inspect_service(BROKER)
        volumes = [v["Name"] for v in broker["Mounts"] if v["Destination"] == "/var/lib/rabbitmq"]
        if (volumes != [self.project + "_picus-broker-dati"] or self.state(BROKER) != "healthy"
                or broker["Config"]["Hostname"] != "picus-broker" or broker["HostConfig"]["PortBindings"]):
            raise RuntimeError("Volume, porte o stato di RabbitMQ inattesi")
        return broker["Id"]

    def check_events(self, port):
        # La readiness delle due JVM da sola non garantisce il recapito degli eventi.
        for _ in range(20):
            if self.state(BROKER) == "healthy":
                consumers = self.run("docker", "exec", f"{self.project}-{BROKER}-1",
                                     "rabbitmqctl", "-q", "list_queues", "-p", "picus", "name", "consumers",
                                     timeout=20)
                ready = {line.split()[0] for line in consumers.splitlines()
                         if re.fullmatch(r"\S+\s+[1-9]\d*", line)}
                if {"rendicontazione.utenze", "picus.rendicontazione"} <= ready:
                    if self.qa or report_up("127.0.0.1", port):
                        return
            time.sleep(2)
        raise RuntimeError("Consumatori RabbitMQ o sonda Rendicontazione non pronti")

    def rehearse_pair(self, database):
        # Il collaudo non deve consumare una coda della demo, pubblicare avvisi o
        # risolvere i nomi dei servizi reali. Anche ruoli e volumi sono temporanei.
        qa = copy(self)
        qa.project = f"picus-qa-{secrets.token_hex(8)}"
        qa.qa = True
        qa.report_db = "rendicontazione"
        runtime = self.work / "qa.env"
        primary, report = self.work / "qa.dump", self.work / "qa-report.dump"
        self.env_file(runtime, "picus", qa.report_db)

        def compose(*args):
            return qa.compose(*args, runtime=runtime)

        config = json.loads(compose("config", "--format", "json"))
        if (config["name"] != qa.project
                or any(not net.get("internal") or net.get("external") or not net["name"].startswith(qa.project + "_")
                       for net in config["networks"].values())
                or any(config["services"][name].get("ports") for name in
                       ("picus-webapp", "picus-db", REPORT, BROKER, "picus-sonda"))
                or any(v.get("external") or not v["name"].startswith(qa.project + "_")
                       for v in config["volumes"].values())):
            raise RuntimeError("Progetto di collaudo non isolato")
        up = ("up", "-d", "--wait", "--wait-timeout", "180", "--no-deps", "--no-build")
        try:
            self.dump(database, primary)
            self.dump(self.report_db, report)
            compose(*up, "picus-db", BROKER)
            qa.restore("picus", primary)
            qa.prepare("picus", runtime)
            qa.apply_migrations("picus", runtime)
            qa.restore_report(qa.report_db, report)
            compose(*up, "--pull", "never", REPORT, "picus-webapp")
            qa.check_pair("picus", qa.report_db, runtime)
            qa.check_events(8080)
            compose("run", "--rm", "--no-deps", "picus-sonda")
        finally:
            compose("down", "--volumes", "--timeout", "45")
            for path in (runtime, primary, report):
                path.unlink(missing_ok=True)
        notice("Collaudo isolato riuscito: due database, lettura Banco, sonda e consumatori RabbitMQ.")

    def rehearse(self, database):
        if self.report_db:
            return self.rehearse_pair(database)
        db = f"picus_cd_qa_{os.getpid()}"
        app = f"picus-cd-qa-{os.getpid()}"
        dump = self.work / "qa.dump"
        runtime = self.work / "qa.env"
        self.env_file(runtime, db)
        self.dump(database, dump)
        self.db("createdb", "-U", "picus", db)
        try:
            self.restore(db, dump)
            self.prepare(db, runtime)
            self.apply_migrations(db, runtime)
            self.compose("run", "-d", "--no-deps", "--name", app, "-p", "127.0.0.1:18083:8080",
                         "-e", "PICUS_MAIL_HOST=", "-e", "SPRING_MAIL_HOST=", "-e", "PICUS_FIREBASE_CREDENZIALI=",
                         "picus-webapp", runtime=runtime)
            self.run("timeout", "180", "sh", "-c",
                     'until curl -fsS --max-time 2 http://127.0.0.1:18083/actuator/health >/dev/null 2>&1; do sleep 2; done',
                     timeout=185)
            self.verify_webapp(18083, runtime)
        finally:
            if self.run("docker", "ps", "-aq", "--filter", f"name=^/{app}$"):
                self.run("docker", "rm", "-f", app)
            self.db("dropdb", "-U", "picus", "--if-exists", "--force", db)
            dump.unlink(missing_ok=True)
            runtime.unlink(missing_ok=True)
        notice("Collaudo su copia PostgreSQL riuscito: migrazioni, ruolo JDBC e accesso Banco.")

    def activate(self, previous, database):
        maintenance = self.maintenance_config()
        snapshot = Path(tempfile.mkdtemp(prefix="cd-", dir=BASE / "backups"))
        files = DEPLOY_FILES + ((BASE / REMOTE_FILE,) if self.report_db else ())
        backups = {path: snapshot / path.name for path in files}
        for path, saved in backups.items():
            shutil.copyfile(path, saved)
        write(snapshot / "commit-precedente", previous.encode() + b"\n")
        self.require_branch_tip()
        new_db = f"picus_cd_{self.release[:8]}_{os.getpid()}"
        new_report = f"rend_cd_{self.release[:8]}_{os.getpid()}" if self.report_db else None
        runtime = self.work / "live.env"
        self.env_file(runtime, new_db, new_report)
        if self.report_db:
            self.check_pair(database, self.report_db, RUNTIME)
            broker = self.broker_id()
            candidate = json.loads(self.compose("config", "--format", "json", runtime=runtime))["services"]
            installed = json.loads(self.installed_compose("config", "--format", "json"))["services"]
            if candidate[BROKER] != installed[BROKER]:
                raise RuntimeError("Aggiornare RabbitMQ separatamente dalla promozione dei database")
        # Scarica l'immagine configurata mentre la release precedente è ancora disponibile.
        self.compose("pull", "picus-db", runtime=runtime)
        volume = self.volume_db()
        if not volume:
            raise RuntimeError("Volume PostgreSQL non riconosciuto")
        invite_files = self.candidate / "scripts/demo/invites"
        gateway_changed = (INSTALLED / "gateway.py").read_bytes() != (invite_files / "gateway.py").read_bytes()
        services = SERVICES + (REPORT,) if self.report_db else SERVICES

        notice("Finestra di manutenzione e backup PostgreSQL a scritture ferme.")
        status_maintenance = None
        try:
            maintenance_started = datetime.now(timezone.utc)
            self.caddy("reload", maintenance)
            self.public_status("/invito", 503)
            status_maintenance = self.open_status_maintenance(maintenance_started)
            self.installed_compose("stop", "-t", "45", "picus-webapp")
            if self.report_db:
                self.installed_compose("stop", "-t", "45", REPORT)
                # Nessun ack dei candidati sulle code reali finché è ancora possibile
                # tornare ai database precedenti. Conservare container e volume del broker.
                self.run("docker", "stop", "-t", "60", broker)
                self.dump(self.report_db, snapshot / "rendicontazione.dump")
            dump = snapshot / "picus.dump"
            self.dump(database, dump)
            if self.report_db:
                self.restore_report(new_report, snapshot / "rendicontazione.dump")
            self.db("createdb", "-U", "picus", new_db)
            self.restore(new_db, dump)
            self.prepare(new_db, runtime)
            self.apply_migrations(new_db, runtime)
            self.git("checkout", "--detach", self.release)
            write(BASE / "compose", (SOURCE / "scripts/demo/vps/compose").read_bytes(), 0o750)
            write(BASE / "compose.vps.yml", (SOURCE / "scripts/demo/vps/compose.vps.yml").read_bytes(), 0o640)
            if self.report_db:
                write(BASE / REMOTE_FILE, (SOURCE / "scripts/demo/vps" / REMOTE_FILE).read_bytes(), 0o640)
            write(RUNTIME, runtime.read_bytes())
            self.up("picus-db")
            if self.volume_db() != volume:
                raise RuntimeError("Il volume PostgreSQL è cambiato")
            self.up(*services)
            if self.report_db:
                self.check_pair(new_db, new_report, RUNTIME)
            active = self.run("docker", "exec", f"{self.project}-picus-webapp-1", "printenv", "PICUS_DB_URL")
            if active != f"jdbc:postgresql://picus-db:5432/{new_db}":
                raise RuntimeError("La webapp non usa il database promosso")
            self.verify_webapp(8080, RUNTIME)
            for name in INVITE_FILES:
                path = INSTALLED / name
                data = (invite_files / name).read_bytes()
                if path.read_bytes() != data:
                    write(path, data, path.stat().st_mode & 0o777)
            if gateway_changed:
                self.run("rc-service", "picus-demo-invites", "restart")
            self.wait_invites()
            self.public_status("/stato/stato.json", 200, "application/json")
            self.validate_public_caddy(CADDY, INSTALLED / "Caddyfile.routes")
        except BaseException:
            notice("Ripristino della release precedente prima di riaprire l'accesso.")
            try:
                if self.report_db:
                    self.installed_compose("stop", "-t", "45", "picus-webapp", REPORT)
                self.git("checkout", "--detach", previous)
                for path, saved in backups.items():
                    write(path, saved.read_bytes(), path.stat().st_mode & 0o777)
                if gateway_changed:
                    self.run("rc-service", "picus-demo-invites", "restart")
                self.up("picus-db")
                if self.report_db:
                    self.run("docker", "start", broker)
                self.up(*services)
                if self.report_db:
                    self.check_pair(database, self.report_db, RUNTIME)
                    self.verify_webapp(8080, RUNTIME)
                    self.check_events(8080)
                self.wait_invites()
                self.caddy("reload", CADDY)
            except BaseException:
                self.close_status_maintenance(status_maintenance, "Ripristino della demo non riuscito.")
                raise
            self.close_status_maintenance(status_maintenance, "Rilascio annullato. Ripristinata la demo precedente.")
            raise

        # Da qui anche una consegna via RabbitMQ può scrivere nei nuovi database.
        # Non ripristinare più gli snapshot, nemmeno se la riapertura di Caddy fallisce.
        try:
            if self.report_db:
                self.run("docker", "start", broker)
                self.check_events(8080)
                if self.broker_id() != broker:
                    raise RuntimeError("RabbitMQ è cambiato durante il rilascio")
            self.caddy("reload", CADDY)
            self.public_status("/invito", 200)
            self.public_status("/login", 303)
            self.public_status("/stato/stato.json", 200, "application/json")
        except BaseException:
            self.close_status_maintenance(status_maintenance, "Rilascio interrotto durante la verifica di riapertura.")
            raise
        self.finish_status_maintenance(status_maintenance)
        runtime.unlink(missing_ok=True)
        notice(f"Release attiva: {self.release}. Backup: {snapshot}")

    def deploy(self):
        self.require_branch_tip()
        previous = self.git("rev-parse", "HEAD")
        if self.git("status", "--porcelain"):
            raise RuntimeError("Checkout VPS con modifiche locali")
        self.git("merge-base", "--is-ancestor", previous, self.release)
        self.public_status("/invito", 200)
        web = self.inspect_service("picus-webapp")
        env = dict(item.split("=", 1) for item in web["Config"]["Env"] if "=" in item)
        database = db_name(env["PICUS_DB_URL"])
        remote = remote_mode(RUNTIME)
        if env.get("PICUS_RENDICONTAZIONE_REMOTA") != str(remote).lower():
            raise RuntimeError("Modalità di Rendicontazione discordante fra runtime.env e webapp")
        if env.get("PICUS_RENDICONTAZIONE_SCRITTURE_SOSPESE") == "true":
            raise RuntimeError("Scritture sospese: completare il passaggio prima del rilascio")
        if remote:
            report = self.inspect_service(REPORT)
            settings = dict(item.split("=", 1) for item in report["Config"]["Env"] if "=" in item)
            self.report_db = db_name(settings["RENDICONTAZIONE_DB_URL"])
            self.check_pair(database, self.report_db, RUNTIME)
            self.broker_id()
            self.check_events(8080)
        if previous == self.release:
            # Un retry dopo la riapertura conferma la release senza cambiare il database.
            if f"PICUS_RELEASE={self.release}" not in RUNTIME.read_text().splitlines():
                raise RuntimeError("Checkout e runtime divergono")
            if any(line.startswith(("PICUS_WEBAPP_RELEASE=", "PICUS_RENDICONTAZIONE_RELEASE="))
                   for line in RUNTIME.read_text().splitlines()):
                raise RuntimeError("Rollback attivo: promuovere una nuova release")
            if any(self.state(service) != "healthy" for service in SERVICES):
                raise RuntimeError("Un servizio promosso non è sano")
            notice(f"Release già attiva: {self.release}")
            return
        self.build()
        self.rehearse(database)
        self.activate(previous, database)


def interrupted(signum, _frame):
    raise RuntimeError(f"Rilascio interrotto (segnale {signum})")


def main():
    if os.geteuid() != 0 or len(sys.argv) != 2 or not re.fullmatch(r"[a-f0-9]{40}", sys.argv[1]):
        sys.exit("Atteso lo SHA completo della release")
    os.umask(0o077)
    sys.dont_write_bytecode = True
    for signum in (signal.SIGHUP, signal.SIGTERM):
        signal.signal(signum, interrupted)
    with (BASE / ".release.lock").open("a") as lock:
        try:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
        except BlockingIOError:
            sys.exit("Un altro rilascio detiene il blocco")
        work = Path(tempfile.mkdtemp(prefix="cd-", dir=BASE))
        try:
            Release(sys.argv[1], work).deploy()
        except (OSError, ValueError, RuntimeError, subprocess.SubprocessError) as error:
            sys.exit(f"Rilascio interrotto ({error}). Log riservato: {work / 'deploy.log'}")
        else:
            shutil.rmtree(work)


if __name__ == "__main__":
    main()
