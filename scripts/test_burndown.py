"""Regressioni sul perimetro del burndown, senza rete o credenziali."""
import csv
import io
import json
import unittest
from datetime import date, datetime
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest import mock

import burndown


CFG = {"token": "x", "tipo": "organization", "proprietario": "Pinguini-alla-Fragola", "numero": 2,
       "campo_sprint": "Iteration", "campo_stato": "Status", "valore_fatto": "Done",
       "campo_punti": "Estimate", "tipo_task": "Task"}
START = date(2026, 10, 15)
NOW = datetime(2026, 10, 25, 12, tzinfo=burndown.UTC)
ITERATION = {"__typename": "ProjectV2ItemFieldIterationValue", "title": "S1 - Preparazione",
             "startDate": START.isoformat(), "duration": 21, "field": {"name": "Iteration"}}


def node(title, kind="Issue", issue_type="Task", points=3, done=False):
    content = {"__typename": kind, "title": title,
               "closedAt": "2026-10-20T12:00:00Z" if done else None}
    if kind == "Issue":
        content["issueType"] = {"name": issue_type} if issue_type else None
    values = [ITERATION, {"__typename": "ProjectV2ItemFieldSingleSelectValue",
                         "name": "Done" if done else "In progress", "field": {"name": "Status"}}]
    if points is not None:
        values.append({"__typename": "ProjectV2ItemFieldNumberValue",
                       "number": points, "field": {"name": "Estimate"}})
    return {"createdAt": "2026-10-14T12:00:00Z", "updatedAt": "2026-10-21T12:00:00Z",
            "content": content, "fieldValues": {"nodes": values}}


def risposta_github(dati):
    """Corpo HTTP finto di una chiamata GraphQL a GitHub."""
    return io.BytesIO(json.dumps({"data": dati}).encode())


def risposta_project(nodes, **project):
    """Prima e unica pagina degli elementi del Project; project aggiunge campi come l'id."""
    items = {"pageInfo": {"hasNextPage": False, "endCursor": None}, "nodes": nodes}
    return risposta_github({"organization": {"projectV2": {**project, "items": items}}})


def scarica(nodes, cfg=CFG):
    """Esegue scarica_dati con una risposta di GitHub finta."""
    with mock.patch.object(burndown.urllib.request, "urlopen", return_value=risposta_project(nodes)):
        return burndown.scarica_dati(cfg)


