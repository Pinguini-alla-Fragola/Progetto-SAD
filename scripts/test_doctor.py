"""Controlli di doctor.py per lo stack di esercizio."""

import json
import unittest
from unittest import mock

import doctor


def configurazione_json(**variabili):
    return json.dumps({"services": {"picus-webapp": {"environment": variabili}}})


class ControlliEsercizio(unittest.TestCase):
    def esiti(self, demo=False, **variabili):
        configurazione = doctor.ConfigurazioneCompose(demo=demo)
        with mock.patch.object(doctor, "esegui", return_value=configurazione_json(**variabili)):
            return {nome: riuscito for nome, riuscito, _ in doctor.controlli_esercizio(configurazione, True)}

    def test_env_minimale_elenca_le_variabili_obbligatorie(self):
        esiti = self.esiti(PICUS_APP_BASE_URL=None, PICUS_IMPOSTAZIONI_PASSWORD=None,
                           PICUS_OSCURAMENTO_CHIAVE_IMPRONTE="", PICUS_MAIL_HOST="smtp.esempio.it")
        self.assertEqual(
            [nome for nome, riuscito in esiti.items() if not riuscito],
            ["PICUS_APP_BASE_URL in https", "PICUS_MAIL_FROM", "PICUS_IMPOSTAZIONI_PASSWORD",
             "PICUS_OSCURAMENTO_CHIAVE_IMPRONTE"],
        )

    def test_indirizzo_in_http_non_basta(self):
        self.assertFalse(self.esiti(PICUS_APP_BASE_URL="http://picus.esempio.it")["PICUS_APP_BASE_URL in https"])

    def test_senza_posta_il_mittente_non_serve(self):
        self.assertTrue(self.esiti(PICUS_MAIL_HOST=None)["PICUS_MAIL_FROM"])

    def test_configurazione_completa(self):
        esiti = self.esiti(
            PICUS_APP_BASE_URL="https://picus.esempio.it", PICUS_MAIL_HOST="smtp.esempio.it",
            PICUS_MAIL_FROM="noreply@esempio.it", PICUS_IMPOSTAZIONI_PASSWORD="impostazioni-42",
            PICUS_OSCURAMENTO_CHIAVE_IMPRONTE="x" * 32,
        )
        self.assertTrue(all(esiti.values()))

    def test_la_demo_non_controlla_le_variabili_di_esercizio(self):
        self.assertEqual(self.esiti(demo=True), {})

    def test_compose_non_configurata_non_controlla_le_variabili(self):
        configurazione = doctor.ConfigurazioneCompose(demo=False)
        self.assertEqual(doctor.controlli_esercizio(configurazione, False), [])

    def test_configurazione_illeggibile_segnala_la_mancata_verifica(self):
        configurazione = doctor.ConfigurazioneCompose(demo=False)
        with mock.patch.object(doctor, "esegui", return_value=None):
            esiti = doctor.controlli_esercizio(configurazione, True)
        self.assertEqual([(nome, riuscito) for nome, riuscito, _ in esiti], [("Variabili di esercizio", False)])

    def verifica_soglia(self, variabile, casi):
        for valore, valido in casi:
            with self.subTest(variabile=variabile, valore=valore):
                self.assertEqual(self.esiti(**{variabile: valore})[variabile], valido)

    def test_password_impostazioni_alla_soglia_del_server(self):
        # Punti di codice, come codePointCount: 12 emoji sono 12 caratteri anche se occupano 48 byte.
        self.verifica_soglia("PICUS_IMPOSTAZIONI_PASSWORD", [
            ("x", False), ("x" * 11, False), ("x" * 12, True), (" " * 12, False),
            ("\U0001F353" * 11, False), ("\U0001F353" * 12, True), ("x" * 72, True), ("x" * 73, False),
        ])

    def test_chiave_impronte_alla_soglia_del_server(self):
        # Byte UTF-8, come getBytes(UTF_8): 8 emoji fanno 32 byte, 31 byte con una lettera in meno non bastano.
        self.verifica_soglia("PICUS_OSCURAMENTO_CHIAVE_IMPRONTE", [
            ("x", False), ("x" * 31, False), ("x" * 32, True), (" " * 32, False),
            ("\U0001F353" * 8, True), ("\U0001F353" * 7 + "xxx", False),
        ])


if __name__ == "__main__":
    unittest.main()
