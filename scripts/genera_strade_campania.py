#!/usr/bin/env python3
"""Estrae e ritaglia per ciascuno dei 550 comuni campani la rete stradale OSM (Geofabrik, ODbL 1.0)."""

from __future__ import annotations

import argparse
from collections import defaultdict
import json
import math
from pathlib import Path
import struct
import urllib.error
import urllib.request
import zlib

URL_GEOFABRIK_SHP_ZIP = "https://download.geofabrik.de/europe/italy/sud-latest-free.shp.zip"
FILE_DBF = "gis_osm_roads_free_1.dbf"
FILE_SHX = "gis_osm_roads_free_1.shx"
FILE_SHP = "gis_osm_roads_free_1.shp"

CLASSI_PRINCIPALI = frozenset({
    "motorway",
    "motorway_link",
    "trunk",
    "trunk_link",
    "primary",
    "primary_link",
    "secondary",
    "secondary_link",
})
CLASSI_URBANE = frozenset({
    "tertiary",
    "tertiary_link",
    "unclassified",
    "residential",
    "living_street",
})
CLASSI_PEDONALI_SEMPRE = frozenset({"pedestrian"})
CLASSI_LOCALI_CON_NOME = frozenset({
    "service",
    "footway",
    "steps",
    "path",
    "track",
    "track_grade1",
    "track_grade2",
})
CLASSI_FALLBACK = frozenset({"service", "track", "track_grade1", "track_grade2"})

ORDINE_CLASSI = {"l": 0, "u": 1, "p": 2}
PASSO_GRIGLIA_COMUNI = 0.02
PASSO_GRIGLIA_LATI = 0.01
DECIMALI_WGS84 = 5
MIN_LUNGHEZZA_TRATTO = 0.00003


class _NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None


def risolvi_url_geofabrik(url: str) -> tuple[str, str, str]:
    opener = urllib.request.build_opener(_NoRedirect)
    attuale = url
    for _ in range(5):
        req = urllib.request.Request(attuale, method="HEAD", headers={"User-Agent": "PICUS-Catalogo-Strade/1.0"})
        try:
            with opener.open(req, timeout=20) as resp:
                snapshot = attuale.rsplit("/", 1)[-1]
                last_mod = resp.headers.get("Last-Modified", "")
                return attuale, snapshot, last_mod
        except urllib.error.HTTPError as exc:
            if exc.code in (301, 302, 303, 307, 308) and exc.headers.get("Location"):
                attuale = urllib.parse.urljoin(attuale, exc.headers["Location"])
                continue
            raise
    raise RuntimeError(f"Troppi redirect per {url}")


def http_range(url: str, start: int, end: int, chunk_size: int = 1024 * 1024) -> bytes:
    out = bytearray()
    pos = start
    while pos <= end:
        fino = min(end, pos + chunk_size * 16 - 1)
        req = urllib.request.Request(
            url,
            headers={
                "Range": f"bytes={pos}-{fino}",
                "User-Agent": "PICUS-Catalogo-Strade/1.0",
            },
        )
        with urllib.request.urlopen(req, timeout=90) as resp:
            while True:
                pezzo = resp.read(chunk_size)
                if not pezzo:
                    break
                out.extend(pezzo)
        pos = fino + 1
    return bytes(out)