class BurndownScopeTests(unittest.TestCase):
    def calculate(self, nodes):
        sprint = scarica(nodes)[ITERATION["title"]]
        base, rows = burndown.calcola_punti(sprint, NOW)
        return sprint["task"], base, rows

    def test_only_technical_tasks_count(self):
        nodes = [node("Task conclusa", points=3, done=True),
                 node("Task aperta", points=5),
                 node("Story conclusa", issue_type="Story", points=3, done=True),
                 node("Story aperta", issue_type="Story", points=5),
                 node("Epic conclusa", issue_type="Epic", points=8, done=True),
                 node("Epic aperta", issue_type="Epic", points=13),
                 node("Bug", issue_type="Bug", points=2),
                 node("Domanda", issue_type="Question", points=2),
                 node("Senza tipo", issue_type=None, points=3),
                 node("Bozza", kind="DraftIssue", points=1),
                 node("PR conclusa", kind="PullRequest", points=5, done=True),
                 node("PR aperta", kind="PullRequest", points=8)]
        mine, base, rows = self.calculate(nodes)
        self.assertEqual([i["titolo"] for i in mine], ["Task conclusa", "Task aperta"])
        self.assertEqual(base, 8)
        self.assertEqual(rows[-1][1:], (8, 5.5, 2.5))     # 3 chiusi + metà di 5 (In progress)
        self.assertEqual(rows[0][1:], (8, 2.5, 5.5))      # senza cronologia vale lo stato attuale (In progress)

    def test_native_type_controls_filter_instead_of_title(self):
        nodes = [node("Richieste e appuntamenti", issue_type=" ePiC ", points=8),
                 node("[TECHNICAL TASK] ma di tipo Story", issue_type="Story", points=3),
                 node("[EPIC] è solo parte del titolo", issue_type=" tAsK ", points=2)]
        mine, base, rows = self.calculate(nodes)
        self.assertEqual([i["titolo"] for i in mine], ["[EPIC] è solo parte del titolo"])
        self.assertEqual(base, 2)
        self.assertEqual(rows[-1][3], 1)     # In progress: resta il 50%

    def test_task_type_is_configurable(self):
        dati = scarica([node("Bug", issue_type="Bug", points=2), node("Task", points=3)], {**CFG, "tipo_task": "Bug"})
        self.assertEqual([i["titolo"] for i in dati[ITERATION["title"]]["task"]], ["Bug"])

    def test_missing_content_creates_no_phantom_points(self):
        unavailable = node("Non accessibile", points=8, done=True)
        unavailable["content"] = None
        mine, base, rows = self.calculate([unavailable, node("Task", points=2)])
        self.assertEqual(len(mine), 1)
        self.assertEqual(base, 2)
        self.assertEqual(rows[-1][1:], (2, 1, 1))

    def test_iteration_with_only_excluded_items_still_produces_zero_chart(self):
        dati = scarica([node("Epic", issue_type="Epic"), node("Story", issue_type="Story", done=True),
                        node("PR", kind="PullRequest", done=True)])
        title = burndown.scegli_sprint(dati, "", NOW.date())
        base, rows = burndown.calcola_punti(dati[title], NOW)
        self.assertEqual(dati[title]["task"], [])
        self.assertEqual(base, 0)
        self.assertTrue(all(row[1:] == (0, 0, 0) for row in rows))
        self.assertIn("nessun task", burndown.disegna_grafico(title, dati[title], base, rows, NOW))

    def test_points_come_only_from_estimate_never_from_size(self):
        def con_taglia(titolo, taglia, points):
            n = node(titolo, points=points)
            n["fieldValues"]["nodes"].append({"__typename": "ProjectV2ItemFieldSingleSelectValue",
                                              "name": taglia, "field": {"name": "Size"}})
            return n
        mine, base, _ = self.calculate([con_taglia("Taglia grande, stima 2", "XL", 2),
                                        con_taglia("Solo taglia", "L", None),
                                        node("Senza stima né taglia", points=None),
                                        node("Stima zero", points=0)])
        self.assertEqual([i["punti"] for i in mine], [2, 0, 0, 0])
        self.assertEqual(base, 2)

    def test_sprint_summary_distinguishes_missing_estimate_and_unassigned_work(self):
        aperto = node("Da [stimare]", points=None)
        aperto["content"].update(number=42, url="https://github.com/esempio/picus/issues/42",
                                 assignees={"totalCount": 0})
        assegnato = node("Con stima zero", points=0)
        assegnato["content"]["assignees"] = {"totalCount": 1}
        chiuso = node("Concluso", points=2, done=True)
        escluso = node("Story", issue_type="Story", points=None)
        sprint = scarica([aperto, assegnato, chiuso, escluso])[ITERATION["title"]]

        riepilogo = burndown.riepilogo_sprint(ITERATION["title"], sprint["task"])

        self.assertIn("Task senza Estimate (1)", riepilogo)
        self.assertIn("Task in In progress senza assegnatario (1)", riepilogo)
        self.assertEqual(riepilogo.count("[#42](<https://github.com/esempio/picus/issues/42>)"), 2)
        self.assertIn(r"Da \[stimare\]", riepilogo)
        self.assertNotIn("Con stima zero", riepilogo)
        self.assertNotIn("Concluso", riepilogo)
        self.assertNotIn("Story", riepilogo)

    def test_remaining_work_depends_on_status(self):
        def task(stato, eventi=(), chiuso=None):
            return {"punti": 8.0, "chiuso": chiuso, "stato_ora": stato, "eventi": list(eventi)}
        chiusura = datetime(2026, 10, 20, tzinfo=burndown.UTC)
        casi = [(task("Backlog"), 8), (task("Ready"), 6), (task("In progress"), 4), (task("In review"), 2),
                (task("Done", chiuso=chiusura), 0)]
        for attivita, resto in casi:
            with self.subTest(stato=attivita["stato_ora"]):
                self.assertEqual(burndown.residuo(attivita, NOW), resto)

    def test_status_history_is_replayed_over_time(self):
        giorno = lambda g: datetime(2026, 10, g, 12, tzinfo=burndown.UTC)
        t = {"punti": 4.0, "chiuso": giorno(22), "stato_ora": "Done",
             "eventi": [(giorno(16), "Backlog", "Ready"), (giorno(18), "Ready", "In progress"),
                        (giorno(20), "In progress", "In review"), (giorno(22), "In review", "Done")]}
        attesi = [(15, 4), (17, 3), (19, 2), (21, 1), (23, 0)]
        self.assertEqual([burndown.residuo(t, giorno(g)) for g, _ in attesi], [r for _, r in attesi])

    def test_sprint_choice(self):
        dati = {"S1": {"inizio": date(2026, 10, 15), "giorni": 21, "task": []},
                "S2": {"inizio": date(2026, 11, 5), "giorni": 14, "task": []}}
        casi = [("ultimo giorno di S1", "", date(2026, 11, 4), "S1"),
                ("primo giorno di S2", "", date(2026, 11, 5), "S2"),
                ("nessuno in corso: l'ultimo", "", date(2027, 1, 1), "S2"),
                ("scelto a mano", "S1", date(2026, 11, 5), "S1")]
        for caso, scelto, oggi, atteso in casi:
            with self.subTest(caso):
                self.assertEqual(burndown.scegli_sprint(dati, scelto, oggi), atteso)
        with self.subTest("sprint inesistente"), self.assertRaises(SystemExit):
            burndown.scegli_sprint(dati, "S9", date(2026, 11, 5))


