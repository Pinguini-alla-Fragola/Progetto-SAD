#!/usr/bin/env python3
"""Ricava la posizione della sede del municipio di ciascuno dei 550 comuni campani (OSM tramite Geofabrik, ODbL 1.0).

Si leggono i punti e i poligoni OSM con ``fclass = town_hall`` e si assegna ciascuno al comune ISTAT che lo contiene.
Per ogni comune si sceglie la sede più probabile (prima i nomi come "Municipio" o "Palazzo di Città", poi gli altri,
scartando delegazioni, municipalità e uffici distaccati). Se OSM non ne riporta nessuna si usa il centroide del poligono
più grande del comune, segnalandolo come posizione stimata.
"""

from __future__ import annotations

import argparse
import json
import math
from pathlib import Path
import struct
import unicodedata

from genera_strade_campania import (
    URL_GEOFABRIK_SHP_ZIP,
    costruisci_indice_comuni,
    leggi_voci_zip_remote,
    risolvi_url_geofabrik,
    scarica_voce_zip,
)

STRATI = ("gis_osm_pois_free_1", "gis_osm_pois_a_free_1")
ESTENSIONI = ("dbf", "shx", "shp")
DECIMALI = 5

PAROLE_SEDE = ("municipio", "palazzo di citta", "palazzo comunale", "casa comunale", "sede comunale", "comune di",
               "palazzo municipale", "palazzo san giacomo")
PAROLE_ESCLUSE = ("delegazion", "municipalita", "circoscrizion", "ufficio", "uffici", "anagrafe", "polizia",
                  "distaccat", "frazione", "biblioteca", "tecnico", "protocollo", "vigili")

# Sedi note che i dati OSM descrivono in modo ambiguo.
SEDI_NOTE = {
    "063049": (14.25009, 40.84026),  # Napoli, Palazzo San Giacomo
}


def normalizza(testo: str) -> str:
    senza_accenti = unicodedata.normalize("NFKD", testo).encode("ascii", "ignore").decode("ascii")
    return " ".join(senza_accenti.lower().replace("'", " ").split())


def priorita_nome(nome: str) -> int | None:
    """0 per una sede esplicita, 1 per un nome generico, 2 senza nome, None per gli uffici da scartare."""
    testo = normalizza(nome)
    if any(parola in testo for parola in PAROLE_ESCLUSE):
        return None
    if not testo:
        return 2
    return 0 if any(parola in testo for parola in PAROLE_SEDE) else 1


def assicura_sorgenti(cache_dir: Path) -> dict:
    cache_dir.mkdir(parents=True, exist_ok=True)
    meta_path = cache_dir / "osm-pois-meta.json"
    file_attesi = [cache_dir / f"{strato}.{est}" for strato in STRATI for est in ESTENSIONI]
    if meta_path.exists() and all(p.exists() for p in file_attesi):
        return json.loads(meta_path.read_text(encoding="utf-8"))

    real_url, snapshot, last_mod = risolvi_url_geofabrik(URL_GEOFABRIK_SHP_ZIP)
    print(f"Scarico i punti di interesse da {real_url} ({last_mod})...", flush=True)
    voci = leggi_voci_zip_remote(real_url)
    for destinazione in file_attesi:
        if destinazione.name not in voci:
            raise RuntimeError(f"Voce {destinazione.name} assente in {real_url}")
        if not destinazione.exists() or destinazione.stat().st_size != voci[destinazione.name][2]:
            print(f"  - {destinazione.name} ({voci[destinazione.name][1] / 1e6:.2f} MB compressi)...", flush=True)
            scarica_voce_zip(real_url, voci[destinazione.name], destinazione)
    meta = {
        "fonte": "OpenStreetMap tramite Geofabrik (italy/sud)",
        "url": real_url,
        "snapshot": snapshot,
        "dataFonte": last_mod or snapshot,
        "licenza": "ODbL 1.0 (https://opendatacommons.org/licenses/odbl/)",
        "attribuzione": "© OpenStreetMap contributors",
    }
    meta_path.write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
    return meta


def leggi_campi_dbf(dbf_f) -> tuple[int, int, dict[str, tuple[int, int]]]:
    header = dbf_f.read(32)
    record, lunghezza_header, lunghezza_record = struct.unpack("<IHH", header[4:12])
    campi_raw = dbf_f.read(lunghezza_header - 32)
    campi: dict[str, tuple[int, int]] = {}
    pos, offset = 0, 1
    while pos + 32 <= len(campi_raw) and campi_raw[pos] != 0x0D:
        nome = campi_raw[pos : pos + 11].split(b"\x00", 1)[0].decode("ascii")
        lunghezza = campi_raw[pos + 16]
        campi[nome] = (offset, lunghezza)
        offset += lunghezza
        pos += 32
    return record, lunghezza_record, campi


def centroide_anello(punti: list[tuple[float, float]]) -> tuple[float, float, float]:
    area = cx = cy = 0.0
    for (x1, y1), (x2, y2) in zip(punti, punti[1:]):
        croce = x1 * y2 - x2 * y1
        area += croce
        cx += (x1 + x2) * croce
        cy += (y1 + y2) * croce
    if abs(area) < 1e-12:
        xs = [p[0] for p in punti]
        ys = [p[1] for p in punti]
        return sum(xs) / len(xs), sum(ys) / len(ys), 0.0
    return cx / (3 * area), cy / (3 * area), abs(area) / 2


