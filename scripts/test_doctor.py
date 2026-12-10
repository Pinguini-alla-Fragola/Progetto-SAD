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

    def test_demo_e_compose_non_configurata_non_controllano(self):
        self.assertEqual(self.esiti(demo=True), {})
        configurazione = doctor.ConfigurazioneCompose(demo=False)
        self.assertEqual(doctor.controlli_esercizio(configurazione, False), [])

    def test_configurazione_illeggibile_segnala_la_mancata_verifica(self):
        configurazione = doctor.ConfigurazioneCompose(demo=False)
        with mock.patch.object(doctor, "esegui", return_value=None):
            esiti = doctor.controlli_esercizio(configurazione, True)
        self.assertEqual([(nome, riuscito) for nome, riuscito, _ in esiti], [("Variabili di esercizio", False)])

    def password(self, valore):
        return self.esiti(PICUS_IMPOSTAZIONI_PASSWORD=valore)["PICUS_IMPOSTAZIONI_PASSWORD"]

    def chiave(self, valore):
        return self.esiti(PICUS_OSCURAMENTO_CHIAVE_IMPRONTE=valore)["PICUS_OSCURAMENTO_CHIAVE_IMPRONTE"]

    def test_password_impostazioni_alla_soglia_del_server(self):
        password = self.password
        self.assertFalse(password("x"))
        self.assertFalse(password("x" * 11))
        self.assertTrue(password("x" * 12))
        self.assertFalse(password(" " * 12))
        # Punti di codice, come codePointCount: 12 emoji sono 12 caratteri anche se occupano 48 byte.
        self.assertFalse(password("\U0001F353" * 11))
        self.assertTrue(password("\U0001F353" * 12))
        self.assertTrue(password("x" * 72))
        self.assertFalse(password("x" * 73))

    def test_chiave_impronte_alla_soglia_del_server(self):
        chiave = self.chiave
        self.assertFalse(chiave("x"))
        self.assertFalse(chiave("x" * 31))
        self.assertTrue(chiave("x" * 32))
        self.assertFalse(chiave(" " * 32))
        # Byte UTF-8, come getBytes(UTF_8): 8 emoji fanno 32 byte, 31 byte con una lettera in meno non bastano.
        self.assertTrue(chiave("\U0001F353" * 8))
        self.assertFalse(chiave("\U0001F353" * 7 + "xxx"))


if __name__ == "__main__":
    unittest.main()