class BurndownStartDateTests(unittest.TestCase):
    """La data pianificata cambia il perimetro del solo sprint configurato."""

    @staticmethod
    def calcola(data_inizio, iterazione="s4", selezione="s4", **opzioni):
        n = node("Inserito dopo il planning", points=4, **opzioni)
        n["createdAt"] = "2026-10-18T12:00:00Z"
        campi = n["fieldValues"]["nodes"]
        campi[0] = {**ITERATION, "iterationId": iterazione}
        campi.append({"__typename": "ProjectV2ItemFieldDateValue",
                      "date": "2026-10-21", "field": {"name": "Target date"}})
        if data_inizio:
            campi.append({"__typename": "ProjectV2ItemFieldDateValue",
                          "date": data_inizio, "field": {"name": "Start date"}})
        sprint = scarica([n], {**CFG, "iterazione_data_inizio": selezione})[ITERATION["title"]]
        _, righe = burndown.calcola_punti(sprint, NOW)
        return [r[1:] for r in righe]

    def test_il_task_rientra_dall_inizio_senza_anticipare_lo_stato_attuale(self):
        righe = self.calcola("2026-10-15")
        self.assertEqual(righe[0], (4, 0, 4))
        self.assertEqual(righe[3], (4, 0, 4))   # prima dell'inserimento nel Project
        self.assertEqual(righe[4], (4, 2, 2))   # In progress

    def test_la_chiusura_resta_quella_effettiva(self):
        righe = self.calcola("2026-10-15", done=True)
        self.assertEqual(righe[0], (4, 0, 4))
        self.assertEqual(righe[5], (4, 0, 4))
        self.assertEqual(righe[6], (4, 4, 0))

    def test_la_data_della_singola_attivita_vale_da_mezzanotte_utc(self):
        righe = self.calcola("2026-10-17")
        self.assertEqual(righe[1], (0, 0, 0))
        self.assertEqual(righe[2], (4, 0, 4))

    def test_senza_data_o_fuori_dallo_sprint_scelto_resta_il_giorno_di_inserimento(self):
        for data, iterazione, selezione in [(None, "s4", "s4"), ("2026-10-15", "s3", "s4"),
                                           ("2026-10-15", None, None), ("2026-10-15", "s4", "")]:
            with self.subTest(data=data, iterazione=iterazione, selezione=selezione):
                righe = self.calcola(data, iterazione, selezione)
                self.assertEqual(righe[3], (0, 0, 0))
                self.assertEqual(righe[4], (4, 2, 2))

    def test_rigenera_lo_sprint_chiuso_con_il_campo_rinominato(self):
        tardivo = node("Inserito dopo il planning", points=13)
        tardivo["createdAt"] = "2026-12-14T12:00:00Z"
        campi = tardivo["fieldValues"]["nodes"]
        campi[0] = {**ITERATION, "title": "Sprint 4", "iterationId": "s4", "startDate": "2026-12-04", "duration": 13}
        for nome, giorno in [("Start date", "2026-12-12"), ("Data di avvio", "2026-12-04")]:
            campi.append({"__typename": "ProjectV2ItemFieldDateValue", "date": giorno, "field": {"name": nome}})
        successivo = node("Sprint in corso")
        successivo["fieldValues"]["nodes"][0] = {**ITERATION, "title": "Sprint 5", "startDate": "2026-12-17"}

        with TemporaryDirectory() as cartella:
            env = {"PROJECT_TOKEN": "x", "PROJECT_OWNER": "org", "PROJECT_NUMBER": "2", "OWNER_TYPE": "organization",
                   "ITERATION_TITLE": "Sprint 4", "START_DATE_ITERATION_ID": "s4", "START_DATE_FIELD": "Data di avvio",
                   "OUT_DIR": cartella}
            with (mock.patch.dict(burndown.os.environ, env, clear=True),
                  mock.patch.object(burndown, "datetime", wraps=datetime, min=datetime.min) as orologio,
                  mock.patch.object(burndown.urllib.request, "urlopen", return_value=risposta_project([tardivo, successivo])),
                  mock.patch("sys.stdout", new_callable=io.StringIO)):
                orologio.now.return_value = datetime(2026, 12, 19, tzinfo=burndown.UTC)
                burndown.main()
            with (Path(cartella) / "burndown-sprint-4.csv").open(encoding="utf-8", newline="") as file:
                righe = list(csv.DictReader(file))
            self.assertEqual(float(righe[0]["scope"]), 13)
            self.assertEqual(float(righe[0]["rimanenti"]), 13)
            self.assertEqual(float(righe[-1]["giorno"]), 13)
            svg = (Path(cartella) / "burndown-sprint-4.svg").read_text(encoding="utf-8")
            self.assertIn("Perimetro ricostruito con Data di avvio", svg)

    def test_la_data_non_include_le_storie(self):
        self.assertTrue(all(r == (0, 0, 0) for r in self.calcola("2026-10-15", issue_type="Story")))


