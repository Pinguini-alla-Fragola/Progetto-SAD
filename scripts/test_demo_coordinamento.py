"""Verifiche del launcher e del preflight, senza avviare Docker."""

from contextlib import redirect_stdout
from io import BytesIO, StringIO
import os
import re
import socket
import subprocess
import sys
import unittest
from unittest import mock

import demo_coordinamento as demo
import doctor
import terminale


def valori_opzione(comando, opzione):
    """Valori passati a un'opzione ripetibile di Compose, nell'ordine del comando."""
    return [comando[i + 1] for i, parola in enumerate(comando) if parola == opzione]


def file_compose(comando):
    """Elenca i file passati con -f, nell'ordine in cui Compose li unisce."""
    return valori_opzione(comando, "-f")


class TerminaleSimulato(StringIO):
    """Uscita o ingresso che si presenta come un terminale interattivo."""

    def isatty(self):
        return True


class FileCompose(unittest.TestCase):
    STATO = ["docker-compose.stato.yml", "docker-compose.stato-locale.yml"]

    def setUp(self):
        avvio = mock.patch.object(demo.subprocess, "run", return_value=subprocess.CompletedProcess([], 0))
        self.run = avvio.start()
        self.addCleanup(avvio.stop)

    def comando(self, **opzioni):
        demo.compose(doctor.ConfigurazioneCompose(**opzioni), "up")
        return self.run.call_args.args[0]

    def test_senza_mailpit_attiva_il_profilo_demo(self):
        self.assertEqual(file_compose(self.comando(demo=True)),
                         ["docker-compose.yml", "docker-compose.demo.yml", *self.STATO])

    def test_con_mailpit_l_override_mailpit_segue_quello_demo(self):
        comando = self.comando(demo=True, mailpit=True, oscuramento=True)
        self.assertEqual(
            file_compose(comando), ["docker-compose.yml", "docker-compose.demo.yml", "docker-compose.mailpit.yml",
                                    *self.STATO])
        self.assertEqual(valori_opzione(comando, "--profile"), ["oscuramento"])

    def test_progetto_compose_dedicato(self):
        comando = self.comando(demo=True)
        self.assertEqual(comando[comando.index("-p") + 1], "picus-demo-coordinamento")

    def test_esercizio_si_avvia_senza_profilo_demo(self):
        comando = self.comando(demo=False, oscuramento=False)
        self.assertEqual(file_compose(comando), ["docker-compose.yml", *self.STATO])
        self.assertNotIn("-p", comando)
        self.assertEqual(self.run.call_args.kwargs["env"]["COMPOSE_PROFILES"], "")

    def test_compose_usa_il_progresso_adatto_al_terminale(self):
        for interattivo, ansi, progresso in [(True, "always", "tty"), (False, "never", "plain")]:
            with self.subTest(interattivo=interattivo):
                with mock.patch.object(terminale, "supporta_ansi", return_value=interattivo):
                    comando = self.comando()
                self.assertEqual(comando[-5:], ["--ansi", ansi, "--progress", progresso, "up"])

    def test_disattivare_mailpit_e_oscuramento_ferma_le_istanze_precedenti(self):
        demo.arresta_opzioni_disattivate(doctor.ConfigurazioneCompose(demo=True, oscuramento=False))
        self.assertEqual([chiamata.args[0][-2:] for chiamata in self.run.call_args_list],
                         [["stop", "mailpit"], ["stop", "picus-oscuramento"]])

    def test_arresto_demo_include_tutti_i_profili_e_mailpit(self):
        with redirect_stdout(StringIO()):
            self.assertEqual(demo.arresta_picus(doctor.ConfigurazioneCompose(demo=True, oscuramento=False)), 0)
        comando = self.run.call_args.args[0]
        self.assertIn("docker-compose.mailpit.yml", file_compose(comando))
        self.assertEqual(file_compose(comando)[-2:], self.STATO)
        self.assertEqual(comando[-5:], ["--profile", "*", "down", "--timeout", "45"])
        self.assertNotIn("--volumes", comando)


