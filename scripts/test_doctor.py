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

    def test_configurazione_illeggibile_non_aggiunge_controlli(self):
        configurazione = doctor.ConfigurazioneCompose(demo=False)
        with mock.patch.object(doctor, "esegui", return_value=None):
            self.assertEqual(doctor.controlli_esercizio(configurazione, True), [])


if __name__ == "__main__":
    unittest.main()
