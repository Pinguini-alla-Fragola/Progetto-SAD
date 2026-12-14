"""Regole di scelta della sede del municipio, senza rete."""
import json
import unittest
from pathlib import Path

import genera_municipi_campania as municipi

DATI = Path(__file__).resolve().parents[1] / "src/main/resources/static/dati"


class PrioritaNome(unittest.TestCase):
    def test_sede_esplicita_prima_di_un_nome_generico(self):
        casi = {"Municipio di Nola": 0, "Palazzo di Città": 0, "Palazzo Mattei": 1, "": 2}
        for nome, priorita in casi.items():
            with self.subTest(nome=nome):
                self.assertEqual(municipi.priorita_nome(nome), priorita)

    def test_uffici_distaccati_scartati(self):
        for nome in ("Municipalità 3", "Delegazione comunale di Ponticelli", "Ufficio Anagrafe", "Polizia Municipale"):
            with self.subTest(nome=nome):
                self.assertIsNone(municipi.priorita_nome(nome))


class FileGenerato(unittest.TestCase):
    """Controlla il file versionato prodotto dal generatore, che i test leggono dal repository."""

    @classmethod
    def setUpClass(cls):
        cls.sedi = json.loads((DATI / "municipi-campania.json").read_text(encoding="utf-8"))["municipi"]
        cls.comuni, _, _ = municipi.costruisci_indice_comuni(DATI / "comuni-campania-istat-2026.json")

    def test_un_municipio_per_ogni_comune(self):
        self.assertEqual(sorted(self.sedi), sorted(c.codice_istat for c in self.comuni))

    def test_ogni_municipio_e_nel_territorio_del_proprio_comune(self):
        fuori = [c.codice_istat for c in self.comuni if not c.contiene(*self.sedi[c.codice_istat])]
        self.assertEqual(fuori, [], "municipi fuori dal territorio del comune")


if __name__ == "__main__":
    unittest.main()
