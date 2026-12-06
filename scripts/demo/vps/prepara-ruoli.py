#!/usr/bin/env python3
"""Prepara i ruoli di un database PICUS prima del job Compose picus-migrazioni."""

import argparse
import base64
import hashlib
import hmac
import os
from pathlib import Path
import re
import secrets
import subprocess
import tempfile


def credenziali(path):
    if path.is_symlink() or path.stat().st_mode & 0o077:
        raise SystemExit("Il file di ambiente deve essere privato e non essere un link.")
    content = path.read_text()
    values = {}
    additions = []
    for key in ("PICUS_VPS_APP_PASSWORD", "PICUS_VPS_MIGRATION_PASSWORD"):
        matches = re.findall(rf"^{key}=(.*)$", content, re.MULTILINE)
        if matches:
            if len(matches) != 1 or not re.fullmatch(r"[a-zA-Z0-9_-]{32,128}", matches[0]):
                raise SystemExit(f"Valore duplicato o formato non valido per {key}.")
            values[key] = matches[0]
        else:
            values[key] = secrets.token_urlsafe(36)
            additions.append(f"{key}={values[key]}")
    if additions:
        # Salvare prima i segreti rende recuperabile anche un primo tentativo SQL interrotto.
        with tempfile.NamedTemporaryFile(mode="w", dir=path.parent, delete=False) as tmp:
            try:
                tmp.write(content.rstrip("\n") + "\n" + "\n".join(additions) + "\n")
                tmp.flush()
                os.fsync(tmp.fileno())
                os.replace(tmp.name, path)
            finally:
                Path(tmp.name).unlink(missing_ok=True)
    return values


def verificatore(password):
    # PostgreSQL accetta direttamente un verificatore SCRAM. Nessuna password nel testo SQL.
    rounds = 4096
    salt = secrets.token_bytes(16)
    salted = hashlib.pbkdf2_hmac("sha256", password.encode("ascii"), salt, rounds)
    stored = hashlib.sha256(hmac.digest(salted, b"Client Key", "sha256")).digest()
    server = hmac.digest(salted, b"Server Key", "sha256")
    def encode(value):
        return base64.b64encode(value).decode("ascii")

    return f"SCRAM-SHA-256${rounds}:{encode(salt)}${encode(stored)}:{encode(server)}"


def sql_ruolo(role, password):
    # Nomi interni costanti, nessun identificatore proveniente dagli argomenti.
    marker = "Ruolo dedicato della demo PICUS"
    return f"""
DO $$
BEGIN
    IF NOT EXISTS (SELECT FROM pg_roles WHERE rolname='{role}') THEN
        CREATE ROLE {role} LOGIN;
        COMMENT ON ROLE {role} IS '{marker}';
    END IF;
    IF NOT EXISTS (
        SELECT FROM pg_roles r WHERE rolname='{role}' AND rolcanlogin AND NOT rolsuper
        AND NOT rolcreatedb AND NOT rolcreaterole AND NOT rolreplication AND NOT rolbypassrls
        AND shobj_description(r.oid,'pg_authid')='{marker}'
        AND NOT EXISTS (SELECT FROM pg_auth_members m WHERE m.member=r.oid)
    ) THEN
        RAISE EXCEPTION 'Ruolo {role} preesistente non compatibile con la demo';
    END IF;
END $$;
ALTER ROLE {role} PASSWORD '{verificatore(password)}';
"""


