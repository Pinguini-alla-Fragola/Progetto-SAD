#!/usr/bin/env python3
"""Controlla che i file copiati da PICUS nel servizio di rendicontazione restino uguali agli originali.

Il servizio non dipende dal monolite (ADR-014), quindi regole, export e modelli Excel vivono in due copie. Il confronto
ignora commenti, package e import. I file che divergono per scelta stanno in copie-diverse.txt: un nome in più o in
meno passa da una review.
"""

import argparse
import re
import sys
from pathlib import Path

ORIGINALI = tuple(Path("src/main/java/it/unina/picus") / modulo for modulo in ("shared", "monitoraggio"))
SERVIZIO = Path("rendicontazione/src/main/java/it/unina/picus/rendicontazione")
MODELLI = Path("src/main/resources/modelli/monitoraggio")
DIVERSI = Path("scripts/rendicontazione/copie-diverse.txt")

# Le stringhe vanno riconosciute prima dei commenti: "/api/**" non ne apre uno.
STRINGA_O_COMMENTO = re.compile(
    r'"""(?:\\.|[^\\])*?"""|"(?:\\.|[^"\\\n])*"|\'(?:\\.|[^\'\\\n])*\'|/\*.*?\*/|//[^\n]*', re.DOTALL)


def codice(file: Path) -> list[str]:
    """Restituisce le righe di codice, senza commenti, package, import e righe vuote."""
    testo = STRINGA_O_COMMENTO.sub(
        lambda trovato: " " if trovato[0].startswith("/") else trovato[0], file.read_text(encoding="utf-8"))
    righe = (" ".join(riga.split()) for riga in testo.splitlines())
    return [riga for riga in righe if riga and not re.match(r"(package|import)\s", riga)]


def classi_diverse(radice: Path) -> set[str]:
    """Restituisce i nomi dei file del servizio che non sono più uguali a nessun omonimo di PICUS."""
    originali: dict[str, list[Path]] = {}
    for cartella in ORIGINALI:
        for file in (radice / cartella).rglob("*.java"):
            originali.setdefault(file.name, []).append(file)
    return {copia.name for copia in (radice / SERVIZIO).rglob("*.java")
            if copia.name != "package-info.java" and copia.name in originali
            and all(codice(copia) != codice(originale) for originale in originali[copia.name])}


def errori(radice: Path) -> list[str]:
    """Restituisce un messaggio per ogni copia non allineata."""
    ammessi = set((radice / DIVERSI).read_text(encoding="utf-8").split())
    diverse = classi_diverse(radice)
    trovati = [f"{nome}: la copia nel servizio di rendicontazione non è più uguale all'originale di PICUS."
               for nome in sorted(diverse - ammessi)]
    trovati += [f"{nome}: non diverge più da un originale di PICUS, toglilo da {DIVERSI.as_posix()}."
                for nome in sorted(ammessi - diverse)]
    modelli, copie = (
        {file.name: file.read_bytes() for file in (radice / base / MODELLI).glob("*.xlsx")}
        for base in ("", "rendicontazione"))
    trovati += [f"{nome}: il modello Excel non è uguale nelle due copie."
                for nome in sorted(modelli.keys() | copie.keys()) if modelli.get(nome) != copie.get(nome)]
    return trovati


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--radice", type=Path, default=Path(__file__).resolve().parents[1])
    trovati = errori(parser.parse_args().radice)
    for errore in trovati:
        print(errore, file=sys.stderr)
    if not trovati:
        print("Copie del servizio di rendicontazione allineate.")
    return 1 if trovati else 0


if __name__ == "__main__":
    raise SystemExit(main())
