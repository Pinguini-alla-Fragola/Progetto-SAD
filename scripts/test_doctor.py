"""Controlli dei prerequisiti di doctor.py."""

from contextlib import redirect_stdout
from io import StringIO
import json
from pathlib import Path
from tempfile import TemporaryDirectory
from types import SimpleNamespace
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


class SpazioDocker(unittest.TestCase):
    def test_il_preflight_misura_il_disco_windows_e_avvisa_con_poco_spazio(self):
        with TemporaryDirectory() as temp:
            radice = Path(temp)
            disco = radice / "Docker/wsl/disk/docker_data.vhdx"
            disco.parent.mkdir(parents=True)
            disco.touch()
            ambiente = {"APPDATA": temp, "LOCALAPPDATA": temp, "PROGRAMDATA": temp,
                        "DOCKER_CONTEXT": "desktop-linux"}
            esiti = ["Compose", "Docker Desktop\nlinux\n/var/lib/docker", "",
                     "npipe:////./pipe/dockerDesktopLinuxEngine"]
            with (mock.patch.object(doctor.sys, "platform", "win32"), mock.patch.dict(doctor.os.environ, ambiente),
                  mock.patch.object(doctor, "esegui", side_effect=esiti),
                  mock.patch.object(doctor, "porta_libera", return_value=True),
                  mock.patch.object(doctor.shutil, "disk_usage", return_value=SimpleNamespace(free=doctor.GIB // 4)) as misura,
                  redirect_stdout(StringIO()) as uscita):
                self.assertEqual(doctor.controlla(doctor.ConfigurazioneCompose(demo=True), solo_avvio=True), 0)
            misura.assert_called_once_with(disco.parent.resolve())
            self.assertIn("AVVISO  Spazio disco Docker:", uscita.getvalue())
            self.assertIn("almeno 10 GiB", uscita.getvalue())

    def test_docker_desktop_usa_la_posizione_configurata(self):
        with TemporaryDirectory() as temp:
            radice = Path(temp)
            cartella_impostazioni = radice / "Docker"
            cartella_impostazioni.mkdir()
            dati_vm = radice / "dati-vm"
            dati_wsl = radice / "dati-wsl"
            dati_vm.mkdir()
            dati_wsl.mkdir()
            casi = [
                ("settings-store.json", {"DataFolder": str(dati_vm)}, dati_vm),
                ("settings-store.json", {"CustomWslDistroDir": str(dati_wsl)}, dati_wsl),
                ("settings-store.json", {"DataFolder": str(dati_vm), "CustomWslDistroDir": str(dati_wsl),
                                         "WslEngineEnabled": True}, dati_wsl),
                ("settings.json", {"dataFolder": str(dati_vm), "customWslDistroDir": str(dati_wsl),
                                   "wslEngineEnabled": True}, dati_wsl),
                ("settings.json", {"dataFolder": str(dati_vm), "customWslDistroDir": str(dati_wsl),
                                   "wslEngineEnabled": False}, dati_vm),
                ("settings-store.json", {"DataFolder": str(dati_vm), "CustomWslDistroDir": str(dati_wsl)},
                 None),
            ]
            with (mock.patch.object(doctor.sys, "platform", "win32"),
                  mock.patch.dict(doctor.os.environ, {"APPDATA": temp, "LOCALAPPDATA": temp})):
                for nome, valori, atteso in casi:
                    with self.subTest(file=nome, impostazioni=valori):
                        impostazioni = cartella_impostazioni / nome
                        impostazioni.write_text(json.dumps(valori), encoding="utf-8")
                        try:
                            self.assertEqual(doctor.cartella_dati_docker_desktop(), atteso)
                        finally:
                            impostazioni.unlink()

    def test_wsl_senza_percorso_personalizzato_cerca_solo_il_disco_wsl(self):
        with TemporaryDirectory() as temp:
            radice = Path(temp)
            disco_vm = radice / "Docker/vm-data/DockerDesktop.vhdx"
            disco_vm.parent.mkdir(parents=True)
            disco_vm.touch()
            impostazioni = radice / "Docker/settings-store.json"
            impostazioni.write_text(json.dumps({"DataFolder": str(disco_vm.parent), "WslEngineEnabled": True}),
                                    encoding="utf-8")
            with (mock.patch.object(doctor.sys, "platform", "win32"),
                  mock.patch.dict(doctor.os.environ, {"APPDATA": temp, "LOCALAPPDATA": temp, "PROGRAMDATA": temp})):
                self.assertIsNone(doctor.cartella_dati_docker_desktop())
                disco_wsl = radice / "Docker/wsl/disk/docker_data.vhdx"
                disco_wsl.parent.mkdir(parents=True)
                disco_wsl.touch()
                self.assertEqual(doctor.cartella_dati_docker_desktop(), disco_wsl.parent.resolve())

    def test_il_motore_nativo_misura_la_sua_cartella_dati(self):
        with TemporaryDirectory() as temp:
            with (mock.patch.dict(doctor.os.environ, {"DOCKER_HOST": "unix:///var/run/docker.sock"}, clear=True),
                  mock.patch.object(doctor.shutil, "disk_usage", return_value=SimpleNamespace(free=10 * doctor.GIB)) as misura,
                  redirect_stdout(StringIO()) as uscita):
                doctor.segnala_spazio_docker(f"Ubuntu\nlinux\n{temp}")
            misura.assert_called_once_with(Path(temp).resolve())
            self.assertIn("OK      Spazio disco Docker: 10.0 GiB", uscita.getvalue())

    def test_un_motore_remoto_non_misura_il_disco_locale(self):
        with (mock.patch.dict(doctor.os.environ, {"DOCKER_HOST": "ssh://esempio.test"}, clear=True),
              mock.patch.object(doctor.shutil, "disk_usage") as misura, redirect_stdout(StringIO()) as uscita):
            doctor.segnala_spazio_docker("Ubuntu\nlinux\n/var/lib/docker")
        misura.assert_not_called()
        self.assertIn("Spazio disco Docker non verificato", uscita.getvalue())


if __name__ == "__main__":
    unittest.main()
