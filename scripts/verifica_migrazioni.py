#!/usr/bin/env python3
"""Controlla le migrazioni Flyway aggiunte rispetto a una revisione di base.

Applica docs/altro/convenzioni-migrazioni.md ai soli file nuovi in src/main/resources/db/migration:
nome del file, versione sopra l'ultima della base, nessuna modifica alle migrazioni esistenti,
nomi espliciti e conformi per vincoli e indici. Le `drop table` e `drop column` sono segnalate
come avviso, perché vanno descritte in docs/altro/aggiornamento-database.md.

Uso: python3 scripts/verifica_migrazioni.py --base <sha>
Esce con 1 se trova errori. Con GITHUB_ACTIONS impostata scrive le annotazioni di GitHub.
"""

import argparse
import os
import re
import subprocess
import sys

MIGRAZIONI = "src/main/resources/db/migration"
STORICHE = "src/main/resources/db/postgresql"
NOME_FILE = re.compile(r"^V(\d+)(?:_(\d+))?__[a-z0-9_]+\.sql$")
VERSIONE = re.compile(r"^V(\d+)(?:_(\d+))?__")
PREFISSI = {"check": "ck_", "unique": "uk_", "foreign key": "fk_", "references": "fk_", "primary key": "pk_"}
VINCOLO = re.compile(r"\b(check)\s*\(|\b(unique)\b|\b(foreign\s+key)\b|\b(references)\b|\b(primary\s+key)\b")
INDICE = re.compile(r"^\s*create\s+(unique\s+)?index\s+(?:concurrently\s+)?(?:if\s+not\s+exists\s+)?(\w+)?")
DISTRUTTIVA = re.compile(r"\bdrop\s+(table|column)\b")

problemi = 0


def git(*argomenti):
    return subprocess.run(["git", *argomenti], check=True, capture_output=True, text=True).stdout


def segnala(livello, file, riga, messaggio):
    global problemi
    if livello == "error":
        problemi += 1
    if os.environ.get("GITHUB_ACTIONS") == "true":
        print(f"::{livello} file={file},line={riga}::{messaggio}")
    else:
        print(f"{file}:{riga}: {'errore' if livello == 'error' else 'avviso'}: {messaggio}")


def versione(nome):
    trovata = VERSIONE.match(nome)
    return (int(trovata.group(1)), int(trovata.group(2) or 0)) if trovata else None


def senza_commenti_e_stringhe(testo):
    """Sostituisce commenti e stringhe con spazi, conservando posizioni e a capo."""
    risultato = []
    i = 0
    while i < len(testo):
        if testo.startswith("--", i):
            fine = testo.find("\n", i)
            fine = len(testo) if fine < 0 else fine
            risultato.append(" " * (fine - i))
            i = fine
        elif testo.startswith("/*", i):
            fine = testo.find("*/", i + 2)
            fine = len(testo) if fine < 0 else fine + 2
            risultato.append(re.sub(r"[^\n]", " ", testo[i:fine]))
            i = fine
        elif testo[i] == "'":
            fine = i + 1
            while fine < len(testo) and not (testo[fine] == "'" and not testo.startswith("''", fine)):
                fine += 2 if testo.startswith("''", fine) else 1
            risultato.append("'" + re.sub(r"[^\n]", " ", testo[i + 1:fine]) + "'")
            i = fine + 1
        else:
            risultato.append(testo[i])
            i += 1
    return "".join(risultato).lower()


def clausole(testo):
    """Divide il testo in clausole: istruzioni separate da `;` e definizioni separate da virgole.

    Una virgola separa due clausole quando sta al livello di parentesi in cui la clausola è iniziata,
    come tra le colonne di una `create table` o tra le azioni di una `alter table`.
    """
    inizio, profondita, base = 0, 0, [0]
    for i, carattere in enumerate(testo):
        if carattere == "(":
            profondita += 1
            if re.search(r"\b(table\s+\w+|exists\s+\w+)\s*$", testo[inizio:i]):
                yield inizio, i + 1
                inizio = i + 1
                base.append(profondita)
        elif carattere == ")":
            if profondita == base[-1] and len(base) > 1:
                yield inizio, i
                inizio = i + 1
                base.pop()
            profondita -= 1
        elif carattere in ",;" and profondita == base[-1]:
            yield inizio, i
            inizio = i + 1
            if carattere == ";":
                base, profondita = [0], 0
    yield inizio, len(testo)


