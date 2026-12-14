"""Blocco Caddy della finestra di manutenzione e pagina che risponde mentre la demo è spenta.

Si eseguono da questa cartella: python3 -m unittest test_deploy_manutenzione
La Python CI li trova da scripts/ grazie ai file __init__.py di demo/ e demo/vps/.
"""

import importlib.util
import json
import os
from datetime import datetime, timedelta, timezone
from pathlib import Path
import re
import shutil
import subprocess
import tempfile
import unittest
from unittest.mock import Mock, call, patch

if importlib.util.find_spec("fcntl") is None:
    # Su Windows la scoperta dei test da scripts/ salta il modulo invece di fallire all'import.
    raise unittest.SkipTest("deploy.py usa fcntl: gira su Linux, come sulla VPS")

CARTELLA = Path(__file__).resolve().parent
_spec = importlib.util.spec_from_file_location("deploy", CARTELLA / "deploy.py")
deploy = importlib.util.module_from_spec(_spec)
_spec.loader.exec_module(deploy)


class FinestraRilascioTest(unittest.TestCase):
    INIZIO = datetime(2026, 12, 12, 15, 0, tzinfo=timezone.utc)
    ID = "man-00000000-0000-4000-8000-000000000001"

    def setUp(self):
        base = Path(self.enterContext(tempfile.TemporaryDirectory()))
        (base / "backups").mkdir()
        lavoro = base / "lavoro"
        lavoro.mkdir()
        self.release = deploy.Release("a" * 40, lavoro)
        candidati = self.release.candidate / "scripts" / "demo"
        (candidati / "invites").mkdir(parents=True)
        (candidati / "vps").mkdir()
        installati = base / "inviti"
        installati.mkdir()
        for path in (candidati / "invites" / "gateway.py", installati / "gateway.py",
                     installati / "Caddyfile.routes",
                     candidati / "vps" / "compose", candidati / "vps" / "compose.vps.yml",
                     base / "runtime.env", base / "compose", base / "compose.vps.yml"):
            path.write_bytes(b"fixture")
        self.caddy = base / "Caddyfile"
        self.manutenzione = lavoro / "Caddyfile.manutenzione"
        self.enterContext(patch.multiple(deploy, BASE=base, CADDY=self.caddy, SOURCE=self.release.candidate,
                                       RUNTIME=base / "runtime.env", INSTALLED=installati, INVITE_FILES=("gateway.py",),
                                       DEPLOY_FILES=(base / "runtime.env", base / "compose", base / "compose.vps.yml")))
        orologio = self.enterContext(patch.object(deploy, "datetime", wraps=datetime))
        orologio.now.return_value = self.INIZIO
        self.enterContext(patch.object(deploy, "notice"))
        self.enterContext(patch.object(deploy, "write", side_effect=lambda path, dati, *args: path.write_bytes(dati)))
        self.flusso = Mock()
        for nome in ("maintenance_config", "require_branch_tip", "compose", "volume_db", "caddy",
                     "public_status", "status_maintenance_request", "installed_compose", "dump", "db", "restore",
                     "prepare", "apply_migrations", "git", "up", "run", "verify_webapp", "wait_invites"):
            self.enterContext(patch.object(self.release, nome, getattr(self.flusso, nome)))
        self.flusso.maintenance_config.return_value = self.manutenzione
        self.flusso.volume_db.return_value = "picus-dati"
        self.flusso.run.return_value = f"jdbc:postgresql://picus-db:5432/picus_cd_aaaaaaaa_{os.getpid()}"
        self.flusso.status_maintenance_request.side_effect = [{"id": self.ID}, {}]

    def test_il_successo_avvia_il_monitoraggio_dopo_la_riapertura_e_i_controlli(self):
        self.release.activate("b" * 40, "picus")

        apertura, ripristino = self.flusso.status_maintenance_request.call_args_list
        self.assertEqual(apertura.args[0], "/gestione/manutenzioni")
        self.assertEqual(datetime.fromisoformat(apertura.args[1]["fine"]), self.INIZIO + timedelta(minutes=45))
        self.assertEqual(ripristino, call(f"/gestione/manutenzioni/{self.ID}/ripristino", {}, 200))
        pubblicazione = call.status_maintenance_request(*ripristino.args)
        chiamate = self.flusso.mock_calls
        self.assertLess(chiamate.index(call.caddy("reload", self.caddy)),
                        chiamate.index(call.public_status("/login", 303)))
        self.assertGreater(chiamate.index(pubblicazione),
                           chiamate.index(call.public_status("/stato/stato.json", 200, "application/json"),
                                          chiamate.index(call.public_status("/login", 303))))

    def test_il_rollback_chiude_la_sola_manutenzione_del_rilascio_annullato(self):
        self.flusso.verify_webapp.side_effect = RuntimeError("collaudo fallito")
        with self.assertRaisesRegex(RuntimeError, "collaudo fallito"):
            self.release.activate("b" * 40, "picus")

        chiusura = call.status_maintenance_request(f"/gestione/manutenzioni/{self.ID}/chiusura",
            {"testo": "Rilascio annullato. Ripristinata la demo precedente."}, 200)
        self.assertEqual(self.flusso.mock_calls[-1], chiusura)
        self.assertLess(self.flusso.mock_calls.index(call.caddy("reload", self.caddy)),
                        self.flusso.mock_calls.index(chiusura))
        self.assertEqual(self.flusso.status_maintenance_request.call_count, 2)

    def test_un_errore_dopo_la_riapertura_chiude_la_finestra_e_fa_fallire_il_rilascio(self):
        self.flusso.public_status.side_effect = [None, None, None, RuntimeError("login non raggiungibile")]
        with self.assertRaisesRegex(RuntimeError, "login non raggiungibile"):
            self.release.activate("b" * 40, "picus")

        self.assertEqual(self.flusso.status_maintenance_request.call_count, 2)
        self.assertEqual(self.flusso.status_maintenance_request.call_args, call(
            f"/gestione/manutenzioni/{self.ID}/chiusura",
            {"testo": "Rilascio interrotto durante la verifica di riapertura."}, 200))

    def test_se_il_ripristino_fallisce_la_manutenzione_si_chiude_e_l_errore_emerge(self):
        self.flusso.verify_webapp.side_effect = RuntimeError("collaudo fallito")
        self.flusso.git.side_effect = [None, RuntimeError("rollback fallito")]
        with self.assertRaisesRegex(RuntimeError, "rollback fallito"):
            self.release.activate("b" * 40, "picus")

        self.assertEqual(self.flusso.status_maintenance_request.call_count, 2)
        self.assertEqual(self.flusso.status_maintenance_request.call_args, call(
            f"/gestione/manutenzioni/{self.ID}/chiusura", {"testo": "Ripristino della demo non riuscito."}, 200))

    def test_senza_api_di_monitoraggio_chiude_la_manutenzione_alla_riapertura(self):
        self.flusso.status_maintenance_request.side_effect = [{"id": self.ID}, RuntimeError("HTTP 404"), {}]

        self.release.activate("b" * 40, "picus")

        self.assertEqual(self.flusso.status_maintenance_request.call_args_list[1:], [
            call(f"/gestione/manutenzioni/{self.ID}/ripristino", {}, 200),
            call(f"/gestione/manutenzioni/{self.ID}/chiusura",
                 {"testo": "Rilascio completato. La demo è di nuovo accessibile."}, 200)
        ])


