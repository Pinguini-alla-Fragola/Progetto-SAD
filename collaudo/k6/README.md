# Suite k6 per PICUS

Traffico sintetico che ricalca le chiamate reali delle pagine (Banco, OPT, Operatore), con soglie
legate agli attributi di qualità (QS-01A isolamento, QS-03 prestazioni, QS-07 idempotenza).

## Requisiti
- k6 >= 1.0 (la dashboard web è inclusa). La sonda browser richiede anche Chrome/Chromium.
- Lancia k6 da una macchina **diversa dal server**, con buona banda: se il generatore è il collo di bottiglia
  misuri lui e non PICUS (controlla `dropped_iterations` nel riepilogo).

## Ambiente di prova (obbligatorio)
`BASE_URL` non ha un valore predefinito: va indicato l'ambiente di collaudo **isolato** concordato con PO e tester (con snapshot
del database). La suite rifiuta di partire, prima di qualsiasi richiesta, se `BASE_URL` manca o punta alla demo condivisa
(`demo.picus.strawberrypenguin.it`). Vale anche per l'avvio diretto di `k6 run`: nessun ripiego su `localhost`, l'indirizzo
(anche locale, es. `BASE_URL=http://localhost:8080`) va indicato esplicitamente. Nessuna prova di carico sulla demo condivisa.

## Configurazione
```
cp .env.example .env     # poi compila:
GATE_EMAIL / GATE_PASSWORD   credenziali del gateway /invito (demo online)
PICUS_PASSWORD               password degli account di prova di PICUS (diversa da quella del gateway)
```
`.env` è ignorato da git: il repository è pubblico, non committare mai le credenziali.

