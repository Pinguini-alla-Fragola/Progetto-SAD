"""Suddivisione delle classi di test Java fra i job paralleli del CI."""
from contextlib import redirect_stdout
from io import StringIO
import json
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

import suddividi_test_java as suddividi

REPORT = """<?xml version="1.0" encoding="UTF-8"?>
<testsuite name="{nome}" time="{secondi}" tests="{test}" errors="{errori}" skipped="{saltati}" failures="{falliti}"></testsuite>
"""


def report(nome, secondi, test=1, errori=0, saltati=0, falliti=0):
    return REPORT.format(nome=nome, secondi=secondi, test=test, errori=errori, saltati=saltati, falliti=falliti)


class Cartella(unittest.TestCase):
    def setUp(self):
        cartella = TemporaryDirectory()
        self.addCleanup(cartella.cleanup)
        self.cartella = Path(cartella.name)

    def scrivi(self, relativo, testo=""):
        file = self.cartella / relativo
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(testo, encoding="utf-8")
        return file


class ClassiDiTest(Cartella):
    def test_include_gli_stessi_nomi_di_surefire(self):
        for nome in ("a/TestAvvio.java", "a/RegolaTest.java", "b/RegoleTests.java", "b/CasoTestCase.java",
                     "a/Supporto.java", "a/TestSupporto.kt", "b/ClientHttp.java"):
            self.scrivi(nome)

        self.assertEqual(suddividi.classi_di_test(self.cartella),
                         ["a/RegolaTest.java", "a/TestAvvio.java", "b/CasoTestCase.java", "b/RegoleTests.java"])

    def test_senza_tempi_un_test_di_integrazione_pesa_piu_di_uno_puro(self):
        self.scrivi("PuroTest.java", "class PuroTest {}\n")
        self.scrivi("WebTest.java", "@SpringBootTest\nclass WebTest {}\n")

        self.scrivi("TaggatoTest.java", '@Tag("integrazione")\nclass TaggatoTest {}\n')

        pesi = suddividi.pesi_stimati(["PuroTest.java", "WebTest.java", "TaggatoTest.java"], self.cartella)

        self.assertGreater(pesi["WebTest.java"], pesi["PuroTest.java"])
        self.assertGreater(pesi["TaggatoTest.java"], pesi["PuroTest.java"])


class Dividi(unittest.TestCase):
    CLASSI = [f"Classe{i}Test.java" for i in range(10)]

    def test_ogni_classe_in_una_sola_parte(self):
        pesi = {classe: float(i + 1) for i, classe in enumerate(self.CLASSI)}

        parti = suddividi.dividi(self.CLASSI, pesi, 3)

        tutte = [classe for parte in parti for classe in parte]
        self.assertEqual(sorted(tutte), sorted(self.CLASSI))
        self.assertEqual(len(tutte), len(set(tutte)))

    def test_parti_bilanciate_sui_pesi(self):
        pesi = {"A.java": 50, "B.java": 40, "C.java": 30, "D.java": 30, "E.java": 20, "F.java": 10}

        parti = suddividi.dividi(list(pesi), pesi, 3)

        self.assertEqual(sorted(sum(pesi[c] for c in parte) for parte in parti), [60, 60, 60])

    def test_risultato_indipendente_dall_ordine_dei_file(self):
        pesi = {classe: 1.0 for classe in self.CLASSI}

        self.assertEqual(suddividi.dividi(self.CLASSI, pesi, 4), suddividi.dividi(self.CLASSI[::-1], pesi, 4))

    def test_piu_parti_che_classi_lascia_parti_vuote(self):
        self.assertEqual(suddividi.dividi(["A.java"], {"A.java": 1.0}, 2), [["A.java"], []])

    def test_zero_parti_rifiutato(self):
        with self.assertRaises(ValueError):
            suddividi.dividi(self.CLASSI, {}, 0)

    def test_una_classe_nuova_pesa_quanto_la_mediana(self):
        pesi = suddividi.pesi_misurati(["A.java", "B.java", "C.java", "Nuova.java"],
                                       {"A.java": 1.0, "B.java": 5.0, "C.java": 30.0, "Rimossa.java": 99.0})

        self.assertEqual(pesi, {"A.java": 1.0, "B.java": 5.0, "C.java": 30.0, "Nuova.java": 5.0})

    def test_senza_tempi_noti_non_ci_sono_pesi_misurati(self):
        self.assertIsNone(suddividi.pesi_misurati(["A.java"], {"Rimossa.java": 3.0}))


