#!/usr/bin/env python3
"""Burndown di uno sprint da un GitHub Project (v2): scrive un CSV e un grafico SVG.

Conta solo le issue di tipo Task (TASK_TYPE): sono i task tecnici. Story, Epic, Bug, Question,
Pull Request, bozze e contenuti non disponibili non entrano in scope, completati e rimanenti.
Punti di un task: solo il campo Number Estimate; senza Estimate il task vale 0 (la taglia Size non si usa).
Il lavoro rimasto dipende dallo stato (RESIDUO_PER_STATO): Ready 75%, In progress 50%, In review 25%,
Done 0% del peso. Lo stato nel tempo viene dagli eventi di stato dell'issue in questo Project.
Solo libreria standard.

Variabili d'ambiente (le prime tre sono obbligatorie):
  PROJECT_TOKEN, PROJECT_OWNER, PROJECT_NUMBER
  OWNER_TYPE (user), ITERATION_TITLE (sprint in corso), OUT_DIR (docs/burndown)
  ITERATION_FIELD (Iteration), STATUS_FIELD (Status), DONE_VALUE (Done),
  POINTS_FIELD (Estimate), TASK_TYPE (Task)
  START_DATE_FIELD (Start date), START_DATE_ITERATION_ID (opzionale, ID della sola iterazione che usa il campo)
"""
import csv
import html
import json
import os
import re
import urllib.request
from datetime import date, datetime, timedelta, timezone
from pathlib import Path

# quota di punti ancora da fare per stato; Done vale 0 (task terminato, si sottrae l'intero peso)
RESIDUO_PER_STATO = {"Backlog": 1.0, "Ready": 0.75, "In progress": 0.5, "In review": 0.25, "Done": 0.0}
UTC = timezone.utc

# Cambio di stato di un item in un Project; la cronologia dell'issue li contiene per tutti i suoi Project.
EVENTO_STATO = "... on ProjectV2ItemStatusChangedEvent { createdAt previousStatus status project { id } }"

# TIPO_PROPRIETARIO diventa "user" o "organization"
QUERY = """
query($login:String!, $num:Int!, $after:String) {
  TIPO_PROPRIETARIO(login:$login) {
    projectV2(number:$num) {
      id title
      items(first:100, after:$after) {
        pageInfo { hasNextPage endCursor }
        nodes {
          createdAt updatedAt
          content {
            __typename
            ... on Issue { id number title url closedAt issueType { name }
              assignees(first:1) { totalCount }
              timelineItems(first:100, itemTypes:[PROJECT_V2_ITEM_STATUS_CHANGED_EVENT]) {
                pageInfo { hasNextPage endCursor }
                nodes { EVENTO_STATO }
              } }
            ... on PullRequest { number title closedAt }
            ... on DraftIssue { title }
          }
          fieldValues(first:30) {
            nodes {
              __typename
              ... on ProjectV2ItemFieldSingleSelectValue { name field { ... on ProjectV2FieldCommon { name } } }
              ... on ProjectV2ItemFieldNumberValue { number field { ... on ProjectV2FieldCommon { name } } }
              ... on ProjectV2ItemFieldDateValue { date field { ... on ProjectV2FieldCommon { name } } }
              ... on ProjectV2ItemFieldIterationValue { iterationId title startDate duration field { ... on ProjectV2FieldCommon { name } } }
            }
          }
        }
      }
    }
  }
}
""".replace("EVENTO_STATO", EVENTO_STATO)

# Pagine successive degli eventi di stato di un'issue, oltre i primi 100.
QUERY_EVENTI = """
query($id:ID!, $after:String) {
  node(id:$id) {
    ... on Issue {
      timelineItems(first:100, after:$after, itemTypes:[PROJECT_V2_ITEM_STATUS_CHANGED_EVENT]) {
        pageInfo { hasNextPage endCursor }
        nodes { EVENTO_STATO }
      }
    }
  }
}
""".replace("EVENTO_STATO", EVENTO_STATO)


def chiedi(cfg, query, variabili):
    """Esegue una query GraphQL di GitHub e ne restituisce i dati."""
    corpo = json.dumps({"query": query, "variables": variabili}).encode()
    richiesta = urllib.request.Request("https://api.github.com/graphql", data=corpo, headers={
        "Authorization": f"Bearer {cfg['token']}", "Content-Type": "application/json"})
    with urllib.request.urlopen(richiesta, timeout=30) as risposta:
        risposta = json.load(risposta)
    if "errors" in risposta:
        raise SystemExit(f"Errore GraphQL: {risposta['errors']}")
    return risposta["data"]