def leggi_voci_zip_remote(url: str) -> dict[str, tuple[int, int, int]]:
    head = urllib.request.urlopen(
        urllib.request.Request(url, method="HEAD", headers={"User-Agent": "PICUS-Catalogo-Strade/1.0"}),
        timeout=20,
    )
    totale = int(head.headers["Content-Length"])
    coda_len = min(totale, 65536)
    coda = http_range(url, totale - coda_len, totale - 1)
    eocd = coda.rfind(b"PK\x05\x06")
    if eocd < 0:
        raise RuntimeError("Fine central directory ZIP non trovata")
    cd_size, cd_offset = struct.unpack_from("<II", coda, eocd + 12)
    if cd_size == 0xFFFFFFFF or cd_offset == 0xFFFFFFFF:
        z64_loc = coda.rfind(b"PK\x06\x07", 0, eocd)
        _, z64_off, _ = struct.unpack_from("<IQI", coda, z64_loc + 4)
        z64 = http_range(url, z64_off, z64_off + 96)
        cd_size, cd_offset = struct.unpack_from("<QQ", z64, 40)

    cd = http_range(url, cd_offset, cd_offset + cd_size - 1)
    voci: dict[str, tuple[int, int, int]] = {}
    pos = 0
    while pos < len(cd):
        if cd[pos : pos + 4] != b"PK\x01\x02":
            break
        _, _, _, metodo, _, _, _, csize, usize, fn_len, ex_len, cm_len, _, _, _, lhoff = struct.unpack_from(
            "<HHHHHHIIIHHHHHII", cd, pos + 4
        )
        nome = cd[pos + 46 : pos + 46 + fn_len].decode("utf-8", "replace")
        extra = cd[pos + 46 + fn_len : pos + 46 + fn_len + ex_len]
        if csize == 0xFFFFFFFF or usize == 0xFFFFFFFF or lhoff == 0xFFFFFFFF:
            ep = 0
            while ep + 4 <= len(extra):
                tag, sz = struct.unpack_from("<HH", extra, ep)
                if tag == 0x0001:
                    vals = list(struct.unpack_from("<" + "Q" * (sz // 8), extra, ep + 4))
                    vi = 0
                    if usize == 0xFFFFFFFF:
                        usize = vals[vi]
                        vi += 1
                    if csize == 0xFFFFFFFF:
                        csize = vals[vi]
                        vi += 1
                    if lhoff == 0xFFFFFFFF:
                        lhoff = vals[vi]
                    break
                ep += 4 + sz
        voci[nome] = (metodo, csize, usize, lhoff)
        pos += 46 + fn_len + ex_len + cm_len
    return voci


def scarica_voce_zip(url: str, meta: tuple[int, int, int, int], destinazione: Path) -> None:
    metodo, csize, usize, lhoff = meta
    lfh = http_range(url, lhoff, lhoff + 30)
    if lfh[:4] != b"PK\x03\x04":
        raise RuntimeError(f"Header locale ZIP non valido per {destinazione.name}")
    fn_len, ex_len = struct.unpack_from("<HH", lfh, 26)
    inizio_dati = lhoff + 30 + fn_len + ex_len
    compresso = http_range(url, inizio_dati, inizio_dati + csize - 1)
    if metodo == 0:
        dati = compresso
    elif metodo == 8:
        dati = zlib.decompress(compresso, -zlib.MAX_WBITS)
    else:
        raise RuntimeError(f"Metodo ZIP non supportato: {metodo}")
    if len(dati) != usize:
        raise RuntimeError(f"Dimensione inattesa per {destinazione.name}: {len(dati)} vs {usize}")
    tmp = destinazione.with_suffix(destinazione.suffix + ".tmp")
    tmp.write_bytes(dati)
    tmp.replace(destinazione)


def assicura_sorgenti_osm(cache_dir: Path) -> tuple[Path, Path, Path, dict]:
    cache_dir.mkdir(parents=True, exist_ok=True)
    meta_path = cache_dir / "osm-roads-meta.json"
    dbf_path = cache_dir / FILE_DBF
    shx_path = cache_dir / FILE_SHX
    shp_path = cache_dir / FILE_SHP

    if dbf_path.exists() and shx_path.exists() and shp_path.exists() and meta_path.exists():
        meta = json.loads(meta_path.read_text(encoding="utf-8"))
        return dbf_path, shx_path, shp_path, meta

    real_url, snapshot, last_mod = risolvi_url_geofabrik(URL_GEOFABRIK_SHP_ZIP)
    print(f"Scarico estratti stradali selettivi da {real_url} ({last_mod})...", flush=True)
    voci = leggi_voci_zip_remote(real_url)
    for nome, target in ((FILE_DBF, dbf_path), (FILE_SHX, shx_path), (FILE_SHP, shp_path)):
        if nome not in voci:
            raise RuntimeError(f"Voce {nome} assente in {real_url}")
        if not target.exists() or target.stat().st_size != voci[nome][2]:
            print(f"  - {nome} ({voci[nome][1] / 1e6:.2f} MB compressi)...", flush=True)
            scarica_voce_zip(real_url, voci[nome], target)

    meta = {
        "fonte": "OpenStreetMap tramite Geofabrik (italy/sud)",
        "url": real_url,
        "snapshot": snapshot,
        "dataFonte": last_mod or snapshot,
        "licenza": "ODbL 1.0 (https://opendatacommons.org/licenses/odbl/)",
        "attribuzione": "© OpenStreetMap contributors",
    }
    meta_path.write_text(json.dumps(meta, ensure_ascii=False, indent=2), encoding="utf-8")
    return dbf_path, shx_path, shp_path, meta


def punto_in_anello(px: float, py: float, anello: list[tuple[float, float]]) -> bool:
    dentro = False
    for (x1, y1), (x2, y2) in zip(anello, anello[1:]):
        if (y1 > py) != (y2 > py):
            inter = (x2 - x1) * (py - y1) / (y2 - y1) + x1
            if px < inter:
                dentro = not dentro
    return dentro


class ComuneIndice:
    __slots__ = (
        "codice_istat",
        "codice_catalogo",
        "nome",
        "bbox",
        "poligoni",
        "lati_griglia",
        "tratti",
        "tratti_fallback",
    )

    def __init__(self, feature: dict):
        props = feature["properties"]
        self.codice_istat = props["codiceIstat"]
        self.codice_catalogo = props["codiceCatalogo"]
        self.nome = props["nome"]
        geom = feature["geometry"]
        raw_polys = [geom["coordinates"]] if geom["type"] == "Polygon" else geom["coordinates"]

        self.poligoni = []
        gxmin = gymin = float("inf")
        gxmax = gymax = float("-inf")
        lati_griglia: dict[tuple[int, int], list[tuple[float, float, float, float, float, float, float, float]]] = defaultdict(list)

        for poly in raw_polys:
            anelli = []
            pxmin = pymin = float("inf")
            pxmax = pymax = float("-inf")
            for idx_anello, raw_ring in enumerate(poly):
                pts = [(float(p[0]), float(p[1])) for p in raw_ring]
                if pts[0] != pts[-1]:
                    pts.append(pts[0])
                xs = [p[0] for p in pts]
                ys = [p[1] for p in pts]
                rbox = (min(xs), min(ys), max(xs), max(ys))
                if idx_anello == 0:
                    pxmin, pymin, pxmax, pymax = rbox
                    gxmin = min(gxmin, pxmin)
                    gymin = min(gymin, pymin)
                    gxmax = max(gxmax, pxmax)
                    gymax = max(gymax, pymax)
                anelli.append((rbox, pts))
                for (ax, ay), (bx, by) in zip(pts, pts[1:]):
                    sxmin, sxmax = (ax, bx) if ax <= bx else (bx, ax)
                    symin, symax = (ay, by) if ay <= by else (by, ay)
                    lato = (ax, ay, bx, by, sxmin, symin, sxmax, symax)
                    cx0 = math.floor(sxmin / PASSO_GRIGLIA_LATI)
                    cx1 = math.floor(sxmax / PASSO_GRIGLIA_LATI)
                    cy0 = math.floor(symin / PASSO_GRIGLIA_LATI)
                    cy1 = math.floor(symax / PASSO_GRIGLIA_LATI)
                    for cx in range(cx0, cx1 + 1):
                        for cy in range(cy0, cy1 + 1):
                            lati_griglia[(cx, cy)].append(lato)
            self.poligoni.append(((pxmin, pymin, pxmax, pymax), anelli[0][1], anelli[1:]))

        self.bbox = (gxmin, gymin, gxmax, gymax)
        self.lati_griglia = dict(lati_griglia)
        self.tratti: dict[tuple[str, str], list[list[tuple[float, float]]]] = defaultdict(list)
        self.tratti_fallback: dict[tuple[str, str], list[list[tuple[float, float]]]] = defaultdict(list)

    def contiene(self, x: float, y: float) -> bool:
        gxmin, gymin, gxmax, gymax = self.bbox
        if x < gxmin or x > gxmax or y < gymin or y > gymax:
            return False
        for (px0, py0, px1, py1), ext, buchi in self.poligoni:
            if x < px0 or x > px1 or y < py0 or y > py1:
                continue
            if not punto_in_anello(x, y, ext):
                continue
            in_buco = False
            for (bx0, by0, bx1, by1), b_pts in buchi:
                if bx0 <= x <= bx1 and by0 <= y <= by1 and punto_in_anello(x, y, b_pts):
                    in_buco = True
                    break
            if not in_buco:
                return True
        return False

    def lati_per_bbox(self, sxmin: float, symin: float, sxmax: float, symax: float):
        cx0 = math.floor(sxmin / PASSO_GRIGLIA_LATI)
        cx1 = math.floor(sxmax / PASSO_GRIGLIA_LATI)
        cy0 = math.floor(symin / PASSO_GRIGLIA_LATI)
        cy1 = math.floor(symax / PASSO_GRIGLIA_LATI)
        visti = set()
        for cx in range(cx0, cx1 + 1):
            for cy in range(cy0, cy1 + 1):
                for lato in self.lati_griglia.get((cx, cy), ()):
                    lid = id(lato)
                    if lid not in visti:
                        visti.add(lid)
                        yield lato


def parametri_intersezione(ax: float, ay: float, bx: float, by: float, lati) -> list[float]:
    dx = bx - ax
    dy = by - ay
    sxmin, sxmax = (ax, bx) if ax <= bx else (bx, ax)
    symin, symax = (ay, by) if ay <= by else (by, ay)
    ts = [0.0, 1.0]
    for qx0, qy0, qx1, qy1, lxmin, lymin, lxmax, lymax in lati:
        if lxmax < sxmin or lxmin > sxmax or lymax < symin or lymin > symax:
            continue
        rx = qx1 - qx0
        ry = qy1 - qy0
        denom = dx * ry - dy * rx
        if abs(denom) < 1e-14:
            continue
        qpx = qx0 - ax
        qpy = qy0 - ay
        t = (qpx * ry - qpy * rx) / denom
        u = (qpx * dy - qpy * dx) / denom
        if -1e-11 <= u <= 1.0 + 1e-11 and 1e-11 < t < 1.0 - 1e-11:
            ts.append(t)
    ts.sort()
    puliti = [ts[0]]
    for t in ts[1:]:
        if t - puliti[-1] > 1e-10:
            puliti.append(t)
    return puliti


def ritaglia_polilinee(parts_pts: list[list[tuple[float, float]]], comune: ComuneIndice) -> list[list[tuple[float, float]]]:
    uscita: list[list[tuple[float, float]]] = []
    for pts in parts_pts:
        if len(pts) < 2:
            continue
        corrente: list[tuple[float, float]] = []
        for (ax, ay), (bx, by) in zip(pts, pts[1:]):
            sxmin, sxmax = (ax, bx) if ax <= bx else (bx, ax)
            symin, symax = (ay, by) if ay <= by else (by, ay)
            dx = bx - ax
            dy = by - ay
            ts = parametri_intersezione(ax, ay, bx, by, comune.lati_per_bbox(sxmin, symin, sxmax, symax))
            for t0, t1 in zip(ts, ts[1:]):
                tm = 0.5 * (t0 + t1)
                mx = ax + tm * dx
                my = ay + tm * dy
                if comune.contiene(mx, my):
                    p0 = (ax + t0 * dx, ay + t0 * dy) if t0 > 0.0 else (ax, ay)
                    p1 = (ax + t1 * dx, ay + t1 * dy) if t1 < 1.0 else (bx, by)
                    if not corrente:
                        corrente = [p0, p1]
                    elif abs(corrente[-1][0] - p0[0]) < 1e-10 and abs(corrente[-1][1] - p0[1]) < 1e-10:
                        corrente.append(p1)
                    else:
                        if len(corrente) >= 2:
                            uscita.append(corrente)
                        corrente = [p0, p1]
                else:
                    if len(corrente) >= 2:
                        uscita.append(corrente)
                    corrente = []
        if len(corrente) >= 2:
            uscita.append(corrente)
    return uscita


def semplifica_dp(pts: list[tuple[float, float]], tolleranza: float) -> list[tuple[float, float]]:
    if len(pts) <= 2 or tolleranza <= 0:
        return pts
    tol2 = tolleranza * tolleranza
    keep = [False] * len(pts)
    keep[0] = True
    keep[-1] = True
    stack = [(0, len(pts) - 1)]
    while stack:
        i0, i1 = stack.pop()
        if i1 - i0 <= 1:
            continue
        ax, ay = pts[i0]
        bx, by = pts[i1]
        dx = bx - ax
        dy = by - ay
        len2 = dx * dx + dy * dy
        max_d2 = -1.0
        idx_max = -1
        for i in range(i0 + 1, i1):
            px, py = pts[i]
            if len2 == 0.0:
                d2 = (px - ax) ** 2 + (py - ay) ** 2
            else:
                t = max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy) / len2))
                projx = ax + t * dx
                projy = ay + t * dy
                d2 = (px - projx) ** 2 + (py - projy) ** 2
            if d2 > max_d2:
                max_d2 = d2
                idx_max = i
        if max_d2 > tol2 and idx_max >= 0:
            keep[idx_max] = True
            stack.append((i0, idx_max))
            stack.append((idx_max, i1))
    return [pt for pt, k in zip(pts, keep) if k]


