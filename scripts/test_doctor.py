"""Controlli di doctor.py: configurazione di Compose e variabili dello stack di esercizio."""

import json
import os
import shutil
import subprocess
import unittest
from unittest import mock

import doctor


# Come li stampa Compose quando .env non ha le password del servizio di Rendicontazione e del broker.
ERRORI_COMPOSE = """\
error while interpolating services.picus-broker.environment.RABBITMQ_DEFAULT_PASS: required variable PICUS_BROKER_PASSWORD is missing a value: Imposta PICUS_BROKER_PASSWORD nel file .env
error while interpolating services.picus-db.environment.RENDICONTAZIONE_DB_PASSWORD: required variable RENDICONTAZIONE_DB_PASSWORD is missing a value: Imposta RENDICONTAZIONE_DB_PASSWORD nel file .env
error while interpolating services.picus-webapp.environment.PICUS_BROKER_URL: required variable PICUS_BROKER_PASSWORD is missing a value: Imposta PICUS_BROKER_PASSWORD nel file .env
"""
CONFIGURAZIONI = {
    "demo con Mailpit": doctor.ConfigurazioneCompose(demo=True, mailpit=True),
    "esercizio": doctor.ConfigurazioneCompose(demo=False),
}


def compose_disponibile():
    try:
        return subprocess.run(["docker", "compose", "version"], capture_output=True, timeout=10).returncode == 0
    except (OSError, subprocess.TimeoutExpired):
        return False


class ConfigurazioneCompose(unittest.TestCase):
    def verifica(self, uscita, codice=1, demo=False):
        esito = subprocess.CompletedProcess([], codice, stdout=uscita)
        with mock.patch.object(doctor, "avvia_comando", return_value=esito):
            return doctor.verifica_configurazione(doctor.ConfigurazioneCompose(demo=demo))

    def test_nomina_solo_le_variabili_mancanti_una_volta_e_in_ordine(self):
        self.assertEqual(
            self.verifica(ERRORI_COMPOSE),
            (False, "Mancano RENDICONTAZIONE_DB_PASSWORD e PICUS_BROKER_PASSWORD: "
                    "impostale in .env come in .env.example."),
        )

    def test_una_sola_variabile_mancante(self):
        uscita = "required variable PICUS_DEMO_PASSWORD is missing a value: Imposta PICUS_DEMO_PASSWORD nel file .env"
        self.assertEqual(self.verifica(uscita, demo=True),
                         (False, "Manca PICUS_DEMO_PASSWORD: impostala in .env come in .env.example."))

    def test_altro_errore_elenca_tutte_le_obbligatorie(self):
        for demo, attese in ((False, "PICUS_DB_PASSWORD, RENDICONTAZIONE_DB_PASSWORD e PICUS_BROKER_PASSWORD"),
                             (True, "PICUS_DB_PASSWORD, RENDICONTAZIONE_DB_PASSWORD, PICUS_BROKER_PASSWORD e "
                                    "PICUS_DEMO_PASSWORD")):
            with self.subTest(demo=demo):
                riuscita, rimedio = self.verifica("yaml: line 3: did not find expected key", demo=demo)
                self.assertFalse(riuscita)
                self.assertIn(attese, rimedio)

    def test_configurazione_valida(self):
        self.assertEqual(self.verifica("", codice=0), (True, ""))