class TempiDaiReport(Cartella):
    def test_somma_le_classi_annidate_nel_file_che_le_contiene(self):
        for nome, secondi in (("it.picus.ATest", "1.5"), ("it.picus.ATest$Annidata", "2.25"), ("it.picus.BTest", "4")):
            self.scrivi(f"parte-1/TEST-{nome}.xml", report(nome, secondi))

        tempi = suddividi.tempi_dai_report([self.cartella / "parte-1"])

        self.assertEqual(tempi, {"it/picus/ATest.java": 3.75, "it/picus/BTest.java": 4.0})

    def test_legge_le_cartelle_di_tutte_le_parti(self):
        self.scrivi("parte-1/TEST-ATest.xml", report("ATest", "1"))
        self.scrivi("parte-2/TEST-BTest.xml", report("BTest", "2"))

        tempi = suddividi.tempi_dai_report([self.cartella / "parte-1", self.cartella / "parte-2"])

        self.assertEqual(tempi, {"ATest.java": 1.0, "BTest.java": 2.0})


class ConteggiDaiReport(Cartella):
    def test_somma_eseguiti_falliti_e_saltati_di_tutte_le_parti(self):
        self.scrivi("parte-1/TEST-ATest.xml", report("ATest", "1", test=5, falliti=1, saltati=2))
        self.scrivi("parte-2/TEST-BTest$Annidata.xml", report("BTest$Annidata", "1", test=3, errori=1))

        conteggi = suddividi.conteggi_dai_report([self.cartella / "parte-1", self.cartella / "parte-2"])

        self.assertEqual(conteggi, {"eseguiti": 8, "falliti": 2, "saltati": 2})


class LeggiTempi(Cartella):
    def test_file_assente_o_illeggibile_vale_nessun_tempo(self):
        casi = {"assente": None, "non JSON": "{", "non un oggetto": "[1, 2]"}
        for caso, contenuto in casi.items():
            with self.subTest(caso):
                percorso = self.cartella / "tempi.json"
                percorso.unlink(missing_ok=True)
                if contenuto is not None:
                    percorso.write_text(contenuto, encoding="utf-8")
                self.assertEqual(suddividi.leggi_tempi(percorso), {})

    def test_scarta_i_valori_non_numerici(self):
        percorso = self.scrivi("tempi.json", json.dumps({"A.java": 2, "B.java": "lento"}))

        self.assertEqual(suddividi.leggi_tempi(percorso), {"A.java": 2.0})


class Comandi(Cartella):
    def test_dividi_scrive_un_elenco_per_parte_con_tutte_le_classi_del_progetto(self):
        with redirect_stdout(StringIO()):
            self.assertEqual(suddividi.main(["dividi", "--parti", "3", "--uscita", str(self.cartella)]), 0)

        elenchi = [(self.cartella / f"parte-{n}.txt").read_text(encoding="utf-8").split() for n in (1, 2, 3)]
        self.assertEqual(sorted(c for elenco in elenchi for c in elenco), suddividi.classi_di_test())

    def test_tempi_scrive_il_json_dei_report(self):
        self.scrivi("report/TEST-it.ATest.xml", report("it.ATest", "2.5"))
        uscita = self.cartella / "tempi.json"

        with redirect_stdout(StringIO()):
            self.assertEqual(suddividi.main(["tempi", "--uscita", str(uscita), str(self.cartella / "report")]), 0)

        self.assertEqual(json.loads(uscita.read_text(encoding="utf-8")), {"it/ATest.java": 2.5})


if __name__ == "__main__":
    unittest.main()