## Esecuzione
```
./run.sh smoke        # ~1 min, ogni percorso una volta: SEMPRE per primo
./run.sh carico       # ~27 min, traffico misto a 50 VU
./run.sh stress       # ~24 min, gradini 1-2-4-8-16-32 iter/s (si ferma se errori >10% o p95 >15 s)
./run.sh tutti        # preparazione ~1 h, copertura dei 514 account (15 min), poi scalata come `utenti`
./run.sh utenti       # ~36 min, 100 -> 10.000 utenti contemporanei (il massimo stimato è 5.000)
./run.sh connessioni  # schede aperte (SSE), fino a 100 flussi o 1100 con ACCOUNT_ESTESI=1
./run.sh spike        # ~10 min, base -> picco x20 -> recupero
./run.sh breakpoint   # fino a 20 min, 5 -> 80 iter/s, cerca il punto di rottura
./run.sh soak         # 2 h (DURATA=30m per ridurla), cerca degrado e perdite di risorse
./run.sh qs03         # 17 min, scenario QS-03 (richiede SCRITTURE=1 e dati di volume, vedi sotto)
./run.sh pulizia      # annulla le richieste di collaudo rimaste in stato Creata
```
Senza argomento il container e `run.sh` avviano `smoke`.
Ogni esecuzione scrive in `risultati/<data>-<profilo>/`: `riepilogo.md`, `metriche.json`, `andamento.html`.
Parametri utili (variabili d'ambiente): `SCALA` (moltiplica il carico), `SESSIONI`, `VU_CARICO`, `DURATA`, `FLUSSI_SSE`, `DEBUG=1`.

## Cosa misura ogni profilo
| Profilo | Attributo di qualità | Metriche chiave |
|---|---|---|
| carico | efficienza temporale a carico atteso | `tempo_apertura_coda`, `tempo_percorso`, `errori_servizio` |
| stress | capacità e degrado graduale | metriche per gradino (`{gradino:N}`), risposte 429/5xx |
| utenti | capacità in utenti contemporanei | tabella "Gradini di carico" del riepilogo |
| connessioni | capacità dei flussi SSE | `sse_tenuto`, `sse_rifiutati_503` |
| spike | recuperabilità | errori e tempi nel gradino `recupero` |
| breakpoint | capacità massima | gradino a cui scattano le soglie di interruzione |
| soak | affidabilità nel tempo | andamento dei tempi, `sse_tenuto` |
| qs03 | QS-03 (coda < 2 s, invii < 3 s) | `tempo_apertura_coda_con_invii`, `tempo_invio_*` |
| tutti con scritture | QS-07 / QS-01A | `invii_duplicati`, `invii_persi`, `violazioni_isolamento`, riconciliazione archivio |

I tempi sono **tempi HTTP**. Il tempo percepito dall'utente si misura con `BROWSER=1` (sonda-browser.js).
Sul server, durante il test: `strumenti/monitora.sh > risorse.csv` (CPU e memoria per container).

## Ordine consigliato
1. Snapshot del database, poi `./run.sh smoke` (correggi ogni errore prima di proseguire: `DEBUG=1`).
2. `./run.sh carico`: la misura di riferimento per gli attributi di qualità.
3. `./run.sh utenti` e `./run.sh breakpoint`: dove inizia a faticare.
4. `spike`, `connessioni`, `soak`; poi `qs03` con `SCRITTURE=1`.

Sul server, in ogni prova: `strumenti/monitora.sh > risorse.csv`. Fra una prova e l'altra attendi almeno 5 minuti.

## Profilo `tutti` e percorsi su orari e appuntamenti (PR #695)
`./run.sh tutti` (su Windows `.\run.ps1 tutti`) apre una sessione per **ognuno dei 514 account** della demo
(banco, `opt-a/b`, `opt-mappa-001..450`, `operatore`, `operatore-demo-01..60`, più `BANCO_EXTRA` sessioni del Banco):
1. **copertura**: ogni persona percorre una volta il flusso del proprio ruolo (`utenti_coperti` deve valere 514 e `sessioni_banco_extra` 4, cioè le 518 sessioni);
2. **scalata**: da 100 a 10.000 utenti contemporanei come il profilo `utenti`, con gli account distribuiti su tutti.
   I nuovi percorsi (anche in carico/stress/utenti/soak, con `QUOTA_ORARI`) sono letture: calendario con apertura degli
   appuntamenti e `.ics`, trattativa (`/proposte`, `/proposte/orari`), offerta con le fasce (`/api/catalogo/offerte-opt/{id}`),
   pratiche in programmazione del Banco, confronto del carico delle OPT 265, 255 e 256.
   Nuovi controlli: `violazioni_isolamento` anche sulle trattative altrui; `orari_incoerenti` se la demo non contiene le
   fasce dichiarate (265: M01 e M02, almeno 5; 255: M01, almeno 2; 256: M01 con almeno una fascia; seed #704). Metriche: `tempo_calendario`, `tempo_trattativa`, `tempo_offerta`.
   Gli appuntamenti della fixture sono datati dal primo caricamento; il calendario legge ±30 giorni.
   Regole di accesso rispettate dai percorsi: la trattativa (`/proposte`, `/proposte/orari`) si legge solo come erogatore
   assegnato, cioè dal calendario con ruolo `EROGATORE` (il richiedente riceverebbe 403; per lui restano dettaglio e `.ics`).
   `/api/richieste/mie` elenca per titolare e non legge la trattativa; da lì parte solo la verifica di isolamento, con un
   account OPT estraneo (né titolare, né nominato nella pratica, né della fixture). I candidati (`/api/richieste/{id}/candidati`)
   si leggono su pratiche `CREATA` o `PRESA_IN_CARICO` (sulle pratiche in programmazione il servizio risponde 409); se la coda
   non ne contiene, il Banco lo segnala nel log e non esegue la chiamata.
   Il login ammette 60 accessi ogni 5 minuti per IP: con 518 sessioni la preparazione dura circa 45-60 minuti.

## Account della simulazione
`demo_coordinamento.py --dati-fittizi` crea 450 OPT, 60 operatori e circa 6.500 richieste, . Dalla PR #695 tutte le OPT hanno la
password; fra gli operatori la hanno solo `operatore` e `operatore-demo-01..03`.
Con questi le sessioni condividono pochi account (dati in cache, risultati ottimistici). Per usarli tutti, sul server
della **demo** esegui `strumenti/abilita-account-simulazione.sql` (il comando è in testa al file), poi
`ACCOUNT_ESTESI=1 SESSIONI=220 ./run.sh ...`. Oltre 55 sessioni la preparazione attende 5 minuti a blocco.
A fine collaudo: `disabilita-account-simulazione.sql` (solo operatori: le OPT restano accessibili per scelta della PR).

## Il generatore per 5.000-10.000 utenti
Ogni utente virtuale occupa circa 0,6 MB già all'avvio (misurato con k6 2.4) e di più durante il test: per il
profilo `utenti` fino a 10.000 servono almeno 16 GB di RAM. Se k6 termina con "Killed", la memoria è finita:
riduci con `LIVELLI=100,500,1000,2500,5000` o dividi il carico su più macchine con `--execution-segment`
(documentazione k6). Serve anche `ulimit -n 65535`.

## Limiti di PICUS da tenere presenti (letti dal codice)
- Login: 60 ogni 5 minuti per IP. La suite riusa le sessioni: il test **non** misura migliaia di accessi simultanei.
- SSE: 5 flussi per sessione, 10 per account, 1.000 in tutto; oltre il totale risponde 503. Con 5.000 utenti
  connessi, gran parte resta senza aggiornamenti automatici (il browser ripiega su una rilettura periodica).
- Il limite per IP riguarda solo accesso, recupero e attivazione: le API usate dal carico non ne hanno.
- Pool del database: non configurato, quindi vale il predefinito di Spring Boot (10 connessioni).
  Il container della webapp ha 1 GB di memoria. Sono i primi indiziati quando i tempi salgono.

## Attenzione sulla demo online
- **Scritture** (`SCRITTURE=1`): creano richieste e schede reali. Fai prima uno snapshot del database;
  `pulizia` annulla le richieste rimaste in stato Creata, ma restano in archivio.
- Per QS-03 usa `FIXTURE=1 SCRITTURE=1 ABILITA_RETTIFICHE=1` (le rettifiche vengono ripristinate a fine test).
  I dati della simulazione hanno 60 operatori, meno dei 100 previsti dallo scenario: dichiaralo nella relazione.
- Con un solo IP sorgente la banda del generatore può diventare il limite: controllala.

## Esecuzione con Docker
L'immagine contiene k6 2.4.0 e Chromium (per la sonda browser) più la suite. Le credenziali **non** sono nell'immagine
(`.dockerignore` esclude `.env`): si passano a runtime.

```
docker build -t picus-collaudo .          # una volta sola, dalla cartella k6
docker run --rm --env-file .env --ulimit nofile=65535:65535 -v "$PWD/risultati:/app/risultati" picus-collaudo
```
- `BASE_URL` (ambiente isolato) è obbligatorio, nel `.env` o con `-e BASE_URL=...`; manca o è la demo condivisa → il container si ferma prima di ogni richiesta.
- Senza argomenti parte il profilo `smoke` (sempre il primo giro); per un altro, aggiungilo in fondo: `... picus-collaudo carico`, `... stress`, `... utenti`.
- Il container non gira da root (utente 10001). Su Linux la cartella `risultati` montata deve essere scrivibile da
  quell'utente: in alternativa aggiungi `--user "$(id -u):$(id -g)"`. Con Docker Desktop non serve.
- Sostituisci `$PWD` con `%cd%` (cmd) o `${PWD}` (PowerShell) su Windows.
- Le variabili del `.env` si possono anche passare una a una: `-e PICUS_PASSWORD=... -e GATE_EMAIL=... -e GATE_PASSWORD=... -e SCRITTURE=0`.
  Le virgolette nel `.env` (es. `PICUS_PASSWORD='...'`) vengono tolte dall'entrypoint.
- Parametri come `SCALA`, `DURATA`, `LIVELLI`, `DEBUG=1` vanno passati con `-e` (es. `-e DURATA=5m`).
- Riepilogo, metriche e grafico (`riepilogo.md`, `metriche.json`, `andamento.html`) finiscono in `./risultati/`.

### Smoke di verifica sulla demo condivisa

Il carico sulla demo condivisa resta vietato. Per controllare che suite, credenziali e gateway funzionino si può lanciare
**solo** lo `smoke` (un utente virtuale, sole letture), con un consenso esplicito:

```
BASE_URL='https://demo.picus.strawberrypenguin.it'
GATE_EMAIL='...'            # credenziali del gateway /invito, fornite al tester
GATE_PASSWORD='...'
PICUS_PASSWORD='...'        # password in chiaro degli account di prova della demo
DEMO_SOLO_SMOKE=1
```
```
docker run --rm --env-file .env -v "$PWD/risultati:/app/risultati" -e FIXTURE=1 picus-collaudo smoke
```
- Ammesso solo con il profilo `smoke`, senza `SCRITTURE=1`, `ABILITA_RETTIFICHE=1` e `ACCOUNT_ESTESI=1`: in caso contrario la suite
  si ferma prima di ogni richiesta. Ogni altro profilo sulla demo è rifiutato anche con `DEMO_SOLO_SMOKE=1`.
- Le credenziali vanno solo nel `.env` locale del tester (ignorato da git), mai nel repository né nelle chat.
- Lo smoke sulla demo non sostituisce le baseline: carico, utenti, breakpoint e qs03 richiedono l'ambiente isolato.
  Se la cartella non è scrivibile dall'utente del container aggiungi `--user "$(id -u):$(id -g)"`.
- Dashboard dal vivo: aggiungi `-p 5665:5665` e apri http://localhost:5665.
- Codice di uscita del container = quello di k6 (0 = soglie rispettate, 99 = soglie non rispettate), utile in CI.
- Prima di partire l'entrypoint verifica che `BASE_URL` sia raggiungibile (si salta con `-e SKIP_PREFLIGHT=1`).
- Immagine senza Chromium: `docker build --build-arg WITH_BROWSER=0 -t picus-collaudo .` (poi non usare `BROWSER=1`).

## Ripristino delle rettifiche e verifica della fixture orari
- Con `SCRITTURE=1 ABILITA_RETTIFICHE=1` la suite apre le finestre di rettifica e conserva la versione prodotta da quella
  modifica (risposta del PUT). A fine prova ripristina i valori precedenti **solo se** la configurazione è ancora a quella
  versione. Se il Banco l'ha cambiata nel frattempo, se non è leggibile, se l'esito dell'apertura è incerto o se il PUT di
  ripristino fallisce, non scrive nulla: il riepilogo riporta `RETTIFICHE DA VERIFICARE`, la soglia
  `rettifiche_da_verificare` diventa rossa e il log del teardown indica quale configurazione controllare ("[rettifiche]").
- La fixture orari (PR #695, completata dalla **#704**, già in `main`; vincolo della #681: almeno una fascia per ogni misura)
  si controlla sulle tre OPT dei casi, **per misura e senza compensazioni**. Le misure si riconoscono con la mappa
  codice → id ricavata a ogni prova da `/api/catalogo/misure` (nessun id fisso; l'offerta espone `misuraId`). Attese: la 265 ha
  M01 e M02 con almeno 5 fasce in totale (somma delle sole due misure), la 255 ha M01 con almeno 2 fasce (contate sulle sole voci
  di M01: le fasce di altre misure, come M03, non compensano), la 256 ha M01 con almeno una fascia (nel seed #704 due: giovedì
  10:00-12:30, venerdì 14:00-17:00). Ogni voce dell'offerta, di qualunque misura, deve avere almeno una fascia. Motivi distinti in
  `orari_incoerenti`: `offerta_vuota`, `m01_assente_catalogo`, `misura_assente_catalogo`, `misura_non_identificabile` (nessuna voce
  indica la misura: non si valida contando le voci), `misura_assente`, `misura_senza_fasce`, `fasce_mancanti`. Le misure non si
  sostituiscono mai con un'altra (il ripiego per i flussi generici, `misuraCiclo`, è separato). In `smoke` i tre controlli sono
  espliciti e se una OPT manca dalle sessioni la prova fallisce. Se la fixture è esclusa (`FIXTURE=0`) il riepilogo riporta
  "scenario non verificato". Il caso storico senza orari non fa parte del collaudo k6.
- Le consultazioni del Banco (`bancoOrari`) propagano gli errori al profilo `tutti`: una risposta 503 rende la persona
  una `consultazioni_fallite`, non una `utenti_coperti`.
- Gli script SQL usano `account_id uuid`. Se una versione precedente aveva creato `picus_demo.k6_modifiche_account` con
  `bigint`, viene ricreata solo se è vuota; con righe presenti lo script si ferma.