@unittest.skipUnless(compose_disponibile(), "serve Docker Compose")
class VariabiliObbligatorieDeiFileCompose(unittest.TestCase):
    """Con i file Compose veri: bastano le variabili obbligatorie di doctor (le stesse del README e di .env.example)."""

    def ambiente(self, variabili):
        # Senza .env e senza variabili dello stack ereditate: conta solo quello che il test imposta.
        pulito = {nome: valore for nome, valore in os.environ.items()
                  if not nome.startswith(("PICUS_", "RENDICONTAZIONE_", "STATO_", "COMPOSE_"))}
        return {**pulito, "COMPOSE_DISABLE_ENV_FILE": "true", **dict.fromkeys(variabili, "prova42")}

    def verifica(self, configurazione, variabili):
        ambiente = self.ambiente(variabili)
        avvia = doctor.avvia_comando
        with mock.patch.object(doctor, "avvia_comando", side_effect=lambda *c, env=None: avvia(*c, env=ambiente)):
            return doctor.verifica_configurazione(configurazione)

    def test_le_obbligatorie_bastano_in_demo_e_in_esercizio(self):
        for nome, configurazione in CONFIGURAZIONI.items():
            with self.subTest(configurazione=nome):
                obbligatorie = doctor.variabili_obbligatorie(configurazione)
                self.assertEqual(self.verifica(configurazione, obbligatorie), (True, ""))

    def test_collegamenti_locali_del_monitor_e_indirizzi_personalizzati(self):
        for nome, configurazione in CONFIGURAZIONI.items():
            ambiente = self.ambiente(doctor.variabili_obbligatorie(configurazione))
            for stato, accesso in (("", ""), ("https://stato.esempio.it/", "https://picus.esempio.it/login")):
                with self.subTest(configurazione=nome, stato=stato):
                    ambiente.update(PICUS_STATO_URL=stato, STATO_URL_ACCESSO=accesso)
                    testo = doctor.esegui(*configurazione.comando, "config", "--format", "json", env=ambiente)
                    servizi = json.loads(testo)["services"]
                    self.assertEqual(servizi["picus-webapp"]["environment"]["PICUS_STATO_URL"],
                                     stato or "http://localhost:8090/stato/")
                    self.assertEqual(servizi["picus-stato"]["environment"]["STATO_URL_ACCESSO"],
                                     accesso or "http://localhost:8080/login")
                    self.assertEqual(servizi["picus-stato"]["depends_on"]["picus-webapp"]["condition"],
                                     "service_healthy")

    def test_ogni_obbligatoria_mancante_e_nominata(self):
        for nome, configurazione in CONFIGURAZIONI.items():
            obbligatorie = doctor.variabili_obbligatorie(configurazione)
            for mancante in obbligatorie:
                with self.subTest(configurazione=nome, mancante=mancante):
                    riuscita, rimedio = self.verifica(
                        configurazione, [variabile for variabile in obbligatorie if variabile != mancante])
                    self.assertFalse(riuscita)
                    self.assertEqual(rimedio, f"Manca {mancante}: impostala in .env come in .env.example.")


def configurazione_json(**variabili):
    return json.dumps({"services": {"picus-webapp": {"environment": variabili}}})


