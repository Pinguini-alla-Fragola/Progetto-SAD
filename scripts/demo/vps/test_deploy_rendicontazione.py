"""Regressioni del launcher CD sui due percorsi di Rendicontazione."""
import importlib.util
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import Mock, call, patch

if importlib.util.find_spec("fcntl") is None:
    raise unittest.SkipTest("Il launcher richiede Linux")

spec = importlib.util.spec_from_file_location("deploy", Path(__file__).with_name("deploy.py"))
deploy = importlib.util.module_from_spec(spec)
spec.loader.exec_module(deploy)


class RendicontazioneTest(unittest.TestCase):
    def setUp(self):
        self.base = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.runtime = self.base / "runtime.env"
        self.runtime.write_text("PICUS_RENDICONTAZIONE_REMOTA=true\n")
        self.enterContext(patch.multiple(deploy, BASE=self.base, RUNTIME=self.runtime))
        self.release = deploy.Release("a" * 40, self.base / "work")
        self.release.report_db = "rendicontazione"

    def test_modalita_esplicita_senza_ambiguita(self):
        self.assertTrue(deploy.remote_mode(self.runtime))
        for value in ("", "PICUS_RENDICONTAZIONE_REMOTA=false\n"):
            self.runtime.write_text(value)
            self.assertFalse(deploy.remote_mode(self.runtime))
        for value in ("true\nPICUS_RENDICONTAZIONE_REMOTA=false", "1", "'true'"):
            self.runtime.write_text("PICUS_RENDICONTAZIONE_REMOTA=" + value)
            with self.assertRaises(RuntimeError):
                deploy.remote_mode(self.runtime)

    def test_database_esterno_o_di_sistema_rifiutato(self):
        for url in (deploy.JDBC + "postgres", deploy.JDBC + "rend?user=altro", "jdbc:postgresql://altro/db"):
            with self.assertRaises(RuntimeError):
                deploy.db_name(url)

    def test_sonda_banco_legge_i_periodi_senza_sbloccare_le_impostazioni(self):
        http = Mock()
        def risposta(status, body):
            result = Mock(status=status)
            result.getheaders.return_value = []
            result.read.return_value = body
            return result
        with patch.object(deploy.http.client, "HTTPConnection", return_value=http):
            for status, body in [(200, b'{"anni":[],"ultimoConcluso":{"anno":2026,"numero":3}}'),
                                 (403, b''), (200, b'{"figure":[]}')]:
                http.getresponse.side_effect = [
                    risposta(200, b'{"headerName":"X-CSRF","token":"prova"}'),
                    risposta(204, b''), risposta(status, body)]
                if status == 200 and b'"anni"' in body:
                    deploy.verify_login(8080, "prova", remote=True)
                else:
                    with self.assertRaises(RuntimeError):
                        deploy.verify_login(8080, "prova", remote=True)
                self.assertEqual(http.request.call_args.args, ("GET", "/api/monitoraggio/trimestri"))

    def test_promozione_rimuove_entrambi_gli_override_e_mantiene_la_modalita(self):
        self.runtime.write_text("PICUS_RENDICONTAZIONE_REMOTA=true\nPICUS_WEBAPP_RELEASE=vecchia\n"
                                "PICUS_RENDICONTAZIONE_RELEASE=vecchia\nPICUS_VPS_DB_NAME=vecchio\n"
                                "PICUS_VPS_RENDICONTAZIONE_DB_NAME=vecchio\n")
        new = self.base / "new.env"
        self.release.env_file(new, "picus_nuovo", "rend_nuovo")
        self.assertEqual(new.read_text().splitlines(), [
            "PICUS_RENDICONTAZIONE_REMOTA=true", "PICUS_RELEASE=" + "a" * 40,
            "PICUS_VPS_DB_NAME=picus_nuovo", "PICUS_VPS_RENDICONTAZIONE_DB_NAME=rend_nuovo"])

    def test_incoerenza_blocca_prima_della_build(self):
        r = self.release
        r.require_branch_tip = r.public_status = Mock()
        r.git = Mock(side_effect=["b" * 40, "", ""])
        r.inspect_service = Mock(return_value={"Config": {"Env": [
            "PICUS_DB_URL=" + deploy.JDBC + "picus", "PICUS_RENDICONTAZIONE_REMOTA=false"]}})
        r.build = Mock()
        with self.assertRaisesRegex(RuntimeError, "discordante"):
            r.deploy()
        r.build.assert_not_called()

    def test_collaudo_non_puo_riusare_un_volume_esterno(self):
        r = self.release
        r.work.mkdir()
        r.dump = Mock()
        with patch.object(deploy.secrets, "token_hex", return_value="abc"):
            r.compose = Mock(return_value='{"name":"picus-qa-abc","networks":{},"services":{'
                                          '"picus-webapp":{},"picus-db":{},"picus-rendicontazione":{},'
                                          '"picus-broker":{},"picus-sonda":{}},'
                                          '"volumes":{"db":{"external":true}}}')
            with self.assertRaisesRegex(RuntimeError, "non isolato"):
                r.rehearse("picus")
            r.dump.assert_not_called()
            self.assertEqual(r.compose.call_count, 1)

    def attiva(self, *, errore_prima=False, errore_dopo=False):
        r = self.release
        base = self.base
        (base / "backups").mkdir()
        (base / deploy.REMOTE_FILE).write_bytes(b"precedente")
        (base / "inviti").mkdir()
        (base / "inviti/gateway.py").write_bytes(b"gateway")
        (r.candidate / "scripts/demo/invites").mkdir(parents=True)
        (r.candidate / "scripts/demo/invites/gateway.py").write_bytes(b"gateway")
        vps = r.candidate / "scripts/demo/vps"
        vps.mkdir()
        for path in ("compose", "compose.vps.yml", deploy.REMOTE_FILE):
            (vps / path).write_bytes(b"nuovo")
        self.enterContext(patch.multiple(deploy, SOURCE=r.candidate, INSTALLED=base / "inviti",
                                       INVITE_FILES=(), DEPLOY_FILES=(self.runtime,)))
        self.enterContext(patch.object(deploy, "notice"))
        self.flow = f = Mock()
        for name in ("maintenance_config", "require_branch_tip", "compose", "installed_compose", "volume_db",
                     "open_status_maintenance", "close_status_maintenance", "finish_status_maintenance", "db",
                     "caddy", "public_status", "dump", "restore", "restore_report", "prepare", "check_pair",
                     "apply_migrations", "git", "up", "run", "verify_webapp", "wait_invites", "validate_public_caddy",
                     "broker_id", "check_events"):
            self.enterContext(patch.object(r, name, getattr(f, name)))
        f.compose.return_value = f.installed_compose.return_value = '{"services":{"picus-broker":{}}}'
        f.broker_id.return_value = "broker"
        f.run.return_value = deploy.JDBC + "picus_cd_aaaaaaaa_" + str(os.getpid())
        if errore_prima:
            f.verify_webapp.side_effect = [RuntimeError("prima"), None]
        if errore_dopo:
            f.check_events.side_effect = RuntimeError("dopo")
        r.activate("b" * 40, "picus")

    def test_backup_dopo_stop_e_broker_riparte_solo_dopo_la_verifica(self):
        self.attiva()
        calls = self.flow.mock_calls
        stop = calls.index(call.run("docker", "stop", "-t", "60", "broker"))
        start = calls.index(call.run("docker", "start", "broker"))
        self.assertLess(calls.index(call.installed_compose("stop", "-t", "45", deploy.REPORT)), stop)
        self.assertEqual([x.args[0] for x in calls[stop:start] if x[0] == "dump"], ["rendicontazione", "picus"])
        self.assertLess(calls.index(call.verify_webapp(8080, self.runtime)), start)
        self.assertLess(start, calls.index(call.check_events(8080)))
        self.assertLess(calls.index(call.check_events(8080)), calls.index(call.caddy("reload", deploy.CADDY)))

    def test_senza_entrambi_i_consumatori_rabbitmq_non_riapre(self):
        r = self.release
        r.state = Mock(return_value="healthy")
        r.run = Mock(return_value="name\tconsumers\npicus.rendicontazione\t1\nrendicontazione.utenze\t0")
        with patch.object(deploy.time, "sleep"), patch.object(deploy, "report_up", return_value=True):
            with self.assertRaisesRegex(RuntimeError, "Consumatori RabbitMQ"):
                r.check_events(8080)
            r.run.return_value = "picus.rendicontazione\t1\nrendicontazione.utenze\t1"
            r.check_events(8080)

    def test_rollback_con_due_immagini_rifiuta_checksum_diversi_nel_servizio(self):
        rollback_spec = importlib.util.spec_from_file_location("rollback", Path(__file__).with_name("rollback-webapp.py"))
        rollback = importlib.util.module_from_spec(rollback_spec)
        rollback_spec.loader.exec_module(rollback)
        path = "rendicontazione/src/main/resources/db/migration/V1__schema.sql"
        with patch.object(rollback, "command", side_effect=[path, "1|V1__schema.sql|0|SQL|t"]) as cmd, \
                patch.object(rollback.subprocess, "check_output", return_value=b"select 1;"):
            with self.assertRaisesRegex(RuntimeError, "Flyway"):
                rollback.verify_migrations(("git",), "a" * 40, "db", "rend_cd", report=True)
            self.assertIn("rendicontazione/src/main/resources/db/migration", cmd.call_args_list[0].args)
            self.assertIn("rend_cd", cmd.call_args_list[-1].args)

    def test_errore_prima_degli_ack_ripristina_la_coppia(self):
        with self.assertRaisesRegex(RuntimeError, "prima"):
            self.attiva(errore_prima=True)
        self.flow.check_pair.assert_called_with("picus", "rendicontazione", self.runtime)
        self.assertEqual((self.base / deploy.REMOTE_FILE).read_bytes(), b"precedente")
        self.assertNotIn("PICUS_VPS_DB_NAME", self.runtime.read_text())
        self.flow.check_events.assert_called_once_with(8080)

    def test_dopo_gli_ack_non_si_torna_ai_database_obsoleti(self):
        with self.assertRaisesRegex(RuntimeError, "dopo"):
            self.attiva(errore_dopo=True)
        self.flow.git.assert_called_once_with("checkout", "--detach", "a" * 40)
        self.assertIn("PICUS_VPS_RENDICONTAZIONE_DB_NAME=rend_cd_", self.runtime.read_text())
        self.assertNotIn(call.caddy("reload", deploy.CADDY), self.flow.mock_calls)
