#!/usr/bin/env python3
"""Revert only the web image. Preserve the active database and the other services."""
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


def verify_migrations(git, commit, db_cid, db_name):
    paths = command(*git, "ls-tree", "-r", "--name-only", commit, "--",
                    "src/main/resources/db/migration", "src/main/resources/db/postgresql").splitlines()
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


def change(base, current, previous, check_only):
    runtime = base / "runtime.env"
    original = runtime.read_bytes()
    compose = str(base / "compose")
    env = os.environ.copy()
    # Keep runtime.env authoritative, including when invoked from an operator shell.
    for key in list(env):
        if key.startswith(("PICUS_", "SPRING_", "COMPOSE_", "STATO_")):
            del env[key]

    def compose_cmd(*args, overrides=None):
        return command(compose, *args, env={**env, **(overrides or {})})

    def config(overrides=None):
        raw = compose_cmd("config", "--format", "json", overrides=overrides)
        return json.loads(raw)["services"]

    def running():
        cid = compose_cmd("ps", "-q", "picus-webapp")
        if not cid or "\n" in cid:
            raise RuntimeError("Attesa una sola webapp in esecuzione")
        return json.loads(command("docker", "inspect", cid))[0]

    def image_id(ref):
        return command("docker", "image", "inspect", "--format", "{{.Id}}", ref)

    before = config()
    after = config({"PICUS_WEBAPP_RELEASE": previous})
    service = before["picus-webapp"]
    prefix = "picus-demo/webapp:"
    if service["image"] != prefix + current or after["picus-webapp"]["image"] != prefix + previous:
        raise RuntimeError("Le immagini Compose non corrispondono alle release richieste")
    after["picus-webapp"]["image"] = service["image"]
    if after != before:
        raise RuntimeError("Il rollback cambierebbe la configurazione oltre all’immagine webapp")

    db_url = service["environment"]["PICUS_DB_URL"]
    if not re.fullmatch(r"jdbc:postgresql://picus-db:5432/[A-Za-z0-9_]+", db_url):
        raise RuntimeError("Database attivo non riconosciuto")
    current_id = image_id(prefix + current)
    target_id = image_id(prefix + previous)
    db_cid = compose_cmd("ps", "-q", "picus-db")
    if not db_cid:
        raise RuntimeError("Container PostgreSQL non disponibile")
    db_keys = [key for key in service["environment"] if
               key.startswith(("PICUS_DB_", "SPRING_FLYWAY_", "SPRING_DATASOURCE_"))]

    def verify(expected_id):
        state = running()
        # Docker può conservare il solo nome delle variabili Compose facoltative senza valore.
        observed = dict(entry.split("=", 1) for entry in state["Config"]["Env"] if "=" in entry)
        if (state["Image"] != expected_id or
                any(observed.get(key) != service["environment"][key] for key in db_keys) or
                compose_cmd("ps", "-q", "picus-db") != db_cid):
            raise RuntimeError("Immagine, connessione o istanza del database diverse dalle attese")

    verify(current_id)
    git = ("git", "-C", str(base / "source"))
    command(*git, "merge-base", "--is-ancestor", previous, current)
    if command(*git, "diff", "--name-only", previous, current, "--", "src/main/resources/db",
               ":(glob)**/PreflightMigrazioni*.java"):
        raise RuntimeError("Migrazioni o callback di preflight diverse fra le release")
    verify_migrations(git, current, db_cid, db_url.rsplit("/", 1)[-1])
    print("Preflight riuscito. Stesso database e ruolo, versioni e checksum Flyway verificati.", flush=True)
    if check_only:
        return
    data = b"".join(line for line in original.splitlines(keepends=True)
                    if not line.startswith(b"PICUS_WEBAPP_RELEASE="))
    data = data.rstrip(b"\r\n") + b"\nPICUS_WEBAPP_RELEASE=" + previous.encode("ascii") + b"\n"
    if runtime.read_bytes() != original:
        raise RuntimeError("runtime.env modificato durante la preparazione")
    atomic_write(runtime, data)
    args = ("up", "-d", "--wait", "--wait-timeout", "180", "--no-deps", "--no-build",
            "--pull", "never", "picus-webapp")
    try:
        compose_cmd(*args)
        verify(target_id)
    except BaseException:
        if runtime.read_bytes() != data:
            raise RuntimeError("Configurazione modificata in parallelo. Verificare prima di riattivare")
        atomic_write(runtime, original)
        compose_cmd(*args)
        verify(current_id)
        raise
    print(f"Webapp verificata alla release {previous}. Container PostgreSQL e database invariati.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("attuale", type=sha)
    parser.add_argument("precedente", type=sha)
    parser.add_argument("--base", type=Path, default=Path("/opt/picus-demo"))
    parser.add_argument("--check", action="store_true", help="Verifica i prerequisiti senza ricreare la webapp")
    args = parser.parse_args()
    if args.attuale == args.precedente:
        parser.error("Le due release devono essere diverse")
    try:
        with (args.base / ".release.lock").open("a") as lock:
            fcntl.flock(lock, fcntl.LOCK_EX | fcntl.LOCK_NB)
            change(args.base, args.attuale, args.precedente, args.check)
    except (OSError, ValueError, RuntimeError) as error:
        parser.exit(1, f"Rollback interrotto: {error}\n")


if __name__ == "__main__":
    main()