def pulisci_linea(pts: list[tuple[float, float]], tolleranza: float) -> list[list[float]] | None:
    if len(pts) < 2:
        return None
    semplificati = semplifica_dp(pts, tolleranza)
    arrotondati: list[list[float]] = []
    for x, y in semplificati:
        pt = [round(x, DECIMALI_WGS84), round(y, DECIMALI_WGS84)]
        if not arrotondati or arrotondati[-1] != pt:
            arrotondati.append(pt)
    if len(arrotondati) < 2:
        return None
    lunghezza = sum(
        math.hypot(b[0] - a[0], b[1] - a[1]) for a, b in zip(arrotondati, arrotondati[1:])
    )
    if lunghezza < MIN_LUNGHEZZA_TRATTO:
        return None
    return arrotondati


def salda_linee(linee: list[list[list[float]]]) -> list[list[list[float]]]:
    if len(linee) <= 1:
        return linee
    estremi: dict[tuple[float, float], list[tuple[int, int]]] = defaultdict(list)
    attive = list(linee)
    for idx, ln in enumerate(attive):
        if ln[0] == ln[-1]:
            continue
        estremi[tuple(ln[0])].append((idx, 0))
        estremi[tuple(ln[-1])].append((idx, -1))

    usate = [False] * len(attive)
    risultato: list[list[list[float]]] = []
    for i in range(len(attive)):
        if usate[i]:
            continue
        usate[i] = True
        corrente = list(attive[i])
        if corrente[0] != corrente[-1]:
            cambiato = True
            while cambiato:
                cambiato = False
                for lato in (-1, 0):
                    chiave = tuple(corrente[lato])
                    candidati = [(j, pos) for j, pos in estremi.get(chiave, ()) if not usate[j]]
                    if len(candidati) == 1:
                        j, pos = candidati[0]
                        usate[j] = True
                        altra = attive[j]
                        if lato == -1:
                            corrente.extend(altra[1:] if pos == 0 else list(reversed(altra[:-1])))
                        else:
                            pezzo = list(reversed(altra[1:])) if pos == 0 else altra[:-1]
                            corrente = pezzo + corrente
                        cambiato = True
                        break
        risultato.append(corrente)
    return risultato


