"""Topologia scritta nel GeoJSON della mappa, senza rete."""
import json
import unittest
from pathlib import Path

import genera_catalogo_campania as catalogo

RADICE = Path(__file__).resolve().parents[1]


def quadrato(x, codice, sigla):
    return {
        "properties": {"codiceCatalogo": codice, "siglaProvincia": sigla},
        "geometry": {"type": "Polygon", "coordinates": [[[x, 0], [x + 1, 0], [x + 1, 1], [x, 1], [x, 0]]]},
    }


class Topologia(unittest.TestCase):
    def test_adiacenti_costa_e_confini_tra_province(self):
        geojson = catalogo.aggiungi_topologia(
            {"features": [quadrato(0, "a", "NA"), quadrato(1, "b", "NA"), quadrato(2, "c", "CE")]})

        self.assertEqual([f["properties"]["adiacenti"] for f in geojson["features"]], [["b"], ["a", "c"], ["b"]])
        self.assertIn(geojson["confini"]["province"]["coordinates"], ([[[2, 0], [2, 1]]], [[[2, 1], [2, 0]]]))
        esterni = geojson["confini"]["esterni"]["coordinates"]
        self.assertEqual(sum(len(linea) - 1 for linea in esterni), 8)
        self.assertEqual(len(esterni), 1, "la costa dei tre quadrati è una sola linea chiusa")

    def test_un_contatto_in_un_solo_punto_non_rende_adiacenti(self):
        diagonale = {
            "properties": {"codiceCatalogo": "d", "siglaProvincia": "NA"},
            "geometry": {"type": "Polygon", "coordinates": [[[1, 1], [2, 1], [2, 2], [1, 2], [1, 1]]]},
        }
        geojson = catalogo.aggiungi_topologia({"features": [quadrato(0, "a", "NA"), diagonale]})

        self.assertEqual([f["properties"]["adiacenti"] for f in geojson["features"]], [[], []])


class FileGenerato(unittest.TestCase):
    def test_il_geojson_ha_la_topologia_che_il_generatore_ricalcola(self):
        geojson = json.loads(
            (RADICE / "src/main/resources/static/dati/comuni-campania-istat-2026.json").read_text(encoding="utf-8"))
        scritta = json.dumps(geojson, sort_keys=True)

        self.assertEqual(json.dumps(catalogo.aggiungi_topologia(geojson), sort_keys=True), scritta)


if __name__ == "__main__":
    unittest.main()
