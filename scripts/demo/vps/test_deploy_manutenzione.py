"""Blocco Caddy della finestra di manutenzione e pagina che risponde mentre la demo è spenta.

Si eseguono da questa cartella: python3 -m unittest test_deploy_manutenzione
"""

import importlib.util
from pathlib import Path
import re
import unittest

CARTELLA = Path(__file__).resolve().parent
_spec = importlib.util.spec_from_file_location("deploy", CARTELLA / "deploy.py")
deploy = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(deploy)


class BloccoManutenzioneTest(unittest.TestCase):

    def test_senza_pagina_resta_il_testo_semplice(self):
        blocco = deploy.maintenance_block(None)

        self.assertIn('respond "PICUS in manutenzione. Riprova tra pochi minuti." 503', blocco)
        self.assertIn("reverse_proxy 127.0.0.1:8090", blocco)
        self.assertNotIn("Content-Type", blocco)

    def test_la_pagina_va_in_un_heredoc_con_il_rientro_del_marcatore(self):
        blocco = deploy.maintenance_block("<p>Uno</p>\n\n  <p>Due</p>   \n")

        self.assertIn('header Content-Type "text/html; charset=utf-8"', blocco)
        self.assertIn('header Retry-After 120', blocco)
        self.assertIn('header Cache-Control "no-store"', blocco)
        corpo = blocco[blocco.index("<<MANUTENZIONE\n") + len("<<MANUTENZIONE\n"):blocco.index(" MANUTENZIONE 503")]
        righe = corpo.split("\n")
        # Ogni riga, anche quella vuota, comincia con il rientro del marcatore di chiusura, che Caddy toglie.
        self.assertEqual(righe, ["        <p>Uno</p>", "        ", "          <p>Due</p>", "       "])

    def test_rifiuta_una_pagina_che_chiuderebbe_l_heredoc(self):
        with self.assertRaisesRegex(RuntimeError, "marcatore"):
            deploy.maintenance_block("<pre>\nMANUTENZIONE\n</pre>")

    def test_rifiuta_una_variabile_d_ambiente_di_caddy(self):
        with self.assertRaisesRegex(RuntimeError, "variabile"):
            deploy.maintenance_block("<p>{$PICUS_DB_PASSWORD}</p>")


class PaginaManutenzioneTest(unittest.TestCase):
    PAGINA = (CARTELLA / "manutenzione.html").read_text(encoding="utf-8")

    def test_la_pagina_della_demo_entra_nel_blocco(self):
        blocco = deploy.maintenance_block(self.PAGINA)

        self.assertIn("<title>PICUS in manutenzione</title>", blocco)

    def test_non_carica_nulla_da_picus_spento(self):
        # Mentre la pagina risponde PICUS è spento: stili, script e immagini stanno tutti nella pagina.
        risorse = re.findall(r'(?:src|href)="([^"]*)"', self.PAGINA)
        caricate = [url for url in risorse if not url.startswith(("data:", "/stato", "https://strawberrypenguin.it"))]
        self.assertEqual(caricate, [])
        self.assertNotIn("<link rel=\"stylesheet\"", self.PAGINA)

    def test_torna_in_picus_solo_quando_la_risposta_non_e_piu_503(self):
        self.assertIn("risposta.status !== 503", self.PAGINA)
        self.assertIn('method: "HEAD"', self.PAGINA)


if __name__ == "__main__":
    unittest.main()
