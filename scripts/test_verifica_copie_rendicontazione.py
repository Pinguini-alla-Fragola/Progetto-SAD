from pathlib import Path
from tempfile import TemporaryDirectory
import unittest

import verifica_copie_rendicontazione as verifica

REGOLE = """package it.unina.picus.%s;

import java.util.List;

/** %s */
class RegoleScheda {
    static final String PERCORSO = "/api/monitoraggio/**";  // %s
    static final int MASSIMO = %d;
}
"""


class VerificaCopieRendicontazioneTest(unittest.TestCase):
    def setUp(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.radice = Path(directory.name)
        self.originale = verifica.ORIGINALI[1] / "interno/dominio/RegoleScheda.java"
        self.copia = verifica.SERVIZIO / "dominio/RegoleScheda.java"
        self.scrivi(self.originale, REGOLE % ("monitoraggio", "Regole.", "originale", 10))
        self.scrivi(self.copia, REGOLE % ("rendicontazione", "Regole del servizio.", "copia", 10))
        self.ammetti("")
        for base in (Path(), Path("rendicontazione")):
            self.scrivi(base / verifica.MODELLI / "scheda-operatore.xlsx", "modello")

    def scrivi(self, percorso, testo):
        file = self.radice / percorso
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(testo, encoding="utf-8")

    def ammetti(self, nomi):
        self.scrivi(verifica.DIVERSI, nomi)

    def test_package_import_e_commenti_non_contano(self):
        self.assertEqual(verifica.errori(self.radice), [])

    def test_una_correzione_in_una_sola_copia_si_ferma(self):
        self.scrivi(self.copia, REGOLE % ("rendicontazione", "Regole.", "copia", 11))

        errori = verifica.errori(self.radice)

        self.assertEqual(len(errori), 1)
        self.assertIn("RegoleScheda.java", errori[0])

    def test_una_stringa_con_asterischi_non_nasconde_il_codice(self):
        coda = 'class A {\n    String a = "/api/**";\n    int b = %d;\n    /* fine */\n}\n'
        self.scrivi(self.originale, coda % 1)
        self.scrivi(self.copia, coda % 2)

        self.assertEqual(len(verifica.errori(self.radice)), 1)

    def test_le_differenze_volute_passano_solo_finche_esistono(self):
        self.ammetti("RegoleScheda.java\n")
        self.assertIn("toglilo", verifica.errori(self.radice)[0])

        self.scrivi(self.copia, REGOLE % ("rendicontazione", "Regole.", "copia", 11))
        self.assertEqual(verifica.errori(self.radice), [])

    def test_un_file_presente_solo_nel_servizio_non_ha_un_originale(self):
        self.scrivi(verifica.SERVIZIO / "dominio/LimiteEsportazioni.java", "class LimiteEsportazioni { }")

        self.assertEqual(verifica.errori(self.radice), [])

    def test_i_modelli_excel_devono_coincidere(self):
        self.scrivi(verifica.MODELLI / "scheda-operatore.xlsx", "modello nuovo")
        self.scrivi(verifica.MODELLI / "conteggi-opt.xlsx", "modello")

        errori = verifica.errori(self.radice)

        self.assertEqual([errore.split(":")[0] for errore in errori], ["conteggi-opt.xlsx", "scheda-operatore.xlsx"])


if __name__ == "__main__":
    unittest.main()