def eventi_nel_project(cfg, contenuto, progetto):
    """Eventi di stato dell'issue nel solo Project letto, comprese le pagine oltre i primi 100: la cronologia
    appartiene all'issue e contiene anche i cambi di stato degli altri Project in cui compare."""
    eventi = contenuto.get("timelineItems") or {}
    nodi = list(eventi.get("nodes") or [])
    pagina = eventi.get("pageInfo") or {}
    while pagina.get("hasNextPage"):
        risposta = chiedi(cfg, QUERY_EVENTI, {"id": contenuto["id"], "after": pagina["endCursor"]})
        eventi = risposta["node"]["timelineItems"]
        nodi += eventi["nodes"]
        pagina = eventi["pageInfo"]
    return [e for e in nodi if e and (e.get("project") or {}).get("id") == progetto]


def scarica_dati(cfg):
    """Legge il Project da GitHub e restituisce i task conteggiati, divisi per sprint:
    {titolo: {"inizio": date, "giorni": int, "task": [{"titolo", "punti", "creato", "chiuso"}]}}"""
    tipo = "organization" if cfg["tipo"] == "organization" else "user"
    query = QUERY.replace("TIPO_PROPRIETARIO", tipo)
    righe, cursore = [], None
    while True:
        progetto = chiedi(cfg, query, {"login": cfg["proprietario"], "num": cfg["numero"],
                                       "after": cursore})[tipo]["projectV2"]
        pagina = progetto["items"]
        righe += pagina["nodes"]
        if not pagina["pageInfo"]["hasNextPage"]:
            break
        cursore = pagina["pageInfo"]["endCursor"]

    data = lambda testo: datetime.fromisoformat(testo.replace("Z", "+00:00")) if testo else None
    campo_data_inizio = cfg.get("campo_data_inizio") or "Start date"
    sprint = {}
    for riga in righe:
        campi = {(v.get("field") or {}).get("name"): v for v in riga["fieldValues"]["nodes"]}   # nome campo -> valore
        it = campi.get(cfg["campo_sprint"], {})
        if "startDate" not in it:
            continue
        # lo sprint esiste anche se l'item è escluso
        s = sprint.setdefault(it["title"], {"task": []})
        s["inizio"], s["giorni"] = date.fromisoformat(it["startDate"]), int(it["duration"])
        contenuto = riga["content"] or {}
        tipo = (contenuto.get("issueType") or {}).get("name", "").strip().casefold()
        if contenuto.get("__typename") != "Issue" or tipo != cfg["tipo_task"].strip().casefold():
            continue        # contano solo i task tecnici: né Story, Epic, Bug, Question, PR o bozze
        # La data pianificata cambia solo l'ingresso nel perimetro dello sprint selezionato.
        previsto = None
        if it.get("iterationId") and it["iterationId"] == cfg.get("iterazione_data_inizio"):
            giorno = campi.get(campo_data_inizio, {}).get("date")
            if giorno:
                s["campo_data_inizio"] = campo_data_inizio
                previsto = datetime.combine(date.fromisoformat(giorno), datetime.min.time(), UTC)
        stima = campi.get(cfg["campo_punti"], {}).get("number")
        punti = stima if stima is not None else 0
        # lo stato di completamento configurato (DONE_VALUE) vale Done, anche nello storico
        normalizza = lambda stato: "Done" if stato == cfg["valore_fatto"] else stato
        stato_ora = normalizza(campi.get(cfg["campo_stato"], {}).get("name"))
        eventi = sorted((data(e["createdAt"]), normalizza(e.get("previousStatus")), normalizza(e.get("status")))
                        for e in eventi_nel_project(cfg, contenuto, progetto.get("id")))
        chiuso = completato_il(eventi, data(contenuto.get("closedAt")) or data(riga["updatedAt"])) \
            if stato_ora == "Done" else None
        s["task"].append({"titolo": contenuto.get("title", "?"), "punti": float(punti),
                          "creato": data(riga["createdAt"]), "previsto": previsto, "chiuso": chiuso,
                          "stato_ora": stato_ora, "eventi": eventi, "stima": stima,
                          "numero": contenuto.get("number"), "url": contenuto.get("url"),
                          "assegnato": bool((contenuto.get("assignees") or {}).get("totalCount", 0))})
    return sprint