class BurndownForecastTests(unittest.TestCase):
    def test_forecast_does_not_confirm_completion_above_ideal_line(self):
        sprint = {"inizio": date(2026, 12, 4), "giorni": 13}
        righe = [(0, 169, 22, 147), (5.46, 374, 252.5, 121.5)]
        svg = burndown.disegna_grafico("Sprint 4", sprint, 169, righe, NOW)

        self.assertIn("23.5 punti sopra la linea ideale", svg)
        self.assertIn("Previsione: recupero da confermare", svg)
        self.assertNotIn("sprint completato in tempo", svg)

    def test_forecast_label_for_sprints_on_track_or_with_projected_remaining_work(self):
        sprint = {"inizio": START, "giorni": 10}
        cases = [
            ((8, 100, 80, 20), "Previsione: sprint completato in tempo"),
            ((8, 100, 85, 15), "Previsione: sprint completato in tempo"),
            ((8, 100, 60, 40), "Previsione: 25 punti non completati a fine sprint"),
        ]
        for ultima_riga, previsione in cases:
            with self.subTest(ultima_riga=ultima_riga):
                svg = burndown.disegna_grafico("Sprint", sprint, 100, [(0, 100, 0, 100), ultima_riga], NOW)
                self.assertIn(previsione, svg)


