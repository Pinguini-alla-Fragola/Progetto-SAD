"""Regole di scelta della sede del municipio, senza rete."""
import json
import unittest
from pathlib import Path

import genera_municipi_campania as municipi

RADICE = Path(__file__).resolve().parents[1]


class PrioritaNome(unittest.TestCase):
    def test_sede_esplicita_prima_di_un_nome_generico(self):
        self.assertEqual(municipi.priorita_nome("Municipio di Nola"), 0)
        self.assertEqual(municipi.priorita_nome("Palazzo di Città"), 0)
        self.assertEqual(municipi.priorita_nome("Palazzo Mattei"), 1)
        self.assertEqual(municipi.priorita_nome(""), 2)

    def test_uffici_distaccati_scartati(self):
        for nome in ("Municipalità 3", "Delegazione comunale di Ponticelli", "Ufficio Anagrafe", "Polizia Municipale"):
            self.assertIsNone(municipi.priorita_nome(nome), nome)


class FileGenerato(unittest.TestCase):
    def test_ogni_comune_ha_un_municipio_nel_proprio_territorio(self):
        dati = json.loads((RADICE / "src/main/resources/static/dati/municipi-campania.json").read_text(encoding="utf-8"))
        comuni, _, _ = municipi.costruisci_indice_comuni(
            RADICE / "src/main/resources/static/dati/comuni-campania-istat-2026.json")
        self.assertEqual(len(dati["municipi"]), len(comuni))
        fuori = [c.codice_istat for c in comuni if not c.contiene(*dati["municipi"][c.codice_istat])]
        self.assertEqual(fuori, [])


if __name__ == "__main__":
    unittest.main()