class FiltroLogMcpTest(unittest.TestCase):
    def setUp(self):
        lavoro = Path(self.enterContext(tempfile.TemporaryDirectory()))
        self.release = deploy.Release("a" * 40, lavoro)
        self.routes = self.release.candidate / "scripts/demo/invites/Caddyfile.routes"
        self.routes.parent.mkdir(parents=True)
        self.routes.write_text("@clientMcp expression `path('/mcp')`\n", encoding="utf-8")
        self.caddy = lavoro / "Caddyfile"
        installati = lavoro / "inviti"
        self.caddy.write_text(f"import {installati}/Caddyfile.routes\n", encoding="utf-8")
        self.enterContext(patch.multiple(deploy, CADDY=self.caddy, INSTALLED=installati))
        self.run = self.enterContext(patch.object(self.release, "run"))
        query = deploy.MCP_LOG_QUERY
        self.fields = {
            "request>uri": {"filter": "regexp", "regexp": f"(^/email/aperture/|{query})[^?&#]+",
                            "value": "${1}REDACTED"},
            "request>headers>Referer": {"filter": "regexp", "regexp": f"({query})[^?&#]+",
                                        "value": "${1}REDACTED"},
        }

    def usa_filtri_adattati(self):
        self.run.return_value = json.dumps({
            "logging": {"logs": {"default": {"encoder": {"format": "filter", "fields": self.fields}}}}
        })

    def test_il_filtro_incompleto_ferma_la_promozione_prima_della_manutenzione(self):
        self.fields.pop("request>headers>Referer")
        self.usa_filtri_adattati()

        with self.assertRaisesRegex(RuntimeError, r"Filtro Caddy dei log MCP .*Referer"):
            self.release.activate("b" * 40, "picus")

        candidato = self.release.work / "Caddyfile.candidato"
        self.run.assert_called_once_with("caddy", "adapt", "--config", candidato, "--adapter", "caddyfile", "--validate")
        self.assertFalse((self.release.work / "Caddyfile.manutenzione").exists())

    def test_configurazione_con_i_due_filtri_valida_manutenzione_e_route(self):
        self.usa_filtri_adattati()

        manutenzione = self.release.maintenance_config()

        self.assertTrue(manutenzione.is_file())
        self.assertEqual(self.run.call_args.args,
                         ("caddy", "validate", "--config", manutenzione, "--adapter", "caddyfile"))

    def test_release_senza_route_mcp_usa_solo_la_validazione_sintattica(self):
        self.routes.write_text("# Release precedente senza le nuove route\n", encoding="utf-8")

        self.release.validate_public_caddy(self.caddy, self.routes)

        self.run.assert_called_once_with("caddy", "validate", "--config", self.caddy, "--adapter", "caddyfile")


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

    def test_lo_script_sta_tutto_nella_pagina(self):
        self.assertEqual(len(re.findall(r"<script>", self.PAGINA)), 1)