def leggi_municipi_osm(cache_dir: Path):
    """Restituisce (lon, lat, nome) di ogni elemento OSM classificato come municipio."""
    for strato in STRATI:
        shx = (cache_dir / f"{strato}.shx").read_bytes()
        numero = (len(shx) - 100) // 8
        with (cache_dir / f"{strato}.dbf").open("rb") as dbf_f, (cache_dir / f"{strato}.shp").open("rb") as shp_f:
            record, lunghezza_record, campi = leggi_campi_dbf(dbf_f)
            if record != numero:
                raise RuntimeError(f"Disallineamento DBF/SHX in {strato}: {record} vs {numero}")
            off_fclass, len_fclass = campi["fclass"]
            off_name, len_name = campi["name"]
            for indice in range(numero):
                riga = dbf_f.read(lunghezza_record)
                if riga[0] != 0x20:
                    continue
                if riga[off_fclass : off_fclass + len_fclass].decode("utf-8", "replace").strip() != "town_hall":
                    continue
                nome = riga[off_name : off_name + len_name].decode("utf-8", "replace").strip()
                offset = struct.unpack_from(">I", shx, 100 + indice * 8)[0] * 2
                shp_f.seek(offset + 8)
                tipo = struct.unpack("<I", shp_f.read(4))[0]
                if tipo in (1, 11, 21):
                    lon, lat = struct.unpack("<2d", shp_f.read(16))
                elif tipo in (5, 15, 25):
                    shp_f.read(32)
                    parti, totale = struct.unpack("<2I", shp_f.read(8))
                    inizi = struct.unpack(f"<{parti}I", shp_f.read(4 * parti))
                    coordinate = struct.unpack(f"<{2 * totale}d", shp_f.read(16 * totale))
                    fine = inizi[1] if parti > 1 else totale
                    anello = [(coordinate[2 * i], coordinate[2 * i + 1]) for i in range(inizi[0], fine)]
                    lon, lat, _ = centroide_anello(anello)
                else:
                    continue
                yield lon, lat, nome


def centroide_comune(comune) -> tuple[float, float]:
    migliore = None
    for _, esterno, _ in comune.poligoni:
        cx, cy, area = centroide_anello(esterno)
        if migliore is None or area > migliore[2]:
            migliore = (cx, cy, area)
    cx, cy, _ = migliore
    if comune.contiene(cx, cy):
        return cx, cy
    # Per i poligoni concavi il centroide può cadere fuori: si sceglie il vertice interno più vicino al centro.
    x0, y0, x1, y1 = comune.bbox
    passi = 24
    candidati = [(x0 + (x1 - x0) * i / passi, y0 + (y1 - y0) * j / passi)
                 for i in range(1, passi) for j in range(1, passi)]
    interni = [p for p in candidati if comune.contiene(*p)]
    return min(interni, key=lambda p: math.dist(p, (cx, cy))) if interni else (cx, cy)


def main() -> int:
    radice = Path(__file__).resolve().parents[1]
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--cache-dir", type=Path, required=True,
                        help="Cartella esterna al repository per conservare gli shapefile Geofabrik.")
    parser.add_argument("--comuni-geojson", type=Path,
                        default=radice / "src/main/resources/static/dati/comuni-campania-istat-2026.json")
    parser.add_argument("--out", type=Path,
                        default=radice / "src/main/resources/static/dati/municipi-campania.json")
    args = parser.parse_args()

    meta = assicura_sorgenti(args.cache_dir)
    comuni, griglia, _ = costruisci_indice_comuni(args.comuni_geojson)
    centroidi = {c.codice_istat: centroide_comune(c) for c in comuni}
    scelti: dict[str, tuple[int, float, float, float]] = {}
    for lon, lat, nome in leggi_municipi_osm(args.cache_dir):
        priorita = priorita_nome(nome)
        if priorita is None:
            continue
        cella = (math.floor(lon / 0.02), math.floor(lat / 0.02))
        comune = next((c for c in griglia.get(cella, ()) if c.contiene(lon, lat)), None)
        if comune is None:
            continue
        distanza = math.dist((lon, lat), centroidi[comune.codice_istat])
        attuale = scelti.get(comune.codice_istat)
        if attuale is None or (priorita, distanza) < (attuale[0], attuale[3]):
            scelti[comune.codice_istat] = (priorita, lon, lat, distanza)

    municipi: dict[str, list[float]] = {}
    stimati: list[str] = []
    for comune in sorted(comuni, key=lambda c: c.codice_istat):
        codice = comune.codice_istat
        if codice in SEDI_NOTE:
            lon, lat = SEDI_NOTE[codice]
        elif codice in scelti:
            _, lon, lat, _ = scelti[codice]
        else:
            lon, lat = centroidi[codice]
            stimati.append(codice)
        municipi[codice] = [round(lon, DECIMALI), round(lat, DECIMALI)]

    documento = {
        "metadata": {**meta, "descrizione": "Sede del municipio di ciascun comune campano, in [longitudine, latitudine]."
                     " I comuni in 'stimati' non hanno un municipio in OSM e usano il centroide del territorio."},
        "municipi": municipi,
        "stimati": stimati,
    }
    args.out.write_text(json.dumps(documento, ensure_ascii=False, separators=(",", ":")) + "\n", encoding="utf-8")
    print(f"Scritti {len(municipi)} municipi in {args.out}: {len(municipi) - len(stimati)} da OSM, {len(stimati)} stimati.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