def controlla_contenuto(file, testo):
    pulito = senza_commenti_e_stringhe(testo)
    riga = lambda posizione: pulito.count("\n", 0, posizione) + 1
    for inizio, fine in clausole(pulito):
        clausola = pulito[inizio:fine]
        indice = INDICE.match(clausola)
        if indice:
            prefissi = ("ix_", "uk_") if indice.group(1) else ("ix_",)
            nome = indice.group(2)
            if not nome or nome == "on" or not nome.startswith(prefissi):
                segnala("error", file, riga(inizio + len(clausola) - len(clausola.lstrip())),
                        f"indice senza nome conforme ({' o '.join(prefissi)}<tabella>_<colonne>): {nome if nome and nome != 'on' else 'assente'}")
            continue
        # Una colonna può dichiarare più vincoli: ognuno prende il `constraint <nome>` che lo precede
        # dopo il vincolo precedente, altrimenti è senza nome.
        nomi = [(trovato.start(), trovato.group(1)) for trovato in re.finditer(r"\bconstraint\s+(\w+)", clausola)]
        dopo = 0
        for trovato in VINCOLO.finditer(clausola):
            tipo = re.sub(r"\s+", " ", next(g for g in trovato.groups() if g))
            posizione = riga(inizio + trovato.start())
            nome = next((n for p, n in reversed(nomi) if dopo <= p < trovato.start()), None)
            dopo = trovato.end()
            if nome is None:
                if tipo != "primary key":
                    segnala("error", file, posizione,
                            f"vincolo {tipo} senza nome: usare constraint {PREFISSI[tipo]}<tabella>_<...>")
            elif not nome.startswith(PREFISSI[tipo]):
                segnala("error", file, posizione,
                        f"il vincolo {tipo} si chiama {nome}: il nome inizia con {PREFISSI[tipo]}")
            if tipo == "foreign key":
                break  # la references che segue appartiene allo stesso vincolo
    for trovato in DISTRUTTIVA.finditer(pulito):
        segnala("warning", file, riga(trovato.start()),
                f"drop {trovato.group(1)}: elimina dati, va descritta in docs/altro/aggiornamento-database.md")


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--base", required=True, help="revisione con cui confrontare (per esempio la base della PR)")
    base = parser.parse_args().base

    cambiati = git("diff", "--no-renames", "--name-status", base, "HEAD", "--", MIGRAZIONI, STORICHE).splitlines()
    esistenti = [os.path.basename(p) for p in git("ls-tree", "-r", "--name-only", base, "--", MIGRAZIONI, STORICHE).split()]
    massima = max((v for v in map(versione, esistenti) if v), default=(0, 0))

    for voce in cambiati:
        stato, percorso = voce.split("\t", 1)
        nome = os.path.basename(percorso)
        if stato != "A":
            segnala("error", percorso, 1, "una migrazione già presente sulla base non si modifica, rinomina o cancella: "
                                          "serve una nuova versione")
            continue
        if percorso.startswith(STORICHE + "/"):
            segnala("error", percorso, 1, f"{STORICHE} contiene solo versioni storiche: usare {MIGRAZIONI}")
            continue
        if not NOME_FILE.match(nome):
            segnala("error", percorso, 1, "il nome segue V<numero>__<descrizione_in_minuscolo>.sql")
        elif versione(nome) <= massima:
            segnala("error", percorso, 1, f"la versione deve superare V{massima[0]}, l'ultima della base: "
                                          "rinumerare sopra l'ultima versione di main")
        with open(percorso, encoding="utf-8") as sorgente:
            controlla_contenuto(percorso, sorgente.read())

    nuove = sum(1 for v in cambiati if v.startswith("A\t"))
    print(f"Migrazioni nuove controllate: {nuove}; errori: {problemi}.")
    return 1 if problemi else 0


if __name__ == "__main__":
    sys.exit(main())