# Lo script della pagina gira in Node con documento, fetch, location e timer finti. Ogni passo fa partire un controllo
# (dal timer, dal ritorno in primo piano o da «Riprova ora») oppure fa scadere l'attesa della richiesta in corso
# ("scadenza"). Le risposte si consumano nell'ordine delle richieste: "rete" è una fetch che fallisce, "sospesa" una
# richiesta che non risponde finché non viene annullata. Dopo ogni passo restituisce le ricariche fatte, le richieste
# partite, quante erano aperte insieme al massimo e il testo dello stato.
SIMULAZIONE = r"""
const { script, passi } = JSON.parse(require("fs").readFileSync(0, "utf8"));
const nodo = () => ({ textContent: "", ascolti: {}, addEventListener(tipo, f) { this.ascolti[tipo] = f; } });
const stato = nodo();
const riprova = nodo();
const documento = Object.assign(nodo(), {
    visibilityState: "visible",
    querySelector: selettore => ({ "[data-controllo]": stato, "[data-riprova]": riprova })[selettore]
});
let ricariche = 0;
const posizione = { href: "https://demo.test/banco/coda", reload: () => { ricariche += 1; } };
const richieste = [];
let aperte = 0;
let maxAperte = 0;
const risposte = passi.filter(passo => "risposta" in passo).map(passo => passo.risposta);
const prendi = (url, opzioni) => {
    const { signal, ...resto } = opzioni;
    richieste.push({ url, ...resto });
    aperte += 1;
    maxAperte = Math.max(maxAperte, aperte);
    const risposta = risposte.shift();
    return new Promise((risolvi, rifiuta) => {
        const chiudi = esito => { aperte -= 1; esito(); };
        if (risposta === "sospesa") {
            signal?.addEventListener("abort", () => chiudi(() => rifiuta(new DOMException("annullata", "AbortError"))));
        } else if (risposta === "rete") {
            chiudi(() => rifiuta(new TypeError("Failed to fetch")));
        } else {
            chiudi(() => risolvi({ status: risposta.status, type: risposta.type ?? "basic" }));
        }
    });
};
let timer;
const scadenze = new Map();
let prossima = 0;
const attese = [];
const aspetta = (f, ms) => { prossima += 1; scadenze.set(prossima, f); attese.push(ms); return prossima; };
const smetti = id => { scadenze.delete(id); };
new Function("document", "location", "fetch", "setInterval", "setTimeout", "clearTimeout", script)(
    documento, posizione, prendi, (f, ms) => { timer = { f, ms }; }, aspetta, smetti);
const avvia = {
    timer: () => timer.f(),
    "primo-piano": () => documento.ascolti.visibilitychange(),
    riprova: () => riprova.ascolti.click(),
    scadenza: () => { for (const [id, f] of [...scadenze]) { scadenze.delete(id); f(); } }
};
(async () => {
    const esiti = [{ ricariche, richieste: 0, stato: stato.textContent, ogni: timer.ms }];
    for (const passo of passi) {
        avvia[passo.via]();
        await new Promise(fatto => setTimeout(fatto, 0));
        esiti.push({ ricariche, richieste: richieste.length, aperte, stato: stato.textContent });
    }
    process.stdout.write(JSON.stringify({ esiti, richieste, maxAperte, attese, scadenzeRimaste: scadenze.size }));
})();
"""