PROJECT = "PVT_picus"


def eventi_stato(eventi):
    """Eventi di stato come li restituisce GitHub: (istante, prima, dopo) nel Project letto, oppure con il Project."""
    return [{"createdAt": e[0], "previousStatus": e[1], "status": e[2],
             "project": {"id": e[3] if len(e) > 3 else PROJECT}} for e in eventi]


class BurndownStoricoTests(unittest.TestCase):
    """Stato di completamento personalizzato (#499) e data di completamento dallo storico (#500)."""

    @staticmethod
    def con_storico(stato_ora, eventi, chiusa=None):
        n = node("Task", points=8)
        n["fieldValues"]["nodes"][1]["name"] = stato_ora
        n["content"]["closedAt"] = chiusa
        n["content"]["timelineItems"] = {"nodes": eventi_stato(eventi)}
        return n

    @staticmethod
    def scarica_con_richieste(nodo, cfg, altre_risposte=()):
        """Il task scaricato e i corpi JSON delle richieste fatte a GitHub."""
        with mock.patch.object(burndown.urllib.request, "urlopen",
                               side_effect=[risposta_project([nodo], id=PROJECT), *altre_risposte]) as urlopen:
            task = burndown.scarica_dati(cfg)[ITERATION["title"]]["task"][0]
        return task, [json.loads(chiamata.args[0].data) for chiamata in urlopen.call_args_list]

    @staticmethod
    def residui_nei_giorni(task, giorni):
        return [burndown.residuo(task, datetime(2026, 10, g, 12, tzinfo=burndown.UTC)) for g in giorni]

    def residui(self, nodo, cfg, giorni):
        task, _ = self.scarica_con_richieste(nodo, cfg)
        return self.residui_nei_giorni(task, giorni)

    def test_lo_stato_di_completamento_configurato_vale_done_anche_nello_storico(self):
        nodo = self.con_storico("In progress", [("2026-10-16T10:00:00Z", "Ready", "In progress"),
                                                ("2026-10-18T10:00:00Z", "In progress", "Completato"),
                                                ("2026-10-22T10:00:00Z", "Completato", "In progress")])
        cfg = {**CFG, "valore_fatto": "Completato"}
        self.assertEqual(self.residui(nodo, cfg, [17, 19, 21, 23]), [4, 0, 0, 4])

    def test_lo_stato_di_completamento_configurato_attuale_chiude_il_task(self):
        nodo = self.con_storico("Completato", [("2026-10-18T10:00:00Z", "In progress", "Completato")],
                                chiusa="2026-10-18T11:00:00Z")
        self.assertEqual(self.residui(nodo, {**CFG, "valore_fatto": "Completato"}, [17, 19, 24]), [4, 0, 0])

    def test_il_completamento_segue_il_passaggio_a_done_e_non_la_chiusura_dell_issue(self):
        nodo = self.con_storico("Done", [("2026-10-19T10:00:00Z", "In progress", "In review"),
                                         ("2026-10-23T10:00:00Z", "In review", "Done")],
                                chiusa="2026-10-20T10:00:00Z")
        self.assertEqual(self.residui(nodo, CFG, [18, 21, 22, 24]), [4, 2, 2, 0])

    def test_conta_l_ultimo_passaggio_a_done_dopo_una_riapertura(self):
        nodo = self.con_storico("Done", [("2026-10-17T10:00:00Z", "In review", "Done"),
                                         ("2026-10-19T10:00:00Z", "Done", "In progress"),
                                         ("2026-10-22T10:00:00Z", "In progress", "Done")],
                                chiusa="2026-10-17T11:00:00Z")
        self.assertEqual(self.residui(nodo, CFG, [16, 18, 20, 23]), [2, 0, 4, 0])

    def test_senza_storico_vale_ancora_la_chiusura_dell_issue(self):
        nodo = self.con_storico("Done", [], chiusa="2026-10-20T10:00:00Z")
        self.assertEqual(self.residui(nodo, CFG, [19, 21]), [8, 0])

    def test_contano_solo_i_cambi_di_stato_di_questo_project(self):
        nodo = self.con_storico("Done", [("2026-10-19T10:00:00Z", "In progress", "In review"),
                                         ("2026-10-20T10:00:00Z", "In review", "Done", "PVT_altro"),
                                         ("2026-10-23T10:00:00Z", "In review", "Done")],
                                chiusa="2026-10-20T11:00:00Z")
        task, richieste = self.scarica_con_richieste(nodo, CFG)
        self.assertEqual(self.residui_nei_giorni(task, [18, 21, 22, 24]), [4, 2, 2, 0])
        self.assertIn("project { id }", richieste[0]["query"])

    def test_legge_anche_gli_eventi_oltre_la_prima_pagina(self):
        nodo = self.con_storico("Done", [("2026-10-19T10:00:00Z", "In progress", "In review")],
                                chiusa="2026-10-20T11:00:00Z")
        nodo["content"]["id"] = "I_task"
        nodo["content"]["timelineItems"]["pageInfo"] = {"hasNextPage": True, "endCursor": "pagina-1"}
        seconda = risposta_github({"node": {"timelineItems": {
            "pageInfo": {"hasNextPage": False, "endCursor": None},
            "nodes": eventi_stato([("2026-10-20T10:00:00Z", "In review", "Done", "PVT_altro"),
                                   ("2026-10-23T10:00:00Z", "In review", "Done")])}}})

        task, richieste = self.scarica_con_richieste(nodo, CFG, [seconda])

        self.assertEqual(self.residui_nei_giorni(task, [18, 21, 24]), [4, 2, 0])
        self.assertEqual(richieste[1]["variables"], {"id": "I_task", "after": "pagina-1"})