class FixtureCoordinamento(unittest.TestCase):
    """La fixture della demo si applica una sola volta per volume (#497)."""

    def setUp(self):
        self.sql = (doctor.RADICE / "scripts/db/demo-coordinamento.sql").read_text(encoding="utf-8")

    def parti(self):
        coordinamento, _ = self.sql.split("\\endif\n\n", 1)
        prima, resto = coordinamento.split("\\if :carica_coordinamento\n")
        applicazione, resto = resto.split("\\elif :registra_volume_esistente\n")
        registrazione, gia_caricata = resto.split("\\else\n")
        return prima, applicazione, registrazione, gia_caricata

    def test_modifiche_e_controlli_solo_al_primo_caricamento(self):
        prima, applicazione, registrazione, gia_caricata = self.parti()
        self.assertIn("picus_demo.fixture where nome = 'coordinamento-v1'", prima)
        self.assertIn("as carica_coordinamento", prima)
        for istruzione in ("insert into", "update ", "raise exception"):
            with self.subTest(istruzione=istruzione):
                self.assertNotIn(istruzione, prima)
                self.assertNotIn(istruzione, gia_caricata)
                self.assertIn(istruzione, applicazione)
        self.assertTrue(applicazione.rstrip().endswith("insert into picus_demo.fixture (nome) values ('coordinamento-v1');"))
        self.assertEqual(len(gia_caricata.splitlines()), 1)
        self.assertTrue(gia_caricata.startswith("\\echo"))

    def test_volume_inizializzato_senza_marcatore_conserva_i_valori(self):
        prima, applicazione, registrazione, _ = self.parti()
        # La versione precedente lasciava sempre un'offerta di OPT B e le misure dell'operatore demo, che PICUS non
        # cancella mai. Il riconoscimento non dipende dal codice della misura, che il Banco può cambiare.
        self.assertIn("join utenze_account a on a.id = o.opt_id and a.email = 'opt-b@picus.test'", prima)
        self.assertIn("join utenze_account a on a.id = om.account_id", prima)
        self.assertIn("a.email = 'operatore@picus.test' and a.ruolo = 'OPERATORE')", prima)
        self.assertNotIn("codice", prima.split("with stato as")[1])
        self.assertIn("senza_marcatore and not gia_inizializzato as carica_coordinamento", prima)
        self.assertIn("senza_marcatore and gia_inizializzato as registra_volume_esistente", prima)
        for istruzione in ("update ", "raise exception", "catalogo_", "utenze_"):
            with self.subTest(istruzione=istruzione):
                self.assertNotIn(istruzione, registrazione)
        self.assertEqual([riga for riga in registrazione.splitlines() if not riga.startswith("\\echo")],
                         ["insert into picus_demo.fixture (nome) values ('coordinamento-v1');"])