def completato_il(eventi, chiusura):
    """Istante di completamento di un task in Done: l'ultimo passaggio a Done nello storico del Project se c'è,
    altrimenti la chiusura dell'issue (o, senza chiusura, l'ultimo aggiornamento)."""
    passaggi = [istante for istante, _, stato in eventi if stato == "Done"]
    return passaggi[-1] if passaggi else chiusura


def scegli_sprint(dati, titolo, oggi):
    """Titolo dello sprint da disegnare: quello richiesto, altrimenti quello in corso, altrimenti l'ultimo."""
    if titolo:
        if titolo not in dati:
            raise SystemExit(f"Iterazione «{titolo}» non trovata. Disponibili: {sorted(dati)}")
        return titolo
    if not dati:
        raise SystemExit("Nessuna iterazione trovata negli item del Project.")
    for nome, s in dati.items():
        if s["inizio"] <= oggi < s["inizio"] + timedelta(days=s["giorni"]):
            return nome
    return max(dati, key=lambda nome: dati[nome]["inizio"])


def stato_a(task, istante):
    """Stato del task a un istante: dopo l'ultimo evento già avvenuto; prima del primo, lo stato che
    quell'evento lasciava; senza eventi, lo stato attuale. Se è chiuso, vale Done."""
    if task["chiuso"] and task["chiuso"] <= istante:
        return "Done"
    # Prima dell'inserimento nel Project un task retrodatato pesa per intero.
    if task.get("previsto") and istante < task["creato"]:
        return "Backlog"
    eventi = task.get("eventi") or []
    passati = [e for e in eventi if e[0] <= istante]
    if passati:
        return passati[-1][2]
    if eventi:
        return eventi[0][1] or "Backlog"
    ora = task.get("stato_ora") or "Backlog"
    return "Backlog" if ora == "Done" else ora      # Done senza chiusura già avvenuta: non ancora finito


def residuo(task, istante):
    """Punti ancora da fare per il task a un istante, secondo RESIDUO_PER_STATO (stato ignoto = 100%)."""
    return task["punti"] * RESIDUO_PER_STATO.get(stato_a(task, istante), 1.0)


def calcola_punti(sprint, adesso):
    """Punti a ogni mezzanotte dello sprint fino a adesso, più adesso se lo sprint è in corso.
    Restituisce (base, righe) con righe = [(giorni dall'inizio, scope, completati, rimanenti)];
    per uno sprint non ancora iniziato righe è vuota e base è la somma dei punti dei task."""
    task, giorni = sprint["task"], sprint["giorni"]
    t0 = datetime.combine(sprint["inizio"], datetime.min.time(), UTC)
    istanti = [t0 + timedelta(days=k) for k in range(giorni + 1) if t0 + timedelta(days=k) <= adesso]
    if t0 <= adesso < t0 + timedelta(days=giorni):
        istanti.append(adesso)

    def aggiunto(t):
        if t.get("previsto"):
            return t["previsto"]
        # Senza data esplicita, il primo giorno di planning vale dall'inizio dello sprint.
        return t0 if t["creato"] < t0 + timedelta(days=1) else t["creato"]

    righe = []
    for istante in istanti:
        scope = sum(t["punti"] for t in task if aggiunto(t) <= istante)
        fatti = scope - sum(residuo(t, istante) for t in task if aggiunto(t) <= istante)
        righe.append(((istante - t0).total_seconds() / 86400, scope, fatti, scope - fatti))
    base = righe[0][1] if righe and righe[0][1] > 0 else sum(t["punti"] for t in task)
    return base, righe


