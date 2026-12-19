#!/usr/bin/env python3
"""Ripristina le immagini applicative compatibili, mai i database o le code."""
import argparse
import fcntl
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import zlib


def command(*args, env=None):
    # Compose configuration and Docker inspect include credentials. Never forward their output on error.
    result = subprocess.run(args, env=env, capture_output=True, text=True)
    if result.returncode:
        raise RuntimeError(f"Comando {Path(args[0]).name} fallito (esito {result.returncode})")
    return result.stdout.strip()


def sha(value):
    if not re.fullmatch(r"[a-f0-9]{40}", value):
        raise argparse.ArgumentTypeError("Usare lo SHA completo della release")
    return value


def atomic_write(path, data):
    stat = path.stat()
    fd, name = tempfile.mkstemp(dir=path.parent, prefix=".rollback-webapp-")
    try:
        with os.fdopen(fd, "wb") as stream:
            os.fchown(stream.fileno(), stat.st_uid, stat.st_gid)
            os.fchmod(stream.fileno(), stat.st_mode & 0o777)
            stream.write(data)
            stream.flush()
            os.fsync(stream.fileno())
        os.replace(name, path)
    finally:
        Path(name).unlink(missing_ok=True)


def verify_migrations(git, commit, db_cid, db_name, *, report=False):
    root = ("rendicontazione/" if report else "") + "src/main/resources/db"
    paths = command(*git, "ls-tree", "-r", "--name-only", commit, "--",
                    root + "/migration", root + "/postgresql").splitlines()
    expected = []
    for path in paths:
        filename = Path(path).name
        match = re.fullmatch(r"V([0-9]+(?:[._][0-9]+)*)__.+\.sql", filename)
        if not match:
            raise RuntimeError("Migrazione non riconosciuta. Verificare la compatibilità dello schema")
        # Flyway's checksum for versioned SQL is a signed CRC32 over UTF-8 lines without their terminators.
        sql = subprocess.check_output([*git, "show", f"{commit}:{path}"]).decode("utf-8-sig")
        checksum = zlib.crc32(sql.replace("\r", "").replace("\n", "").encode("utf-8"))
        signed = checksum if checksum < 2**31 else checksum - 2**32
        expected.append(f"{match[1].replace('_', '.')}|{filename}|{signed}|SQL|t")
    history = command("docker", "exec", "-e", "PGOPTIONS=-c default_transaction_read_only=on", db_cid,
                      "psql", "-XAtw", "-v", "ON_ERROR_STOP=1", "-U", "picus", "-d", db_name,
                      "-c", "select version, script, checksum, type, success from public.flyway_schema_history")
    if not expected or sorted(history.splitlines()) != sorted(expected):
        raise RuntimeError("Lo storico Flyway attivo diverge dalle versioni e dai checksum della release")