class Avvio(unittest.TestCase):
    def test_menu_consente_di_attivare_le_opzioni_della_demo(self):
        with mock.patch("builtins.input", side_effect=["3", "1", "s", "s"]), redirect_stdout(StringIO()) as uscita:
            configurazione, dati_fittizi = demo.menu()
        self.assertEqual(configurazione, doctor.ConfigurazioneCompose(demo=True, mailpit=True))
        self.assertIn("  PICUS  |  Avvio locale", uscita.getvalue())
        self.assertNotIn("RizzoPII", uscita.getvalue())
        self.assertTrue(dati_fittizi)

    def test_menu_esercizio_non_chiede_opzioni_della_demo(self):
        with mock.patch("builtins.input", side_effect=["2"]), redirect_stdout(StringIO()):
            configurazione, dati_fittizi = demo.menu()
        self.assertEqual(configurazione, doctor.ConfigurazioneCompose())
        self.assertFalse(dati_fittizi)

    def test_default_da_script_e_opzioni_demo(self):
        casi = {"--detach": doctor.ConfigurazioneCompose(),
                "--mailpit": doctor.ConfigurazioneCompose(demo=True, mailpit=True),
                "--dati-fittizi": doctor.ConfigurazioneCompose(demo=True)}
        for opzione, attesa in casi.items():
            with self.subTest(opzione=opzione), mock.patch.object(demo.sys, "stdin", StringIO()):
                self.assertEqual(demo.leggi_scelte([opzione]).configurazione, attesa)

    def test_attesa_usa_lo_stato_del_container(self):
        esiti = [subprocess.CompletedProcess([], 0, stdout=f"running {stato}\n")
                 for stato in ("starting", "healthy")]
        with mock.patch.object(demo, "compose", side_effect=esiti) as compose, mock.patch.object(demo, "sleep"):
            demo.attendi_picus(doctor.ConfigurazioneCompose())
        self.assertEqual(compose.call_count, 2)
        self.assertTrue(all(c.args[1] == "ps" for c in compose.call_args_list))

    def test_preflight_fallito_impedisce_l_avvio(self):
        with (mock.patch.object(doctor, "controlla", return_value=1) as controlla,
              mock.patch.object(demo, "compose") as compose, redirect_stdout(StringIO())):
            self.assertEqual(demo.main(["--mailpit", "--dati-fittizi"]), 1)
        controlla.assert_called_once_with(doctor.ConfigurazioneCompose(demo=True, mailpit=True), solo_avvio=True)
        compose.assert_not_called()

    def test_errori_del_database_vengono_segnalati_senza_attendere(self):
        configurazione = doctor.ConfigurazioneCompose(demo=True, mailpit=True)
        esito = subprocess.CompletedProcess([], 0, stdout="exited\n")
        errori = (
            ('FATAL: password authentication failed for user "picus"', "PICUS_DB_PASSWORD"),
            ("Migration checksum mismatch for migration version 37", "Flyway 37"),
        )
        for messaggio, diagnosi in errori:
            log = subprocess.CompletedProcess([], 0, stdout="", stderr=messaggio)
            with (self.subTest(diagnosi=diagnosi), mock.patch.object(demo, "compose", side_effect=[esito, log]),
                  mock.patch.object(demo, "sleep") as attendi, self.assertRaisesRegex(RuntimeError, diagnosi)):
                demo.attendi_picus(configurazione)
            attendi.assert_not_called()

    def test_esercizio_non_carica_fixture_demo(self):
        with (mock.patch.object(doctor, "controlla", return_value=0),
              mock.patch.object(demo, "compose") as compose, mock.patch.object(demo, "attendi_picus"),
              mock.patch.object(demo, "attendi_stato") as stato, redirect_stdout(StringIO()) as uscita):
            self.assertEqual(demo.main(["--esercizio"]), 0)
        compose.assert_called_once_with(doctor.ConfigurazioneCompose(), "up", "--build", "--detach")
        stato.assert_called_once_with(doctor.ConfigurazioneCompose())
        self.assertIn("http://localhost:8090/stato/", uscita.getvalue())

    def test_il_monitor_attende_il_primo_campione_anche_se_segnala_un_guasto(self):
        configurazione = doctor.ConfigurazioneCompose(demo=True)
        risposte = [BytesIO(dati) for dati in (
            b'{"ultimaRilevazione":null,"riepilogo":"RILEVAZIONE_SCADUTA"}',
            b'{"ultimaRilevazione":"2026-12-16T14:00:00Z","riepilogo":"GUASTO_PARZIALE"}',
        )]
        for risposta in risposte:
            risposta.status = 200
        with (mock.patch.object(demo, "HTTPConnection") as connessione, mock.patch.object(demo, "sleep"),
              mock.patch.object(demo, "stato_container", return_value=["running", "healthy"]) as stato):
            connessione.return_value.getresponse.side_effect = risposte
            demo.attendi_stato(configurazione)
        stato.assert_called_with(configurazione, "picus-stato")
        connessione.assert_called_with("127.0.0.1", 8090, timeout=3)
        self.assertEqual(connessione.return_value.request.call_count, 2)
        connessione.return_value.request.assert_called_with("GET", "/stato/stato.json")

    def test_monitor_fermo_interrompe_la_preparazione_con_un_errore_specifico(self):
        with (mock.patch.object(demo, "stato_container", return_value=["exited"]),
              self.assertRaisesRegex(RuntimeError, "picus-stato")):
            demo.attendi_stato(doctor.ConfigurazioneCompose(demo=True))

    def test_terminal_attende_invio_per_arrestare_picus(self):
        with (mock.patch.object(doctor, "controlla", return_value=0), mock.patch.object(demo, "compose"),
              mock.patch.object(demo, "attendi_picus"), mock.patch.object(demo, "attendi_stato"),
              mock.patch.object(demo, "arresta_picus", return_value=0) as chiudi,
              mock.patch.object(demo.sys, "stdin", TerminaleSimulato()), mock.patch("builtins.input") as chiedi,
              mock.patch.dict(os.environ, {"NO_COLOR": "1"}), redirect_stdout(TerminaleSimulato()) as uscita):
            self.assertEqual(demo.main(["--esercizio"]), 0)
        chiedi.assert_called_once()
        chiudi.assert_called_once_with(doctor.ConfigurazioneCompose())
        self.assertIn("Avvio della webapp...\n", uscita.getvalue())
        self.assertIn("Prima rilevazione dello stato dei servizi...", uscita.getvalue())
        self.assertEqual(uscita.getvalue().count(" 2/2"), 1)
        self.assertNotIn(" 0/2", uscita.getvalue())


CONFIGURAZIONE_VALIDA = subprocess.CompletedProcess([], 0, stdout="")