# In CI Node.js c'è sempre: senza, i test falliscono invece di essere saltati in silenzio.
@unittest.skipUnless(shutil.which("node") or os.environ.get("CI"), "serve Node.js per eseguire lo script della pagina")
class ControlloDellaPaginaTest(unittest.TestCase):
    SCRIPT = re.search(r"<script>(.*?)</script>", PaginaManutenzioneTest.PAGINA, re.S).group(1)

    def simula(self, *passi):
        # UTF-8 esplicito: la pagina ha accenti e su Windows la codifica predefinita del processo non lo è.
        uscita = subprocess.run(["node", "-e", SIMULAZIONE], input=json.dumps({"script": self.SCRIPT, "passi": passi}),
                                capture_output=True, encoding="utf-8", timeout=30, check=True)
        return json.loads(uscita.stdout)

    def test_503_poi_502_poi_200_ricarica_una_volta_sola_alla_fine(self):
        simulazione = self.simula({"via": "timer", "risposta": {"status": 503}},
                                  {"via": "timer", "risposta": {"status": 502}},
                                  {"via": "timer", "risposta": {"status": 200}},
                                  {"via": "timer", "risposta": {"status": 200}})
        esiti = simulazione["esiti"]

        self.assertEqual(esiti[0]["ogni"], 15000)
        self.assertEqual([esito["ricariche"] for esito in esiti], [0, 0, 0, 1, 1])
        self.assertRegex(esiti[1]["stato"], r"^Ancora in manutenzione\. Ultimo controllo alle \d\d:\d\d\.$")
        self.assertRegex(esiti[2]["stato"], r"^PICUS sta ripartendo\. Ultimo controllo alle \d\d:\d\d\.$")
        self.assertEqual(esiti[3]["stato"], "PICUS è di nuovo disponibile: ricarico la pagina…")
        # Mentre la pagina si ricarica non parte un'altra richiesta.
        self.assertEqual(esiti[4]["richieste"], 3)
        self.assertEqual({(r["url"], r["method"], r["cache"], r["redirect"]) for r in simulazione["richieste"]},
                         {("https://demo.test/banco/coda", "HEAD", "no-store", "manual")})

    def test_504_al_ritorno_in_primo_piano_lascia_la_pagina(self):
        esiti = self.simula({"via": "primo-piano", "risposta": {"status": 503}},
                            {"via": "primo-piano", "risposta": {"status": 504}},
                            {"via": "primo-piano", "risposta": {"status": 500}})["esiti"]

        self.assertEqual([esito["ricariche"] for esito in esiti], [0, 0, 0, 0])
        self.assertTrue(esiti[3]["stato"].startswith("PICUS sta ripartendo."))

    def test_il_rinvio_al_login_riporta_in_picus(self):
        esiti = self.simula({"via": "timer", "risposta": {"status": 0, "type": "opaqueredirect"}})["esiti"]

        self.assertEqual(esiti[1]["ricariche"], 1)

    def test_una_risposta_4xx_viene_da_picus_acceso(self):
        esiti = self.simula({"via": "timer", "risposta": {"status": 404}})["esiti"]

        self.assertEqual(esiti[1]["ricariche"], 1)

    def test_riprova_ora_controlla_e_non_ricarica_a_vuoto(self):
        esiti = self.simula({"via": "riprova", "risposta": {"status": 503}},
                            {"via": "riprova", "risposta": "rete"},
                            {"via": "riprova", "risposta": {"status": 502}},
                            {"via": "riprova", "risposta": {"status": 204}})["esiti"]

        self.assertEqual([esito["ricariche"] for esito in esiti], [0, 0, 0, 0, 1])
        self.assertEqual(esiti[2]["stato"], "Connessione assente: riprovo tra poco.")
        self.assertEqual(esiti[4]["richieste"], 4)

    def test_una_richiesta_senza_risposta_scade_e_non_blocca_i_controlli_dopo(self):
        simulazione = self.simula({"via": "timer", "risposta": "sospesa"},
                                  {"via": "riprova"},
                                  {"via": "primo-piano"},
                                  {"via": "scadenza"},
                                  {"via": "riprova", "risposta": {"status": 200}})
        esiti = simulazione["esiti"]

        # Mentre la prima aspetta, né «Riprova ora» né il ritorno in primo piano ne aprono un'altra.
        self.assertEqual([esito["richieste"] for esito in esiti[1:4]], [1, 1, 1])
        self.assertEqual(esiti[4]["aperte"], 0, "scaduta l'attesa la richiesta è annullata")
        self.assertEqual(esiti[4]["stato"], "PICUS non risponde ancora: riprovo tra poco.")
        self.assertEqual([esito["ricariche"] for esito in esiti], [0, 0, 0, 0, 0, 1])
        self.assertEqual(simulazione["maxAperte"], 1, "mai due richieste aperte insieme")
        self.assertEqual(esiti[5]["richieste"], 2)
        # L'attesa massima scade prima del controllo successivo, che parte ogni 15 secondi.
        self.assertTrue(all(ms < esiti[0]["ogni"] for ms in simulazione["attese"]), simulazione["attese"])
        self.assertEqual(simulazione["scadenzeRimaste"], 0, "ogni attesa finita è tolta")

if __name__ == "__main__":
    unittest.main()