def disegna_grafico(titolo, sprint, base, righe, adesso):
    """Restituisce l'SVG: riquadri di stato, punti rimanenti, linea ideale, previsione."""
    inizio, giorni = sprint["inizio"], sprint["giorni"]
    W, H = 960, 600
    giorno_ora = righe[-1][0] if righe else 0.0
    # senza righe lo sprint non è ancora iniziato: tutto il lavoro previsto è ancora da fare
    scope, fatti, rimanenti = (righe[-1][1], righe[-1][2], righe[-1][3]) if righe else (base, 0.0, base)
    futuro = not righe
    concluso = giorno_ora >= giorni
    ideale = lambda g: base * (1 - g / giorni)
    scarto = rimanenti - ideale(giorno_ora)          # > 0 in ritardo, < 0 in anticipo
    giorni_rimasti = max(0.0, giorni - giorno_ora)
    # Il ritmo conta solo i punti chiusi durante lo sprint: quelli già fatti alla partenza non sono avanzamento.
    iniziali = righe[0][2] if righe else 0.0
    velocita = max(0.0, fatti - iniziali) / giorno_ora if giorno_ora > 0 else 0.0
    previsione = rimanenti if concluso else max(0.0, rimanenti - velocita * giorni_rimasti)
    y_max = max([base, scope, 1.0] + [r[1] for r in righe]) * 1.12
    px0, py0, pw, ph = 100, 220, 790, 280            # zona del grafico
    X = lambda g: px0 + pw * g / giorni
    Y = lambda v: py0 + ph * (1 - v / y_max)
    o = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {W} {H}" width="{W}" height="{H}" font-family="Arial">',
         f'<rect width="{W}" height="{H}" fill="#f3f4f6"/>']

    def testo(x, y, s, dim=12, ancora="middle", colore="#0f172a", peso="normal"):
        o.append(f'<text x="{x:.1f}" y="{y:.1f}" font-size="{dim}" text-anchor="{ancora}" fill="{colore}" '
                 f'font-weight="{peso}">{html.escape(str(s))}</text>')

    def linea(x1, y1, x2, y2, colore, sp=1.5, tratto=""):
        d = f' stroke-dasharray="{tratto}"' if tratto else ""
        o.append(f'<line x1="{x1:.1f}" y1="{y1:.1f}" x2="{x2:.1f}" y2="{y2:.1f}" stroke="{colore}" stroke-width="{sp}"{d}/>')

    def rettangolo(x, y, w, h, riempimento, rx=8, bordo="none", sp=1, op=1.0):
        o.append(f'<rect x="{x:.1f}" y="{y:.1f}" width="{w:.1f}" height="{h:.1f}" rx="{rx}" fill="{riempimento}" '
                 f'fill-opacity="{op}" stroke="{bordo}" stroke-width="{sp}"/>')

    def poligono(punti, riempimento="none", op=1.0, bordo="none", sp=1.5, tratto="", chiuso=True):
        tag, f = ("polygon", riempimento) if chiuso else ("polyline", "none")
        d = f' stroke-dasharray="{tratto}"' if tratto else ""
        o.append(f'<{tag} points="' + " ".join(f"{x:.1f},{y:.1f}" for x, y in punti) +
                 f'" fill="{f}" fill-opacity="{op}" stroke="{bordo}" stroke-width="{sp}" stroke-linejoin="round"{d}/>')

    # intestazione
    testo(40, 42, f"Burndown · {titolo}", 22, "start", "#111827", "bold")
    testo(40, 62, f"{inizio:%d/%m/%Y} → {inizio + timedelta(days=giorni):%d/%m/%Y} · aggiornato al "
                  f"{adesso:%d/%m %H:%M} UTC", 12, "start", "#6b7280")
    if campo := sprint.get("campo_data_inizio"):
        testo(920, 62, f"Perimetro ricostruito con {campo}", 12, "end", "#6b7280")
    # riquadri
    if futuro:
        stato = ("Non iniziato", f"inizia il {inizio:%d/%m/%Y}", "#6b7280")
    elif concluso:
        stato = ("Concluso", "tutto completato" if rimanenti <= 0 else f"{rimanenti:g} punti non completati",
                 "#047857" if rimanenti <= 0 else "#b91c1c")
    elif scarto > 0.5:
        stato = ("In ritardo", f"{scarto:.1f} punti sopra la linea ideale", "#b91c1c")
    elif scarto < -0.5:
        stato = ("In anticipo", f"{-scarto:.1f} punti sotto la linea ideale", "#1d4ed8")
    else:
        stato = ("In linea", "sulla linea ideale", "#047857")
    perc = f"{fatti / scope:.0%} del lavoro" if scope else "nessun task"
    riquadri = [("RIMANENTI", f"{rimanenti:g}", "punti", "#1d4ed8"),
                ("COMPLETATI", f"{fatti:g} / {scope:g}", perc, "#047857"),
                ("GIORNI RIMASTI", f"{giorni_rimasti:.1f}", f"su {giorni}", "#6d28d9"),
                ("STATO", stato[0], stato[1], stato[2])]
    for k, (etichetta, valore, sotto, colore) in enumerate(riquadri):
        x = 40 + k * 224
        rettangolo(x, 82, 208, 92, "#ffffff", 12, "#e5e7eb")
        rettangolo(x, 82, 6, 92, colore, 3)
        testo(x + 20, 106, etichetta, 11, "start", "#6b7280", "bold")
        testo(x + 20, 142, valore, 28 if len(str(valore)) < 9 else 22, "start", colore, "bold")
        testo(x + 20, 162, sotto, 11, "start", "#6b7280")
    rettangolo(40, 192, 880, 394, "#ffffff", 12, "#e5e7eb")
    # griglia
    passo = next((p for p in (1, 2, 5, 10, 20, 50, 100) if y_max / p <= 8), 100)
    for v in range(0, int(y_max) + 1, passo):
        linea(px0, Y(v), px0 + pw, Y(v), "#f1f5f9", 1)
        testo(px0 - 8, Y(v) + 4, v, 11, "end", "#6b7280")
    ogni = max(1, round(giorni / 7))
    for g in range(0, giorni + 1, ogni):
        linea(X(g), py0, X(g), py0 + ph, "#f8fafc", 1)
        testo(X(g), py0 + ph + 16, f"{inizio + timedelta(days=g):%d/%m}", 10, "middle", "#6b7280")
    # area colorata tra reale e ideale (rosa = in ritardo, azzurra = in anticipo)
    xs, reali = [r[0] for r in righe], [r[3] for r in righe]
    for i in range(len(xs) - 1):
        x0, x1, a0, a1 = xs[i], xs[i + 1], reali[i], reali[i + 1]
        d0, d1 = a0 - ideale(x0), a1 - ideale(x1)
        if d0 * d1 >= 0:
            colore = "#f9a8d4" if (d0 + d1) > 0 else "#93c5fd"
            poligono([(X(x0), Y(a0)), (X(x1), Y(a1)), (X(x1), Y(ideale(x1))), (X(x0), Y(ideale(x0)))], colore, 0.5)
        else:
            # le linee si incrociano: due triangoli divisi nel punto d'incrocio
            quota = d0 / (d0 - d1)
            xc = x0 + quota * (x1 - x0)
            yc = ideale(xc)
            poligono([(X(x0), Y(a0)), (X(xc), Y(yc)), (X(x0), Y(ideale(x0)))], "#f9a8d4" if d0 > 0 else "#93c5fd", 0.5)
            poligono([(X(xc), Y(yc)), (X(x1), Y(a1)), (X(x1), Y(ideale(x1)))], "#f9a8d4" if d1 > 0 else "#93c5fd", 0.5)
    poligono([(X(0), Y(base)), (X(giorni), Y(0))], bordo="#6b7280", sp=2, tratto="7 5", chiuso=False)
    if not concluso and velocita > 0:
        poligono([(X(giorno_ora), Y(rimanenti)), (X(giorni), Y(previsione))], bordo="#ea580c", sp=2.2, tratto="3 4", chiuso=False)
    if righe:
        poligono([(X(x), Y(a)) for x, a in zip(xs, reali)], bordo="#2563eb", sp=3, chiuso=False)
        for x, a in zip(xs, reali):
            o.append(f'<circle cx="{X(x):.1f}" cy="{Y(a):.1f}" r="3.2" fill="#ffffff" stroke="#2563eb" stroke-width="2"/>')
    if not concluso and not futuro:
        linea(X(giorno_ora), py0, X(giorno_ora), py0 + ph, "#ef4444", 1.3, "4 3")
        rettangolo(X(giorno_ora) - 24, py0 - 4, 48, 18, "#ef4444", 9)
        testo(X(giorno_ora), py0 + 9, "OGGI", 10, "middle", "#ffffff", "bold")
        if velocita > 0:
            # La proiezione può arrivare a zero anche se il residuo è sopra la linea ideale.
            # La tolleranza assorbe solo gli errori numerici quando il residuo è sulla linea.
            in_tempo = previsione < 0.5 and scarto <= 1e-9
            if in_tempo:
                msg = "Previsione: sprint completato in tempo"
            elif previsione < 0.5:
                msg = "Previsione: recupero da confermare"
            else:
                msg = f"Previsione: {previsione:.0f} punti non completati a fine sprint"
            bx, by = X(giorni), py0 + 32
            o.append(f'<circle cx="{bx:.1f}" cy="{Y(previsione):.1f}" r="5" fill="#ea580c"/>')
            linea(bx, by + 26, bx, Y(previsione) - 6, "#ea580c", 1.2, "3 3")
            rettangolo(bx - 290, by, 290, 26, "#f0fdf4" if in_tempo else "#fff7ed", 13, "#16a34a" if in_tempo else "#ea580c", 1.2)
            testo(bx - 145, by + 17, msg, 11, "middle", "#15803d" if in_tempo else "#c2410c", "bold")
    # legenda
    voci = [(100, 534, "#2563eb", "", "punti rimanenti"), (260, 534, "#6b7280", "7 5", "ideale")]
    if not concluso and velocita > 0:
        voci.append((340, 534, "#ea580c", "3 4", f"previsione al ritmo attuale ({velocita:.1f} punti/giorno)"))
    for x, y, colore, tratto, descrizione in voci:
        linea(x, y, x + 30, y, colore, 3, tratto)
        testo(x + 38, y + 4, descrizione, 12, "start", "#374151")
    rettangolo(100, 551, 22, 14, "#f9a8d4", 3, op=0.7)
    testo(128, 562, "area rosa: in ritardo rispetto all'ideale", 12, "start", "#374151")
    rettangolo(430, 551, 22, 14, "#93c5fd", 3, op=0.7)
    testo(458, 562, "area azzurra: in anticipo rispetto all'ideale", 12, "start", "#374151")
    o.append("</svg>")
    return "\n".join(o)