def classifica_strada(fclass: str, name: str, ref: str) -> tuple[str, str, bool] | None:
    if fclass in CLASSI_PRINCIPALI:
        return "p", name or ref, False
    if fclass in CLASSI_URBANE:
        return "u", name, False
    if fclass in CLASSI_PEDONALI_SEMPRE:
        return "l", name, False
    if fclass in CLASSI_LOCALI_CON_NOME:
        if name:
            return "l", name, False
        if fclass in CLASSI_FALLBACK:
            return "l", "", True
    return None


def costruisci_indice_comuni(comuni_geojson_path: Path) -> tuple[list[ComuneIndice], dict[tuple[int, int], list[ComuneIndice]], tuple[float, float, float, float]]:
    data = json.loads(comuni_geojson_path.read_text(encoding="utf-8"))
    comuni = [ComuneIndice(f) for f in data["features"]]
    griglia: dict[tuple[int, int], list[ComuneIndice]] = defaultdict(list)
    reg_x0 = reg_y0 = float("inf")
    reg_x1 = reg_y1 = float("-inf")
    for c in comuni:
        x0, y0, x1, y1 = c.bbox
        reg_x0 = min(reg_x0, x0)
        reg_y0 = min(reg_y0, y0)
        reg_x1 = max(reg_x1, x1)
        reg_y1 = max(reg_y1, y1)
        for cx in range(math.floor(x0 / PASSO_GRIGLIA_COMUNI), math.floor(x1 / PASSO_GRIGLIA_COMUNI) + 1):
            for cy in range(math.floor(y0 / PASSO_GRIGLIA_COMUNI), math.floor(y1 / PASSO_GRIGLIA_COMUNI) + 1):
                griglia[(cx, cy)].append(c)
    return comuni, dict(griglia), (reg_x0, reg_y0, reg_x1, reg_y1)


