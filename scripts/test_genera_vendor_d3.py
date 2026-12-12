"""Il generatore del modulo D3 risponde alle opzioni senza scaricare nulla (#501)."""
from contextlib import redirect_stdout
from io import StringIO
import unittest
from unittest import mock

import genera_vendor_d3


class Opzioni(unittest.TestCase):
    def test_aiuto_senza_rete(self):
        senza_rete = mock.patch.object(genera_vendor_d3.urllib.request, "urlopen",
                                       side_effect=AssertionError("nessun download per --help"))
        with senza_rete as scarica, mock.patch("sys.argv", ["genera_vendor_d3.py", "--help"]), \
                redirect_stdout(StringIO()) as uscita, self.assertRaises(SystemExit) as fine:
            genera_vendor_d3.main()
        self.assertEqual(fine.exception.code, 0)
        self.assertIn("--verifica", uscita.getvalue())
        scarica.assert_not_called()

    def test_opzione_sconosciuta_senza_rete(self):
        with mock.patch.object(genera_vendor_d3, "genera") as genera, \
                mock.patch("sys.argv", ["genera_vendor_d3.py", "--sconosciuta"]), \
                mock.patch("sys.stderr", StringIO()), self.assertRaises(SystemExit) as fine:
            genera_vendor_d3.main()
        self.assertEqual(fine.exception.code, 2)
        genera.assert_not_called()


if __name__ == "__main__":
    unittest.main()