class ControlliEsercizio(unittest.TestCase):
    def esiti(self, demo=False, **variabili):
        configurazione = doctor.ConfigurazioneCompose(demo=demo)
        with mock.patch.object(doctor, "esegui", return_value=configurazione_json(**variabili)):
            return {nome: riuscito for nome, riuscito, _ in doctor.controlli_variabili(configurazione, True)}

    def test_env_minimale_elenca_le_variabili_obbligatorie(self):
        esiti = self.esiti(PICUS_APP_BASE_URL=None, PICUS_IMPOSTAZIONI_PASSWORD=None,
                           PICUS_AGENTI_CHIAVE_PSEUDONIMI="", PICUS_OSCURAMENTO_CHIAVE_IMPRONTE="", PICUS_MAIL_HOST="smtp.esempio.it")
        self.assertEqual(
            [nome for nome, riuscito in esiti.items() if not riuscito],
            ["PICUS_APP_BASE_URL in https", "PICUS_MAIL_FROM", "PICUS_IMPOSTAZIONI_PASSWORD",
             "PICUS_AGENTI_CHIAVE_PSEUDONIMI", "PICUS_AGENTI_CHIAVE_FIRMA", "PICUS_OSCURAMENTO_CHIAVE_IMPRONTE"],
        )

    def test_indirizzo_in_http_non_basta(self):
        self.assertFalse(self.esiti(PICUS_APP_BASE_URL="http://picus.esempio.it")["PICUS_APP_BASE_URL in https"])

    def test_senza_posta_il_mittente_non_serve(self):
        self.assertTrue(self.esiti(PICUS_MAIL_HOST=None)["PICUS_MAIL_FROM"])

    def test_configurazione_completa(self):
        esiti = self.esiti(
            PICUS_APP_BASE_URL="https://picus.esempio.it", PICUS_MAIL_HOST="smtp.esempio.it",
            PICUS_MAIL_FROM="noreply@esempio.it", PICUS_IMPOSTAZIONI_PASSWORD="impostazioni-42",
            PICUS_OSCURAMENTO_CHIAVE_IMPRONTE="x" * 32, PICUS_AGENTI_CHIAVE_PSEUDONIMI="y" * 32,
            PICUS_AGENTI_CHIAVE_FIRMA="z" * 32,
        )
        self.assertTrue(all(esiti.values()))

    def test_la_demo_non_controlla_le_variabili_di_esercizio(self):
        self.assertEqual(self.esiti(demo=True), {})

    def test_in_demo_la_password_delle_impostazioni_si_controlla_solo_se_impostata(self):
        nome = "PICUS_IMPOSTAZIONI_PASSWORD"
        for valore in (None, ""):
            self.assertEqual(self.esiti(demo=True, **{nome: valore}), {})
        for valore, valido in (("x" * 11, False), (" " * 12, False), ("x" * 12, True),
                               ("è" * 36, True), ("è" * 37, False)):
            with self.subTest(valore=valore):
                self.assertEqual(self.esiti(demo=True, **{nome: valore}), {nome: valido})

    def test_in_demo_la_chiave_puo_mancare_ma_non_essere_corta(self):
        nome = "PICUS_AGENTI_CHIAVE_PSEUDONIMI"
        for valore in (None, "", "  "):
            self.assertEqual(self.esiti(demo=True, **{nome: valore}), {})
        self.assertEqual(self.esiti(demo=True, **{nome: "x" * 31 + " "}), {nome: False})
        self.assertEqual(self.esiti(demo=True, **{nome: "è" * 16}), {nome: True})

    def test_in_demo_la_chiave_di_firma_puo_mancare_ma_non_essere_corta(self):
        nome = "PICUS_AGENTI_CHIAVE_FIRMA"
        for valore in (None, "", "  "):
            self.assertEqual(self.esiti(demo=True, **{nome: valore}), {})
        self.assertEqual(self.esiti(demo=True, **{nome: "x" * 31}), {nome: False})
        self.assertEqual(self.esiti(demo=True, **{nome: "x" * 32}), {nome: True})

    def test_compose_non_configurata_non_controlla_le_variabili(self):
        configurazione = doctor.ConfigurazioneCompose(demo=False)
        self.assertEqual(doctor.controlli_variabili(configurazione, False), [])

    def test_configurazione_illeggibile_segnala_la_mancata_verifica(self):
        configurazione = doctor.ConfigurazioneCompose(demo=False)
        with mock.patch.object(doctor, "esegui", return_value=None):
            esiti = doctor.controlli_variabili(configurazione, True)
        self.assertEqual([(nome, riuscito) for nome, riuscito, _ in esiti], [("Variabili della webapp", False)])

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

    def test_chiave_pseudonimi_in_byte(self):
        self.verifica_soglia("PICUS_AGENTI_CHIAVE_PSEUDONIMI", [
            ("x" * 31, False), ("x" * 32, True), ("è" * 16, True), (" " * 32, False),
        ])

    def test_chiave_firma_in_byte(self):
        self.verifica_soglia("PICUS_AGENTI_CHIAVE_FIRMA", [
            ("x" * 31, False), ("x" * 32, True), ("è" * 16, True), (" " * 32, False),
        ])

    def test_chiave_impronte_alla_soglia_del_server(self):
        # Byte UTF-8, come getBytes(UTF_8): 8 emoji fanno 32 byte, 31 byte con una lettera in meno non bastano.
        self.verifica_soglia("PICUS_OSCURAMENTO_CHIAVE_IMPRONTE", [
            ("x", False), ("x" * 31, False), ("x" * 32, True), (" " * 32, False),
            ("\U0001F353" * 8, True), ("\U0001F353" * 7 + "xxx", False),
        ])


if __name__ == "__main__":
    unittest.main()