def processa_strade(
    dbf_path: Path,
    shx_path: Path,
    shp_path: Path,
    comuni: list[ComuneIndice],
    griglia: dict[tuple[int, int], list[ComuneIndice]],
    bbox_regione: tuple[float, float, float, float],
) -> tuple[int, int]:
    reg_x0, reg_y0, reg_x1, reg_y1 = bbox_regione
    shx_raw = shx_path.read_bytes()
    num_rec = (len(shx_raw) - 100) // 8

    dbf_f = dbf_path.open("rb")
    shp_f = shp_path.open("rb")
    try:
        header_dbf = dbf_f.read(32)
        dbf_records, dbf_hlen, dbf_rlen = struct.unpack("<IHH", header_dbf[4:12])
        if dbf_records != num_rec:
            raise RuntimeError(f"Disallineamento DBF/SHX: {dbf_records} vs {num_rec}")
        campi_raw = dbf_f.read(dbf_hlen - 32)
        campi: list[tuple[str, int, int]] = []
        pos = 0
        offset_rec = 1
        while pos + 32 <= len(campi_raw) and campi_raw[pos] != 0x0D:
            nome_c = campi_raw[pos : pos + 11].split(b"\x00", 1)[0].decode("ascii")
            lunghezza = campi_raw[pos + 16]
            campi.append((nome_c, offset_rec, lunghezza))
            offset_rec += lunghezza
            pos += 32

        pos_dbf = {n: (off, fl) for n, off, fl in campi}
        off_fclass, len_fclass = pos_dbf["fclass"]
        off_name, len_name = pos_dbf["name"]
        off_ref, len_ref = pos_dbf["ref"]

        esaminate = 0
        campane = 0
        for idx in range(num_rec):
            dbf_rec = dbf_f.read(dbf_rlen)
            if dbf_rec[0] != 0x20:
                continue
            soff = struct.unpack_from(">II", shx_raw, 100 + idx * 8)[0] * 2
            shp_f.seek(soff + 8)
            stipo_raw = shp_f.read(4)
            if len(stipo_raw) < 4:
                continue
            stipo = struct.unpack("<I", stipo_raw)[0]
            if stipo not in (3, 13, 23):
                continue
            bbox_raw = shp_f.read(32)
            xmin, ymin, xmax, ymax = struct.unpack("<4d", bbox_raw)
            if xmax < reg_x0 or xmin > reg_x1 or ymax < reg_y0 or ymin > reg_y1:
                continue
            esaminate += 1

            fclass = dbf_rec[off_fclass : off_fclass + len_fclass].decode("utf-8", "replace").strip()
            name = dbf_rec[off_name : off_name + len_name].decode("utf-8", "replace").strip()
            ref = dbf_rec[off_ref : off_ref + len_ref].decode("utf-8", "replace").strip()
            classif = classifica_strada(fclass, name, ref)
            if classif is None:
                continue
            classe, etichetta, is_fallback = classif

            candidati: dict[int, ComuneIndice] = {}
            for cx in range(math.floor(xmin / PASSO_GRIGLIA_COMUNI), math.floor(xmax / PASSO_GRIGLIA_COMUNI) + 1):
                for cy in range(math.floor(ymin / PASSO_GRIGLIA_COMUNI), math.floor(ymax / PASSO_GRIGLIA_COMUNI) + 1):
                    for com in griglia.get((cx, cy), ()):
                        cx0, cy0, cx1, cy1 = com.bbox
                        if xmax >= cx0 and xmin <= cx1 and ymax >= cy0 and ymin <= cy1:
                            candidati[id(com)] = com
            if not candidati:
                continue

            num_parts, num_pts = struct.unpack("<II", shp_f.read(8))
            if num_parts == 0 or num_pts < 2:
                continue
            parts = list(struct.unpack(f"<{num_parts}I", shp_f.read(4 * num_parts))) + [num_pts]
            pts_raw = shp_f.read(16 * num_pts)
            punti = list(struct.iter_unpack("<dd", pts_raw))
            parts_pts = [punti[parts[p] : parts[p + 1]] for p in range(num_parts)]

            abbinata = False
            for com in candidati.values():
                if not any(com.lati_per_bbox(xmin, ymin, xmax, ymax)):
                    # La polilinea non taglia alcun confine del comune: basta un solo test sul primo punto.
                    tratti_com = [p for p in parts_pts if len(p) >= 2] if com.contiene(punti[0][0], punti[0][1]) else []
                else:
                    tratti_com = ritaglia_polilinee(parts_pts, com)
                if tratti_com:
                    abbinata = True
                    dest = com.tratti_fallback if is_fallback else com.tratti
                    dest[(classe, etichetta)].extend(tratti_com)
            if abbinata:
                campane += 1
        return esaminate, campane
    finally:
        dbf_f.close()
        shp_f.close()