def riepilogo_sprint(titolo, task):
    """Elenca i dati da completare nel riepilogo Actions del burndown."""
    righe = ["## Riepilogo dello sprint", "", html.escape(titolo), ""]
    sezioni = (
        ("Task senza Estimate", [t for t in task if t["stima"] is None]),
        ("Task in In progress senza assegnatario",
         [t for t in task if t["stato_ora"] == "In progress" and not t["assegnato"]]),
    )
    for titolo_sezione, elementi in sezioni:
        righe.extend([f"### {titolo_sezione} ({len(elementi)})", ""])
        for t in elementi:
            testo = html.escape(" ".join(t["titolo"].split()))
            testo = re.sub(r"([\\\[\]_*`])", r"\\\1", testo)
            link = f"[#{t['numero']}](<{t['url']}>) " if t["url"] and t["numero"] else ""
            righe.append(f"- {link}{testo}")
        if not elementi:
            righe.append("Nessun task.")
        righe.append("")
    return "\n".join(righe) + "\n"


def main():
    env = os.environ
    cfg = {"token": env["PROJECT_TOKEN"], "tipo": env.get("OWNER_TYPE", "user"),
           "proprietario": env["PROJECT_OWNER"], "numero": int(env["PROJECT_NUMBER"]),
           "campo_sprint": env.get("ITERATION_FIELD", "Iteration"), "campo_stato": env.get("STATUS_FIELD", "Status"),
           "valore_fatto": env.get("DONE_VALUE", "Done"), "campo_punti": env.get("POINTS_FIELD", "Estimate"),
           "tipo_task": env.get("TASK_TYPE", "Task"),
           "campo_data_inizio": env.get("START_DATE_FIELD"),
           "iterazione_data_inizio": env.get("START_DATE_ITERATION_ID")}
    dati = scarica_dati(cfg)
    adesso = datetime.now(UTC)
    titolo = scegli_sprint(dati, env.get("ITERATION_TITLE", ""), adesso.date())
    base, righe = calcola_punti(dati[titolo], adesso)
    svg = disegna_grafico(titolo, dati[titolo], base, righe, adesso)

    cartella = Path(env.get("OUT_DIR", "docs/burndown"))
    cartella.mkdir(parents=True, exist_ok=True)
    nome = re.sub(r"[^a-z0-9]+", "-", titolo.lower()).strip("-")
    with open(cartella / f"burndown-{nome}.csv", "w", newline="", encoding="utf-8") as fh:
        w = csv.writer(fh)
        w.writerow(["giorno", "scope", "completati", "rimanenti"])
        w.writerows([(f"{r[0]:.2f}", r[1], r[2], r[3]) for r in righe])
    (cartella / f"burndown-{nome}.svg").write_text(svg, encoding="utf-8")
    (cartella / "burndown-latest.svg").write_text(svg, encoding="utf-8")     # il README punta a questo
    print(f"{titolo}: {len(dati[titolo]['task'])} item conteggiati, base {base:g} punti, rimanenti {righe[-1][3]:g}"
          if righe else f"{titolo}: sprint non ancora iniziato, base {base:g} punti")
    if percorso := env.get("GITHUB_STEP_SUMMARY"):
        with open(percorso, "a", encoding="utf-8") as summary:
            summary.write(riepilogo_sprint(titolo, dati[titolo]["task"]))


if __name__ == "__main__":
    main()