def prepara_database(container, database, keys):
    sql = "BEGIN;\n"
    sql += sql_ruolo("picus_runtime", keys["PICUS_VPS_APP_PASSWORD"])
    sql += sql_ruolo("picus_migrator", keys["PICUS_VPS_MIGRATION_PASSWORD"])
    sql += r"""
DO $$
BEGIN
    IF EXISTS (SELECT FROM pg_tables WHERE schemaname='public')
       AND (to_regclass('public.flyway_schema_history') IS NULL OR to_regclass('public.utenze_account') IS NULL) THEN
        RAISE EXCEPTION 'Il database selezionato non sembra un database PICUS';
    END IF;
END $$;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
GRANT USAGE ON SCHEMA public TO picus_runtime;
GRANT USAGE, CREATE ON SCHEMA public TO picus_migrator;
SELECT format('GRANT CONNECT ON DATABASE %I TO picus_runtime,picus_migrator', current_database()) \gexec
-- Un dump preesistente ha tabelle possedute dal vecchio ruolo di bootstrap.
-- Limitare il cambio di proprietà al solo schema applicativo in questo DB.
SELECT format('ALTER TABLE %I.%I OWNER TO picus_migrator', n.nspname, c.relname)
FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
WHERE n.nspname='public' AND c.relkind IN ('r','p') AND c.relowner='picus'::regrole \gexec
SELECT format('ALTER SEQUENCE %I.%I OWNER TO picus_migrator', n.nspname, c.relname)
FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
WHERE n.nspname='public' AND c.relkind='S' AND c.relowner='picus'::regrole \gexec
-- La webapp usa i registri demo. Solo il ruolo delle migrazioni può crearli.
CREATE SCHEMA IF NOT EXISTS picus_demo AUTHORIZATION picus_migrator;
ALTER SCHEMA picus_demo OWNER TO picus_migrator;
REVOKE CREATE ON SCHEMA picus_demo FROM PUBLIC;
SELECT format('ALTER TABLE picus_demo.%I OWNER TO picus_migrator', tablename)
FROM pg_tables
WHERE schemaname='picus_demo' AND tableowner='picus'
  AND tablename IN ('fixture', 'credenziali', 'account_di_prova') \gexec
DO $$
BEGIN
    IF has_schema_privilege('picus_runtime','public','CREATE')
       OR has_schema_privilege('picus_runtime','picus_demo','CREATE')
       OR has_database_privilege('picus_runtime', current_database(),'CREATE')
       OR EXISTS (SELECT FROM pg_class c JOIN pg_namespace n ON n.oid=c.relnamespace
            WHERE n.nspname='public' AND c.relkind IN ('r','p','S') AND c.relowner <> 'picus_migrator'::regrole) THEN
        RAISE EXCEPTION 'Proprietà o privilegi inattesi nello schema public';
    END IF;
END $$;
COMMIT;
"""
    result = subprocess.run(
        ["docker", "exec", "-i", container, "psql", "-X", "-q", "-v", "ON_ERROR_STOP=1",
         "-U", "picus", "-d", database],
        input=sql, capture_output=True, encoding="utf-8",
    )
    if result.returncode:
        # psql può includere nella diagnostica la riga SQL. Mostrare soltanto il messaggio.
        errors = [l for l in result.stderr.splitlines() if l.startswith(("ERROR:", "FATAL:"))]
        safe = re.sub(r"SCRAM-SHA-256\$\S+", "[omesso]", " ".join(errors))
        raise SystemExit("Preparazione PostgreSQL interrotta. " + safe)


def main():
    import fcntl

    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--database", required=True, help="Nome del DB nuovo o già inizializzato da PICUS")
    parser.add_argument("--runtime-env", type=Path, default=Path("/opt/picus-demo/runtime.env"))
    parser.add_argument("--container", default="picus-demo-picus-db-1")
    args = parser.parse_args()
    if not re.fullmatch("[a-z][a-z0-9_]{0,62}", args.database) or args.database in (
        "postgres", "template0", "template1"
    ):
        parser.error("Selezionare un database applicativo.")
    os.umask(0o077)
    with (args.runtime_env.parent / ".ruoli-database.lock").open("a") as lock:
        fcntl.flock(lock, fcntl.LOCK_EX)
        keys = credenziali(args.runtime_env)
        prepara_database(args.container, args.database, keys)
        print(f"Ruoli preparati per {args.database}. Eseguire il job picus-migrazioni.")


if __name__ == "__main__":
    main()