def change(base, current, previous, check_only, include_report=False):
    runtime = base / "runtime.env"
    original = runtime.read_bytes()
    compose = str(base / "compose")
    env = os.environ.copy()
    # Keep runtime.env authoritative, including when invoked from an operator shell.
    for key in list(env):
        if key.startswith(("PICUS_", "SPRING_", "COMPOSE_", "STATO_", "RENDICONTAZIONE_", "DOCKER_")):
            del env[key]

    def compose_cmd(*args, overrides=None):
        return command(compose, *args, env={**env, **(overrides or {})})

    def config(overrides=None):
        raw = compose_cmd("config", "--format", "json", overrides=overrides)
        return json.loads(raw)["services"]

    def running(name):
        cid = compose_cmd("ps", "-q", name)
        if not cid or "\n" in cid:
            raise RuntimeError(f"Atteso un solo container per {name}")
        return json.loads(command("docker", "inspect", cid))[0]

    def image_id(ref):
        return command("docker", "image", "inspect", "--format", "{{.Id}}", ref)

    before = config()
    service = before["picus-webapp"]
    remote = service["environment"]["PICUS_RENDICONTAZIONE_REMOTA"] == "true"
    if include_report != remote:
        raise RuntimeError("Usare --con-rendicontazione solo e sempre con il servizio separato attivo")
    overrides = {"PICUS_WEBAPP_RELEASE": previous}
    images = {"picus-webapp": "picus-demo/webapp:"}
    if remote:
        overrides["PICUS_RENDICONTAZIONE_RELEASE"] = previous
        images["picus-rendicontazione"] = "picus-demo/rendicontazione:"
    after = config(overrides)
    identifiers = {}
    for name, prefix in images.items():
        if before[name]["image"] != prefix + current or after[name]["image"] != prefix + previous:
            raise RuntimeError("Le immagini Compose non corrispondono alle release richieste")
        after[name]["image"] = before[name]["image"]
        identifiers[name] = {sha: image_id(prefix + sha) for sha in (current, previous)}
    if after != before:
        raise RuntimeError("Il rollback cambierebbe la configurazione oltre alle immagini applicative")

    db_url = service["environment"]["PICUS_DB_URL"]
    if not re.fullmatch(r"jdbc:postgresql://picus-db:5432/[A-Za-z0-9_]+", db_url):
        raise RuntimeError("Database attivo non riconosciuto")
    db_cid = compose_cmd("ps", "-q", "picus-db")
    if not db_cid:
        raise RuntimeError("Container PostgreSQL non disponibile")
    if remote:
        report_url = before["picus-rendicontazione"]["environment"]["RENDICONTAZIONE_DB_URL"]
        if report_url == db_url or not re.fullmatch(r"jdbc:postgresql://picus-db:5432/[a-z][a-z0-9_]{0,62}", report_url):
            raise RuntimeError("Database separato non riconosciuto")
        broker = running("picus-broker")["Id"]

    def verify(release):
        if compose_cmd("ps", "-q", "picus-db") != db_cid:
            raise RuntimeError("Istanza del database diversa dalle attese")
        for name in images:
            state = running(name)
            observed = dict(entry.split("=", 1) for entry in state["Config"]["Env"] if "=" in entry)
            keys = ("PICUS_DB_", "SPRING_FLYWAY_", "SPRING_DATASOURCE_", "PICUS_RENDICONTAZIONE_",
                    "PICUS_BROKER_URL", "PICUS_CHIAVE_INTERNA", "RENDICONTAZIONE_")
            if (state["Image"] != identifiers[name][release] or state["State"]["Health"]["Status"] != "healthy"
                    or any(observed.get(k) != v for k, v in before[name]["environment"].items() if k.startswith(keys))):
                raise RuntimeError(f"Immagine, salute o connessione inattesa per {name}")
        if remote:
            state = running("picus-broker")
            if state["Id"] != broker or state["State"]["Health"]["Status"] != "healthy":
                raise RuntimeError("RabbitMQ diverso o non pronto")
            endpoint = compose_cmd("port", "picus-webapp", "8080")
            if not re.fullmatch(r"127\.0\.0\.1:[0-9]+", endpoint):
                raise RuntimeError("Porta della webapp inattesa")
            command("curl", "--noproxy", "*", "-fsS", "--max-time", "8", "--retry", "5",
                    "--retry-max-time", "35", f"http://{endpoint}/actuator/rendicontazione")

    verify(current)
    git = ("git", "-C", str(base / "source"))
    command(*git, "merge-base", "--is-ancestor", previous, current)
    if command(*git, "diff", "--name-only", previous, current, "--", "src/main/resources/db",
               ":(glob)**/PreflightMigrazioni*.java"):
        raise RuntimeError("Migrazioni o callback di preflight diverse fra le release")
    verify_migrations(git, current, db_cid, db_url.rsplit("/", 1)[-1])
    if remote:
        if command(*git, "diff", "--name-only", previous, current, "--", "rendicontazione/src/main/resources/db"):
            raise RuntimeError("Migrazioni della Rendicontazione diverse fra le release")
        verify_migrations(git, current, db_cid, report_url.rsplit("/", 1)[-1], report=True)
    print("Preflight riuscito. Stesso database e ruolo, versioni e checksum Flyway verificati.", flush=True)
    if check_only:
        return
    keys = tuple((key + "=").encode() for key in overrides)
    data = b"".join(line for line in original.splitlines(keepends=True) if not line.startswith(keys))
    data = data.rstrip(b"\r\n") + b"\n" + b"".join(key + previous.encode("ascii") + b"\n" for key in keys)
    if runtime.read_bytes() != original:
        raise RuntimeError("runtime.env modificato durante la preparazione")
    atomic_write(runtime, data)
    args = ("up", "-d", "--wait", "--wait-timeout", "180", "--no-deps", "--no-build",
            "--pull", "never", *images)
    try:
        compose_cmd(*args)
        verify(previous)
    except BaseException:
        if runtime.read_bytes() != data:
            raise RuntimeError("Configurazione modificata in parallelo. Verificare prima di riattivare")
        atomic_write(runtime, original)
        compose_cmd(*args)
        verify(current)
        raise
    print(f"Immagini verificate alla release {previous}. Container PostgreSQL e database invariati.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("attuale", type=sha)
    parser.add_argument("precedente", type=sha)
    parser.add_argument("--base", type=Path, default=Path("/opt/picus-demo"))
    parser.add_argument("--check", action="store_true", help="Verifica i prerequisiti senza ricreare la webapp")
    parser.add_argument("--con-rendicontazione", action="store_true",
                        help="Ripristina insieme webapp e servizio separato sui database correnti")
    args = parser.parse_args()
    if args.attuale == args.precedente:
        parser.error("Le due release devono essere diverse")
    try:
        with (args.base / ".release.lock").open("a") as lock:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            change(args.base, args.attuale, args.precedente, args.check, args.con_rendicontazione)
    except (OSError, ValueError, RuntimeError) as error:
        parser.exit(1, f"Rollback interrotto: {error}\n")


if __name__ == "__main__":
    main()
