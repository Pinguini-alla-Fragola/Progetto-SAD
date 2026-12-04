"""File Compose scelti dal launcher della demo, senza avviare Docker."""
import subprocess
import unittest
from unittest import mock

import demo_coordinamento as demo


def file_compose(comando):
    """Elenca i file passati con -f, nell'ordine in cui Compose li unisce."""
    return [comando[i + 1] for i, parola in enumerate(comando) if parola == "-f"]


class FileCompose(unittest.TestCase):
    def setUp(self):
        avvio = mock.patch.object(demo.subprocess, "run", return_value=subprocess.CompletedProcess([], 0))
        self.run = avvio.start()
        self.addCleanup(avvio.stop)

    def comando(self, **opzioni):
        demo.compose("up", **opzioni)
        return self.run.call_args.args[0]

    def test_senza_mailpit_attiva_il_profilo_demo(self):
        self.assertEqual(file_compose(self.comando()), ["docker-compose.yml", "docker-compose.demo.yml"])

    def test_con_mailpit_l_override_mailpit_segue_quello_demo(self):
        comando = self.comando(mailpit=True)
        self.assertEqual(
            file_compose(comando), ["docker-compose.yml", "docker-compose.demo.yml", "docker-compose.mailpit.yml"])
        self.assertIn("--profile", comando)

    def test_progetto_compose_dedicato(self):
        comando = self.comando()
        self.assertEqual(comando[comando.index("-p") + 1], "picus-demo-coordinamento")


if __name__ == "__main__":
    unittest.main()