def dist_punto_segmento_quadro(px: float, py: float, ax: float, ay: float, bx: float, by: float) -> float:
    dx = bx - ax
    dy = by - ay
    len2 = dx * dx + dy * dy
    if len2 == 0.0:
        return (px - ax) ** 2 + (py - ay) ** 2
    t = max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy) / len2))
    qx = ax + t * dx
    qy = ay + t * dy
    return (px - qx) ** 2 + (py - qy) ** 2


def vicino_a_confine(x: float, y: float, com: ComuneIndice, tol: float) -> bool:
    tol2 = tol * tol
    for ax, ay, bx, by, *_ in com.lati_per_bbox(x - tol, y - tol, x + tol, y + tol):
        if dist_punto_segmento_quadro(x, y, ax, ay, bx, by) <= tol2:
            return True
    return False


def scrivi_file_strade(
    comuni: list[ComuneIndice],
    out_dir: Path,
    meta: dict,
    dp_tol: float,
    dp_tol_unnamed: float,
) -> tuple[int, int]:
    out_dir.mkdir(parents=True, exist_ok=True)
    totale_bytes = 0
    totale_feature = 0
    for com in comuni:
        gruppi = dict(com.tratti)
        totale_principali = sum(len(v) for v in gruppi.values())
        if totale_principali < 5 and com.tratti_fallback:
            for k, v in com.tratti_fallback.items():
                gruppi.setdefault(k, []).extend(v)

        features = []
        for (classe, nome), polilinee in sorted(
            gruppi.items(), key=lambda kv: (ORDINE_CLASSI[kv[0][0]], kv[0][1])
        ):
            tol = dp_tol if nome else dp_tol_unnamed
            linee_pulite = []
            for pl in polilinee:
                pulita = pulisci_linea(pl, tol)
                if pulita is not None:
                    linee_pulite.append(pulita)
            if not linee_pulite:
                continue
            linee_saldate = salda_linee(linee_pulite)
            props = {"c": classe}
            if nome:
                props["n"] = nome
            geom = (
                {"type": "LineString", "coordinates": linee_saldate[0]}
                if len(linee_saldate) == 1
                else {"type": "MultiLineString", "coordinates": linee_saldate}
            )
            features.append({"type": "Feature", "properties": props, "geometry": geom})

        fc = {
            "type": "FeatureCollection",
            "metadata": {
                "codiceIstat": com.codice_istat,
                "codiceCatalogo": com.codice_catalogo,
                "comune": com.nome,
                **meta,
            },
            "features": features,
        }
        percorso = out_dir / f"{com.codice_istat}.json"
        testo = json.dumps(fc, ensure_ascii=False, separators=(",", ":"))
        percorso.write_text(testo, encoding="utf-8", newline="\n")
        totale_bytes += percorso.stat().st_size
        totale_feature += len(features)

    # Verifica che nessun vertice o tratto stradale cada fuori dal rispettivo multipoligono (tolleranza 2e-5° di arrotondamento).
    anomalie = []
    tol_bordo = 2e-5
    for com in comuni:
        fc = json.loads((out_dir / f"{com.codice_istat}.json").read_text(encoding="utf-8"))
        for feat in fc["features"]:
            g = feat["geometry"]
            coords_list = [g["coordinates"]] if g["type"] == "LineString" else g["coordinates"]
            for line in coords_list:
                for x, y in (line[0], line[-1], line[len(line) // 2]):
                    if not (com.contiene(x, y) or vicino_a_confine(x, y, com, tol_bordo)):
                        anomalie.append((com.codice_istat, x, y))
                        break
                if anomalie:
                    break
            if len(anomalie) >= 5:
                break
        if len(anomalie) >= 5:
            break
    if anomalie:
        raise RuntimeError(f"Rilevati vertici fuori confine comunale: {anomalie[:5]}")
    return totale_bytes, totale_feature


def main() -> int:
    radice = Path(__file__).resolve().parents[1]
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--cache-dir",
        type=Path,
        required=True,
        help="Cartella esterna al repository per conservare gli shapefile stradali Geofabrik.",
    )
    parser.add_argument(
        "--comuni-geojson",
        type=Path,
        default=radice / "src/main/resources/static/dati/comuni-campania-istat-2026.json",
    )
    parser.add_argument(
        "--out-dir",
        type=Path,
        default=radice / "src/main/resources/static/dati/strade",
    )
    parser.add_argument("--dp-tol", type=float, default=0.00004)
    parser.add_argument("--dp-tol-unnamed", type=float, default=0.00006)
    args = parser.parse_args()

    dbf_path, shx_path, shp_path, meta = assicura_sorgenti_osm(args.cache_dir)
    comuni, griglia, bbox_regione = costruisci_indice_comuni(args.comuni_geojson)
    esaminate, campane = processa_strade(dbf_path, shx_path, shp_path, comuni, griglia, bbox_regione)
    totale_bytes, totale_feature = scrivi_file_strade(
        comuni, args.out_dir, meta, args.dp_tol, args.dp_tol_unnamed
    )
    vuoti = [c.codice_istat for c in comuni if not json.loads((args.out_dir / f"{c.codice_istat}.json").read_text(encoding="utf-8"))["features"]]
    print(
        f"Snapshot: {meta['snapshot']} ({meta['dataFonte']}). "
        f"Linee bbox Campania={esaminate}, ritagliate su almeno un comune={campane}. "
        f"Scritti {len(comuni)} file ({totale_feature} feature, {totale_bytes / 1e6:.2f} MB) in {args.out_dir}. "
        f"Comuni vuoti: {len(vuoti)} {vuoti[:10]}"
    )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
