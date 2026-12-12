#!/usr/bin/env python3
"""Rigenera src/main/resources/static/js/vendor/d3-geo.js dai pacchetti npm ufficiali, con versioni e hash bloccati.

Il file vendorizzato è il modulo ES che la mappa importa senza bundler: d3-array e d3-geo nelle loro build minificate
ufficiali, con l'involucro UMD sostituito da due oggetti locali, e le sole funzioni usate esportate per nome.

Uso (solo libreria standard Python 3):
    python3 scripts/genera_vendor_d3.py            # scarica, verifica l'integrità e riscrive il file
    python3 scripts/genera_vendor_d3.py --verifica # rigenera in memoria e confronta con il file nel repository

Dopo un aggiornamento: cambiare versioni e hash in PACCHETTI, rigenerare, poi aggiornare scripts/vendor/SHA256SUMS
con `sha256sum src/main/resources/static/js/vendor/d3-geo.js > scripts/vendor/SHA256SUMS`.
"""
import argparse
import base64
import hashlib
import io
import re
import sys
import tarfile
import urllib.request
from pathlib import Path

RADICE = Path(__file__).resolve().parent.parent
DESTINAZIONE = RADICE / "src/main/resources/static/js/vendor/d3-geo.js"

# Integrità sha512 pubblicata dal registro npm per ciascun pacchetto (campo dist.integrity).
PACCHETTI = {
    "d3-array": ("3.2.4", "tdQAmyA18i4J7wprpYq8ClcxZy3SC31QMeByyCFyRt7BVHdREQZ5lpzoe5mFEYZUWe+oq8HBvk9JjpibyEV4Jg=="),
    "d3-geo": ("3.1.1", "637ln3gXKXOwhalDzinUgY83KzNWZRKbYubaG+fGVuc/dxO64RRljtCTnf5ecMyE1RIdtqpkVcq0IbtU2S8j2Q=="),
}

ESPORTATI = ["geoArea", "geoBounds", "geoCentroid", "geoMercator", "geoPath"]

INTESTAZIONE = """/*
 * Modulo ES locale assemblato dai pacchetti ufficiali npm (senza chiamate esterne):
 * - d3-geo@{d3-geo} (https://d3js.org/d3-geo/)
 * - d3-array@{d3-array} (https://d3js.org/d3-array/)
 * Si rigenera con scripts/genera_vendor_d3.py, che verifica l'integrità dei pacchetti; l'hash di questo file è in
 * scripts/vendor/SHA256SUMS.
 *
"""


def scarica(nome, versione, integrita):
    url = f"https://registry.npmjs.org/{nome}/-/{nome}-{versione}.tgz"
    with urllib.request.urlopen(url, timeout=60) as risposta:
        dati = risposta.read()
    ottenuta = base64.b64encode(hashlib.sha512(dati).digest()).decode()
    if ottenuta != integrita:
        sys.exit(f"{nome}@{versione}: integrità diversa da quella bloccata ({ottenuta})")
    return tarfile.open(fileobj=io.BytesIO(dati), mode="r:gz")


def leggi(archivio, percorso):
    return archivio.extractfile(f"package/{percorso}").read().decode("utf-8")


def corpo_umd(sorgente, parametri):
    """Il corpo della funzione di fabbrica della build UMD minificata, senza commento iniziale né involucro."""
    inizio = f'}}(this,(function({parametri}){{"use strict";'
    i = sorgente.index(inizio) + len(inizio)
    fine = sorgente.rstrip().removesuffix("}));")
    if len(fine) == len(sorgente.rstrip()):
        sys.exit("involucro UMD non riconosciuto")
    return fine[i:]


def genera():
    archivi = {nome: scarica(nome, *dati) for nome, dati in PACCHETTI.items()}
    versioni = {nome: dati[0] for nome, dati in PACCHETTI.items()}
    intestazione = Path(__file__).resolve().parent.joinpath("vendor/licenze-d3.txt").read_text(encoding="utf-8")
    array = corpo_umd(leggi(archivi["d3-array"], "dist/d3-array.min.js"), "t")
    geo = corpo_umd(leggi(archivi["d3-geo"], "dist/d3-geo.min.js"), "n,t")
    righe = [
        INTESTAZIONE.format_map(versioni) + intestazione.rstrip("\n"),
        " */",
        "",
        "const d3Array = {};",
        '(function(t){"use strict";' + array + "})(d3Array);",
        "",
        "const d3Geo = {};",
        '(function(n,t){"use strict";' + geo + "})(d3Geo, d3Array);",
        "",
        *[f"export const {nome} = d3Geo.{nome};" for nome in ESPORTATI],
        "export default d3Geo;",
    ]
    return "\n".join(righe) + "\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--verifica", action="store_true", help="confronta senza scrivere")
    argomenti = parser.parse_args()
    contenuto = genera()
    if argomenti.verifica:
        if DESTINAZIONE.read_text(encoding="utf-8") != contenuto:
            sys.exit(f"{DESTINAZIONE.relative_to(RADICE)} non corrisponde ai pacchetti dichiarati")
        print("d3-geo.js corrisponde ai pacchetti dichiarati")
        return
    DESTINAZIONE.write_text(contenuto, encoding="utf-8")
    print(f"scritto {DESTINAZIONE.relative_to(RADICE)}")


if __name__ == "__main__":
    main()