class Prerequisiti(unittest.TestCase):
    @unittest.skipUnless(sys.platform.startswith("linux"), "regressione TIME_WAIT su Linux")
    def test_la_porta_in_time_wait_si_puo_riusare(self):
        with socket.socket() as server:
            server.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
            server.bind(("127.0.0.1", 0))
            server.listen()
            indirizzo = server.getsockname()
            self.assertFalse(doctor.porta_libera(indirizzo[1]))
            with socket.create_connection(indirizzo) as client:
                connessione, _ = server.accept()
                connessione.close()
                self.assertEqual(client.recv(1), b"")
        self.assertTrue(doctor.porta_libera(indirizzo[1]))

    def test_solo_avvio_ignora_java_e_node_e_accetta_la_porta_del_progetto(self):
        configurazione = doctor.ConfigurazioneCompose(demo=True, mailpit=True)
        with (mock.patch.object(doctor, "esegui", side_effect=["Compose", "Docker", "127.0.0.1:8080\n",
                                                              "127.0.0.1:8090\n"]),
              mock.patch.object(doctor, "avvia_comando", return_value=CONFIGURAZIONE_VALIDA) as avvia,
              mock.patch.object(doctor, "variabili_servizi", return_value={"picus-webapp": {}}),
              mock.patch.object(doctor, "porta_libera", side_effect=[False, False, True]),
              mock.patch.object(doctor, "versione") as versione, redirect_stdout(StringIO()) as uscita):
            self.assertEqual(doctor.controlla(configurazione, solo_avvio=True), 0)

        versione.assert_not_called()
        avvia.assert_called_once_with(*configurazione.comando, "config", "--quiet", env=None)
        self.assertIn("già usata da picus-webapp", uscita.getvalue())
        self.assertIn("già usata da picus-stato", uscita.getvalue())
        self.assertIn("OK      Porta locale 8025", uscita.getvalue())

    def test_solo_avvio_rifiuta_una_porta_occupata_da_un_altro_progetto(self):
        # La porta occupata va segnalata anche quando le variabili della webapp sono illeggibili.
        with (mock.patch.object(doctor, "esegui", side_effect=["Compose", "Docker", None, None, None, None]),
              mock.patch.object(doctor, "avvia_comando", return_value=CONFIGURAZIONE_VALIDA),
              mock.patch.object(doctor, "porta_libera", return_value=False), redirect_stdout(StringIO()) as uscita):
            self.assertEqual(doctor.controlla(doctor.ConfigurazioneCompose(), solo_avvio=True), 1)
        self.assertIn("ERRORE  Porta locale 8080", uscita.getvalue())
        self.assertIn("ERRORE  Porta locale 8090", uscita.getvalue())


class AspettoTerminale(unittest.TestCase):
    def test_tutte_le_fasi_aggiornano_la_stessa_riga_anche_in_un_terminale_stretto(self):
        for colonne in (36, 80):
            with (self.subTest(colonne=colonne), mock.patch.object(terminale, "supporta_ansi", return_value=True),
                  mock.patch.object(terminale, "get_terminal_size", return_value=os.terminal_size((colonne, 24))),
                  mock.patch.object(demo, "attendi_picus"), mock.patch.object(demo, "attendi_stato"),
                  mock.patch.object(demo, "compose"),
                  redirect_stdout(StringIO()) as uscita):
                demo.prepara_picus(doctor.ConfigurazioneCompose(demo=True), b"base", b"simulazione", b"profili")
            testo = re.sub(r"\x1b\[[0-9;]*[Km]", "", uscita.getvalue())
            self.assertEqual(testo.count("\n"), 1)
            self.assertEqual([fase for fase in range(6) if f" {fase}/5" not in testo], [], "fasi non mostrate")
            self.assertTrue(all(len(riga.rstrip("\n")) < colonne for riga in testo.split("\r")))

    def test_no_color_rende_statica_anche_l_attesa_in_un_terminale(self):
        with mock.patch.dict(os.environ, {"NO_COLOR": "1"}), redirect_stdout(TerminaleSimulato()) as uscita:
            self.assertEqual(terminale.colora("OK", terminale.VERDE), "OK")
            with terminale.attivita("Attendo PICUS"):
                pass
        self.assertEqual(uscita.getvalue(), "Attendo PICUS...\n")

    def test_l_animazione_ripulisce_la_riga_anche_in_caso_di_errore(self):
        with mock.patch.object(terminale, "supporta_ansi", return_value=True), redirect_stdout(StringIO()) as uscita:
            self.assertEqual(terminale.colora("OK", terminale.VERDE), "\x1b[1;32mOK\x1b[0m")
            with self.assertRaises(TimeoutError), terminale.attivita("Attendo PICUS"):
                raise TimeoutError
        self.assertIn("Attendo PICUS...", uscita.getvalue())
        self.assertTrue(uscita.getvalue().endswith("\r\x1b[2K"))


if __name__ == "__main__":
    unittest.main()