class BurndownSprintFuturoTests(unittest.TestCase):
    """Uno sprint non ancora iniziato (#498)."""

    def setUp(self):
        self.sprint = {"inizio": date(2026, 10, 30), "giorni": 7,
                       "task": [{"punti": 5.0, "creato": datetime(2026, 10, 20, tzinfo=burndown.UTC),
                                 "chiuso": None, "stato_ora": "Ready", "eventi": []}]}
        self.adesso = datetime(2026, 10, 27, 12, tzinfo=burndown.UTC)     # 2,5 giorni prima dell'inizio

    def test_nessun_giorno_negativo(self):
        base, righe = burndown.calcola_punti(self.sprint, self.adesso)
        self.assertEqual((base, righe), (5.0, []))

    def test_il_grafico_dice_che_lo_sprint_non_e_iniziato_senza_marcatore_fuori_scala(self):
        base, righe = burndown.calcola_punti(self.sprint, self.adesso)
        svg = burndown.disegna_grafico("S2", self.sprint, base, righe, self.adesso)
        self.assertIn("Non iniziato", svg)
        self.assertIn("inizia il 30/10/2026", svg)
        self.assertIn(">7.0</text>", svg)                    # giorni rimasti: tutta la durata
        self.assertNotIn("9.5", svg)
        self.assertNotIn("OGGI", svg)
        self.assertIn(">0 / 5</text>", svg)                  # completati su scope

    def test_il_primo_giorno_lo_sprint_e_in_corso(self):
        inizio = datetime(2026, 10, 30, 6, tzinfo=burndown.UTC)
        base, righe = burndown.calcola_punti(self.sprint, inizio)
        self.assertEqual([r[0] for r in righe], [0.0, 0.25])
        self.assertIn("OGGI", burndown.disegna_grafico("S2", self.sprint, base, righe, inizio))


if __name__ == "__main__":
    unittest.main()
