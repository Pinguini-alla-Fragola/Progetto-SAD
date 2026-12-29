# Pagina pubblica sullo stato dei servizi

La pagina appartiene al servizio di stato e sta in `servizio-stato/src/main/resources/`: l'HTML in
`pagina-stato/`, CSS, JavaScript e favicon in `static/`. PICUS non la ospita: la pagina di accesso la collega con
«Stato dei servizi» (`urlStatoServizi` nel modello sostituisce il percorso predefinito `/stato/`, che il reverse proxy
instrada al servizio).
Nella demo la pagina è pubblicata alla radice di `https://status.strawberrypenguin.it/`: Caddy la inoltra
al servizio, che al suo interno serve ancora `/stato/`, e reindirizza i vecchi indirizzi sotto `/stato/`.

## Pubblicazione indipendente

Per pubblicare la pagina su un host statico, copiare i file da `servizio-stato/src/main/resources/`
nella directory `stato/` dell'host e aggiungere il file dei dati. `stato.js` importa `andamento.js` (barre dei 90
giorni) e `vista.js` (costruttori comuni, usati anche dalla pagina di gestione): vanno copiati tutti.

| Sorgente | Destinazione |
| --- | --- |
| `pagina-stato/index.html` | `stato/index.html` |
| `static/stato/picus.svg` | `stato/picus.svg` |
| `static/stato/stato.css` | `stato/stato.css` |
| `static/stato/stato.js` | `stato/stato.js` |
| `static/stato/andamento.js` | `stato/andamento.js` |
| `static/stato/vista.js` | `stato/vista.js` |
| il file dei dati | `stato/stato.json` |

L'attributo `data-sorgente` del `<body>` indica dove leggere i dati. Il valore predefinito è `stato.json`
nella stessa directory. Per il collegamento «Accedi a PICUS», impostare l'indirizzo di accesso sia in
`data-accesso` sia nell'`href` del link, così funziona anche con JavaScript disattivato.
La pagina usa i caratteri del dispositivo e adatta i colori PICUS al tema chiaro o scuro.

La pagina rilegge i dati ogni minuto mentre è visibile. Se il file non
risponde, lo dice e, se li aveva, lascia visibili gli ultimi dati ricevuti.

## Servizio di stato

`servizio-stato/` è un'applicazione Spring Boot separata da PICUS, con processo, immagine e configurazione propri
(#298). Contiene la pagina e la serve da solo, senza file di PICUS: nel pacchetto l'HTML non è una risorsa statica, esce solo
dal controller che inserisce il link di accesso configurato. Serve anche i dati pubblici:

| Percorso | Contenuto |
| --- | --- |
| `/stato/index.html` | la pagina, con `stato.css` e `stato.js`, che importa `andamento.js` e `vista.js` |
| `/stato/stato.json` | i dati pubblici, in sola lettura, leggibili anche da altri host (CORS) |
| `/actuator/health` | solo lo stato di salute del servizio, per l'healthcheck di Docker |

Le richieste `HEAD` agli stessi percorsi sono ammesse (servono ai monitor di disponibilità) e un file che non esiste
risponde 404. Ogni altra richiesta e ogni scrittura sono negate. Il servizio non usa sessioni né cookie e non crea
utenti: nel log non compare nessuna password.

I servizi monitorati stanno in `stato.componenti` di `servizio-stato/src/main/resources/application.yml`: ogni voce
ha `id`, `nome`, `url-health` (interno, mai pubblicato) ed `essenziale`. Il monitor interroga gli endpoint dalla sua rete e aggiorna la fotografia pubblica alla fine di ciascun ciclo.
Attende un minuto prima del ciclo successivo. I servizi che condividono un endpoint usano lo stesso campione.

- Per HTTP, una risposta 2xx indica disponibilità. Il codice 429 e le risposte positive che impiegano almeno
  due secondi indicano degradazione. Gli altri codici e gli errori di connessione indicano indisponibilità.
- Per Postfix, il monitor legge il saluto SMTP 220 completo, invia `QUIT` e attende la risposta 221.
  Questo scambio verifica la disponibilità SMTP in ingresso senza inviare messaggi.
- Il timeout di connessione e di risposta è di quattro secondi. Il guasto di un componente essenziale produce
  un’interruzione, quello di un servizio accessorio un guasto parziale. Un rallentamento produce degradazione.
  Prima della prima rilevazione i servizi sono sconosciuti.

La pagina mostra il riepilogo globale, un filtro sui servizi e sugli eventi e 90 giorni di disponibilità.
La finestra comprende oggi e gli 89 giorni precedenti secondo il calendario italiano.
Il riepilogo e lo stato corrente del servizio riflettono subito ogni rilevazione. Per ogni giorno civile in
`Europe/Rome` lo storico conserva il peggior **stato confermato**. Un campione operativo vale subito.
Un guasto o rallentamento entra nello storico al terzo campione consecutivo di disservizio per lo stesso
servizio. Il badge accanto al servizio mostra la rilevazione corrente. L'incidente confermato parte
dall'ora del primo campione della sequenza. Un campione operativo o un riavvio
azzera il conteggio. I giorni senza uno stato confermato
sono tratteggiati. Un clic o un tocco su una barra apre la scheda del giorno
con lo stato del servizio e gli eventuali incidenti o manutenzioni. La durata degli incidenti indica il tempo
ricaduto in quel giorno italiano. La barra è ambra per i disservizi brevi o minori e rossa da 15 minuti
complessivi di incidenti rilevanti o critici nella giornata. Gli intervalli sovrapposti contano una volta.
I fermi per i quali si conosce solo il giorno appaiono in ambra. Le manutenzioni compaiono anche se nessun
campione cade durante la finestra. Con la tastiera si entra nella riga con Tab, si sceglie la data con le
frecce e si apre la scheda con Invio o Spazio. Esc la chiude. Su schermi piccoli e dispositivi touch la scheda
offre anche i pulsanti «Giorno precedente» e «Giorno successivo». Gli eventi conclusi sono raggruppati per giorno.

Il monitor apre un incidente al primo campione di disservizio confermato e lo chiude alla successiva rilevazione
operativa. Registra questi episodi in `giorni.json.incidenti.json`, accanto allo storico giornaliero. La pagina li
mostra insieme agli incidenti pubblicati dal team, ordinati dal più recente. Il nuovo registro delle manutenzioni
legge il `manutenzioni.json` già presente sul VPS. Il team pubblica le nuove finestre con le operazioni descritte
in «Gestione delle manutenzioni».


### Avvio

Con `python scripts/demo_coordinamento.py` il monitor parte automaticamente sia in demo sia in esercizio.
Il launcher controlla la porta 8090, attende la prima rilevazione del monitor e stampa
<http://localhost:8090/stato/>. Il file [docker-compose.stato-locale.yml](../../docker-compose.stato-locale.yml)
collega il login e la pagina di stato sulle rispettive porte e rispetta eventuali indirizzi configurati
con `PICUS_STATO_URL` e `STATO_URL_ACCESSO`.

Il servizio ha un file Compose proprio, `docker-compose.stato.yml`, che non richiede il database né le altre
variabili di PICUS. Dalla radice del repository:

```bash
# Su un host che ospita solo la pagina di stato
docker compose -f docker-compose.stato.yml up -d --build

# Sullo stesso host di PICUS: si aggiunge al file principale e raggiunge picus-webapp sulla rete di Compose
docker compose -f docker-compose.yml -f docker-compose.stato.yml up -d --build
```

Il monitor parte anche da solo. I valori nella tabella si riferiscono a Compose.
Se avvii direttamente il JAR di Stato, la sonda di Rendicontazione usa di
default lo stesso `/actuator/health` della webapp. Imposta
`STATO_RENDICONTAZIONE_URL` sull’endpoint `/actuator/rendicontazione` della
webapp per distinguere un guasto del percorso remoto da un fermo generale.

La sonda di RizzoPII ha un indirizzo predefinito anche quando il profilo
`oscuramento` è spento. Se il servizio è irraggiungibile, la pagina può
segnalare un disservizio parziale. La sonda SMTP si attiva con la configurazione
della posta.

Nella composizione integrata con il profilo `oscuramento`, raggiunge
PICUS sulla rete predefinita e il controllo `/health` di RizzoPII sulla rete interna `oscuramento`.
L'Oscuratore rimane collegato esclusivamente alla rete interna, senza porte pubblicate.
Il servizio ascolta su `127.0.0.1:8090`, e il reverse proxy lo pubblica su un indirizzo proprio. Compose passa al
servizio le variabili che trova nell'ambiente o nel file `.env`. Una variabile vuota vale quanto una variabile assente:
si usa il predefinito.

| Variabile | Significato | Predefinito |
| --- | --- | --- |
| `STATO_URL_ACCESSO` | dove porta il link «Accedi a PICUS» della pagina | `/login` |
| `STATO_VALIDITA` | oltre questo tempo i dati sono considerati scaduti | `PT5M` |
| `STATO_PICUS_URL`, `STATO_RENDICONTAZIONE_URL`, `STATO_OSCURATORE_URL` | indirizzi interni delle sonde | `/actuator/health` e `/actuator/rendicontazione` sulla webapp, `/health` su RizzoPII |
| `STATO_POSTA_URL` | destinazione SMTP vista dal monitor, nella forma `smtp://host:porta` | vuoto, la posta è esclusa dal monitoraggio e dal riepilogo (lo storico già raccolto resta, vedi sotto) |
| `STATO_GESTIONE_TOKEN` | token del team per gestire incidenti e manutenzioni (almeno 32 caratteri); vuoto disattiva la gestione | assente |
| `STATO_FORWARD_HEADERS` | `native` legge l'indirizzo del client da `X-Forwarded-For` del reverse proxy, `none` lo ignora | `native` con Compose, `none` altrove |
| `STATO_ARCHIVIO_INCIDENTI` | percorso scrivibile del file degli incidenti | `incidenti.json` accanto allo storico giornaliero |
| `STATO_ARCHIVIO_MANUTENZIONI` | percorso scrivibile del file delle manutenzioni | `manutenzioni.json` accanto allo storico giornaliero |
| `STATO_ARCHIVIO` | percorso scrivibile dello storico giornaliero | `/var/lib/picus-stato/giorni.json` nel volume Compose `storico-stato`, `~/.picus/stato/giorni.json` con il JAR |

Togliere un componente dalla configurazione, per esempio lasciando vuoto `STATO_POSTA_URL`, lo toglie dalla pagina
ma non cancella il suo storico: giorni e disservizi restano nei file e scadono con la finestra di 90 giorni, quindi
rimettendo il componente lo storico riappare intatto.

Per monitorare la posta, impostare `STATO_POSTA_URL` nel `.env` a una destinazione raggiungibile da
`picus-stato`. Con `docker-compose.mailpit.yml` nello stesso progetto si può usare `smtp://mailpit:1025`.
Se Postfix gira sull’host Linux del VPS, aggiungere `extra_hosts: ["host.docker.internal:host-gateway"]`
a `picus-stato` in un override Compose e usare `smtp://host.docker.internal:25`. Postfix deve ascoltare
su un indirizzo raggiungibile dal container. Se gira in un altro progetto Compose, collegare anche il monitor
alla rete di Postfix, dichiarandola `external: true` con il suo nome effettivo, e usare il nome DNS di
Postfix su quella rete. Il volume dello storico va associato a una sola istanza scrivente e conservato
durante le ricreazioni del contenitore. Il servizio lo garantisce con il file `.lock` nella cartella dello storico:
una seconda istanza sulla stessa cartella non parte e lo spiega nel log. Ogni archivio si scrive in un file
temporaneo forzato su disco e poi sostituito in un solo passo, quindi un'interruzione, anche di corrente, lascia
la versione precedente o quella nuova.

Se il file dello storico è illeggibile, il monitor registra un avviso e pubblica i nuovi campioni in memoria.
Al primo salvataggio conserva l'originale nello stesso volume con suffisso `.illeggibile-<UUID>` e crea
un nuovo archivio. Se non riesce a conservare l'originale, ritenta al ciclo successivo.

### Copia e ripristino dello storico e degli incidenti

Il database PostgreSQL di PICUS e il volume `storico-stato` hanno contenuti
diversi. Quando si prepara un punto di ripristino della demo, registrare
release e orario di ciascuna copia. Per le pratiche seguire il
[runbook PostgreSQL del VPS](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/ops/demo-vps/docs/deploy-demo/README.md#backup-postgresql).
Per il servizio Stato procedere così:

1. Individuare il volume collegato a `/var/lib/picus-stato` nell’istanza in esercizio e i percorsi effettivi di `STATO_ARCHIVIO`, `STATO_ARCHIVIO_INCIDENTI` e `STATO_ARCHIVIO_MANUTENZIONI`. Conservare gli identificativi di un incidente e di un giorno già presenti per il confronto.
2. Sospendere la sola istanza scrivente di Stato o acquisire uno snapshot coerente del suo volume. Copiare insieme lo storico, gli episodi automatici, gli incidenti e le manutenzioni presenti su un supporto distinto. Registrare quali archivi erano presenti e la loro impronta SHA-256. Riavviare il monitor dopo la copia.
3. In un ambiente isolato, predisporre un volume vuoto e ricaricare i file agli stessi percorsi. Verificare le impronte e i permessi di lettura e scrittura del servizio prima di avviare una sola istanza della release registrata.
4. Leggere `/stato/stato.json` e confrontare giorni, stati confermati e incidenti con i dati acquisiti. Controllare che la pagina si apra e che, con il nuovo campione, la rilevazione torni corrente. In collaudo si può aggiornare un incidente sintetico per verificare anche la scrittura dopo il ripristino.

**Prova locale del 7 dicembre 2026.** Il servizio è stato compilato dalla
[baseline della prova](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/f97c624da9c50d6e9b0407c3e548533b11657f32).
Tre componenti hanno registrato un giorno operativo tramite sonde HTTP
sintetiche su loopback. È stato aperto un incidente con un aggiornamento.
A processo fermo, entrambi gli archivi sono stati copiati in una directory di
backup e poi in una directory vuota. Le impronte SHA-256 coincidevano per
origine, copia e destinazione. Al riavvio, con le sonde irraggiungibili,
`/stato/stato.json` mostrava ancora lo storico dei tre componenti e lo stesso
incidente con il suo aggiornamento. La risoluzione dell’incidente ripristinato
ha restituito HTTP 200 e il nuovo stato era leggibile dalla pagina dati.

### Collegamenti tra PICUS e la pagina

Con un reverse proxy sullo stesso host bastano i percorsi relativi predefiniti. Il proxy inoltra `/stato/`
verso `127.0.0.1:8090` e tutto il resto verso PICUS. Se usi Compose direttamente, senza proxy e senza launcher,
scrivi i due indirizzi per esteso nel file `.env`. Per esempio, con PICUS sulla porta 8080 e il monitor sulla 8090
puoi usare le due righe già presenti come commenti in `.env.example`.

```bash
PICUS_STATO_URL=http://127.0.0.1:8090/stato/
STATO_URL_ACCESSO=http://127.0.0.1:8080/login
```

Poi si avviano insieme, come in «Avvio»: `docker compose -f docker-compose.yml -f docker-compose.stato.yml up -d --build`.

- **Dalla pagina a PICUS.** Con la pagina sullo stesso host di PICUS (il reverse proxy instrada `/login` a PICUS)
  basta il predefinito `/login`. Con la pagina su un host autonomo si imposta `STATO_URL_ACCESSO` all'indirizzo
  pubblico completo, per esempio `https://picus.example.org/login`: il servizio lo scrive nel link della pagina al
  momento di servirla.
- **Da PICUS alla pagina.** La pagina di accesso mostra «Stato dei servizi». Si imposta `PICUS_STATO_URL`
  (`picus.stato-servizi.url`) all'indirizzo pubblico del servizio, per esempio `https://stato.example.org/stato/`; se è
  vuoto, o se non è un indirizzo http o https valido (nel log compare un avviso e PICUS parte comunque), il link porta a
  `/stato/` dello stesso host, che il reverse proxy instrada al servizio.
- **Stato sul collegamento.** La pagina di accesso legge `stato.json` accanto alla pagina collegata, senza cookie e
  con un'attesa massima di 5 secondi, e mostra lo stato complessivo con un pallino: «Servizi attivi»,
  «Servizi rallentati», «Manutenzione in corso», «Disservizio parziale» o «Servizi non disponibili». Con la
  rilevazione scaduta, oltre `validoFinoA` o se la lettura non riesce, il collegamento resta neutro, «Stato dei
  servizi». Uno stato mostrato vale fino a `validoFinoA`: a quel punto il collegamento torna neutro e la pagina
  rilegge `stato.json`, non prima di 30 secondi dalla lettura precedente. Con la pagina su un altro host PICUS
  aggiunge la sua origine a `connect-src` nella Content Security Policy; la lettura passa grazie al CORS di
  `stato.json`.

## Gestione degli incidenti

Gli incidenti non sono rilevati dalle sonde: li scrive il team, con tre operazioni del servizio. Il servizio non ha
utenti né sessioni e non dipende da PICUS, così si può pubblicare un incidente anche quando PICUS è fermo.
La pagina pubblica resta in sola lettura.

**Autorizzazione.** Le operazioni richiedono il token del team, valore di `STATO_GESTIONE_TOKEN`:
`Authorization: Bearer <token>`. Il token è unico per il team, di almeno 32 caratteri casuali
(`openssl rand -hex 32`), e si imposta solo come variabile d'ambiente, fuori dal repository. Il servizio lo confronta in tempo costante
e non lo scrive mai nei log. Senza token, con un token sbagliato o con la gestione disattivata la risposta è `401` e
nulla cambia; ogni rifiuto lascia nel log una riga `WARN` con metodo, percorso e indirizzo del client, mai il token.
Dietro il reverse proxy l'indirizzo arriva da `X-Forwarded-For` (`STATO_FORWARD_HEADERS=native`), che il proxy deve
sovrascrivere.
Poiché il token è condiviso, il servizio non sa quale persona abbia scritto: nei log restano solo
l'identificativo e il tipo di operazione, e i dati pubblici non contengono nomi.

**Rotazione del token.** Quando una persona lascia il team o il token potrebbe essere trapelato: generare un nuovo
valore, aggiornare `STATO_GESTIONE_TOKEN` nel `.env`, ricreare il servizio (`docker compose -f docker-compose.stato.yml
up -d`) e comunicare il nuovo token solo a chi gestisce la pagina. Il vecchio smette di valere al riavvio.

Il servizio ascolta su `127.0.0.1:8090` (vedi `docker-compose.stato.yml`): per scrivere da un altro host il reverse
proxy deve esporre `/gestione/` solo su HTTPS e con un limite di richieste per indirizzo (per esempio poche richieste
al minuto), perché il servizio non limita i tentativi. Il Caddyfile della demo (`scripts/demo/vps/Caddyfile` sul
branch `ops/demo-vps`) oggi non lo espone: sul VPS si usa `127.0.0.1:8090`, per esempio con un tunnel SSH.

| Operazione | Richiesta | Corpo JSON | Esito |
| --- | --- | --- | --- |
| Elencare quelli in corso | `GET /gestione/incidenti` | nessuno | `200` e gli incidenti del team ancora aperti |
| Aprire | `POST /gestione/incidenti` | `titolo`, `impatto` (`MINORE`, `RILEVANTE`, `CRITICO`), `componenti` (id dei servizi) | `201` e l'incidente |
| Aggiornare | `POST /gestione/incidenti/{id}/aggiornamenti` | `testo` | `200` e l'incidente |
| Risolvere | `POST /gestione/incidenti/{id}/risoluzione` | `testo` facoltativo, ultimo messaggio | `200` e l'incidente |

```bash
curl -X POST http://127.0.0.1:8090/gestione/incidenti -H "Authorization: Bearer $STATO_GESTIONE_TOKEN" -H "Content-Type: application/json" -d '{"titolo": "Accesso lento", "impatto": "MINORE", "componenti": ["picus"]}'
```

La risposta è l'incidente nella stessa forma di `incidenti[]` in `stato.json`, con l'`id` da usare per aggiornarlo e risolverlo.

| Codice | Significato |
| --- | --- |
| `400` | dati non validi: titolo vuoto o oltre 120 caratteri, testo oltre 1000, impatto sconosciuto, nessun servizio o servizio non monitorato |
| `401` | token mancante o errato, o gestione disattivata |
| `404` | incidente inesistente |
| `409` | incidente già risolto o con il massimo di 100 aggiornamenti |
| `503` | archivio degli incidenti non leggibile: nessuna scrittura finché non è recuperato |
| `500` | salvataggio non riuscito: l'incidente non è stato pubblicato |

I testi sono una riga, senza caratteri di controllo: pubblicano solo descrizioni sintetiche dell'impatto, mai log, indirizzi interni o dati delle pratiche.
L'incidente compare in `stato.json` appena è salvato; i browser possono vederlo fino a 15 secondi dopo per la cache.
Gli incidenti stanno in `incidenti.json`, nello stesso volume dello storico. Quelli risolti prima dell'inizio della finestra di 90 giorni civili della pagina si eliminano al salvataggio successivo.
Se il file degli incidenti non è leggibile il servizio resta attivo: pagina, rilevazioni e storico continuano a funzionare,
la pagina non mostra incidenti e ogni scrittura riceve `503`; `stato.json` riporta `incidentiDisponibili: false`. Il file originale non viene toccato, perché ripartire da un file
vuoto cancellerebbe gli incidenti al primo salvataggio. Il servizio registra un avviso con il percorso e riprova a leggerlo
ogni minuto: appena il file è valido (ripristinato da una copia o corretto) la gestione riprende da sola.
`STATO_ARCHIVIO`, `STATO_ARCHIVIO_INCIDENTI` e `STATO_ARCHIVIO_MANUTENZIONI` devono indicare file diversi, anche per i file temporanei `.tmp`: altrimenti il servizio
non parte e segnala la configurazione errata.

### Messa in esercizio della gestione

Finché `STATO_GESTIONE_TOKEN` è vuoto la gestione è disattivata. Per attivarla sul VPS:

1. **Genera il token** sul VPS con `openssl rand -hex 32`: sono 64 caratteri esadecimali, cioè 256 bit casuali. Da PowerShell 7 si ottiene lo stesso con
   `[Convert]::ToHexString([Security.Cryptography.RandomNumberGenerator]::GetBytes(32))`. Non si sceglie a mano e non si riusa
   la password di un altro servizio.
2. **Conservalo** nel gestore dei segreti del team e condividilo solo con chi può pubblicare. Non va nel repository, nelle issue,
   nelle chat né nei log.
3. **Impostalo** nel file `.env` del VPS come `STATO_GESTIONE_TOKEN=<valore>`, leggibile solo dall'utente che avvia Compose
   (`chmod 600 .env`), e ricrea il servizio con `docker compose -f docker-compose.stato.yml up -d`: la variabile si legge all'avvio.
4. **Esponi `/gestione/`** dal reverse proxy solo su HTTPS: il token viaggia in un'intestazione e su HTTP in chiaro
   chiunque sulla rete potrebbe leggerlo. Il resto del servizio non cambia.
5. **Verifica senza pubblicare nulla.** Invia a `/gestione/incidenti` un corpo vuoto `{}`. Senza credenziali la risposta deve essere `401`;
   con il token deve essere `400`: il servizio ha riconosciuto il token e rifiuta i dati incompleti, quindi non crea alcun incidente.
   Il comando gira sul client (per esempio sul VPS stesso) e la variabile `STATO_GESTIONE_TOKEN` deve essere disponibile nella sua
   shell: il `.env` di Compose lo legge soltanto il servizio.

   ```bash
   curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Content-Type: application/json' -d '{}' http://127.0.0.1:8090/gestione/incidenti; echo
   curl -s -o /dev/null -w '%{http_code}' -X POST -H "Authorization: Bearer $STATO_GESTIONE_TOKEN" -H 'Content-Type: application/json' -d '{}' http://127.0.0.1:8090/gestione/incidenti; echo
   ```

   La prova completa (apertura `201`, aggiornamento e risoluzione) si fa su un'istanza di collaudo con un volume separato. Sul servizio
   reale un incidente resta nello storico per 90 giorni anche se è risolto subito, quindi non va usato per provare.

**Rotazione.** Si cambia il token quando qualcuno lascia il team o quando il valore è stato esposto: si genera un valore nuovo, si
aggiorna `.env` e si ricrea il servizio. Il vecchio smette di funzionare subito. Con un token condiviso i membri del team
vanno avvisati del nuovo valore.

## Gestione delle manutenzioni

Le manutenzioni programmate si gestiscono come gli incidenti: stesso token, stesso servizio indipendente da PICUS, stessa
sola lettura per il pubblico. Le operazioni sono quattro e rispondono con la manutenzione nella stessa forma di
`manutenzioni[]` in `stato.json`.

| Operazione | Richiesta | Corpo JSON | Esito |
| --- | --- | --- | --- |
| Pubblicare | `POST /gestione/manutenzioni` | `titolo`, `motivo`, `componenti`, `inizio`, `fine` | `201` e la manutenzione |
| Modificare | `PUT /gestione/manutenzioni/{id}` | gli stessi campi e, facoltativo, `precedente` | `200` e la manutenzione |
| Aggiornare | `POST /gestione/manutenzioni/{id}/aggiornamenti` | `testo` | `200` e la manutenzione |
| Registrare la riapertura | `POST /gestione/manutenzioni/{id}/ripristino` | assente | `200` e la manutenzione |
| Chiudere | `POST /gestione/manutenzioni/{id}/chiusura` | `testo` facoltativo, ultimo messaggio | `200` e la manutenzione |

```bash
curl -X POST http://127.0.0.1:8090/gestione/manutenzioni -H "Authorization: Bearer $STATO_GESTIONE_TOKEN" -H "Content-Type: application/json" -d '{"titolo": "Aggiornamento del database", "motivo": "Nuova versione", "componenti": ["picus"], "inizio": "2026-12-07T21:00:00+01:00", "fine": "2026-12-07T22:00:00+01:00"}'
```

**Date.** `inizio` e `fine` sono istanti ISO 8601 con l'offset (`+01:00` oppure `Z`): una data senza offset è rifiutata con `400`. La
finestra è comunicata nel fuso `Europe/Rome`, indicato nel campo `fusoOrario`.

**Stato.** Lo stato non si imposta: il servizio lo ricava dall'ora a ogni lettura. È `PROGRAMMATA` prima dell'inizio, `IN_CORSO`
fra inizio e fine, `CONCLUSA` dopo la fine. Una manutenzione inizia e finisce all'ora prevista anche se nessuno scrive.

**Servizi in manutenzione.** Durante l'intervento i servizi interessati risultano `IN_MANUTENZIONE`, anche se la
sonda li vede fermi: il fermo previsto non è un guasto e nello storico dei 90 giorni compare come manutenzione. Il riepilogo
diventa `MANUTENZIONE` se non c'è nulla di peggio. Un guasto di un servizio non interessato continua a contare come prima.
La riapertura registra `ripristinataIl` e fissa la fine cinque minuti dopo. La scheda continua a mostrare
«In manutenzione» fino alla fine, con un'unica finestra dall'inizio alla scadenza. Dalla riapertura i singoli servizi
riflettono le sonde e le barre usano la fine effettiva dell'intervento. Il riepilogo mostra la manutenzione informativa
quando i servizi risultano operativi e non ci sono incidenti aperti. Ripetere la richiesta per lo stesso ID conserva
gli orari originali.

**Regole.**

- La pubblicazione richiede una fine successiva all'inizio, una durata massima di 7 giorni e un inizio non nel passato, con una
  tolleranza di 5 minuti per annunciare un intervento che sta partendo. Altrimenti `400`.
- Prima dell'inizio si può cambiare tutto con `PUT`: titolo, motivo, servizi e finestra.
- Durante la manutenzione con `PUT` si può cambiare solo la fine, per allungare o accorciare, che deve essere successiva a questo
  momento. Cambiare altro dà `409`.
- Dopo la fine non si modifica più nulla (`409`): lo storico resta così com'è. Si può solo leggere.
- `precedente` contiene titolo, motivo, servizi, inizio e fine come li ha letti chi modifica. Se la manutenzione è
  cambiata nel frattempo il `PUT` riceve `409` e non sovrascrive la modifica dell'altro; la pagina di gestione lo invia
  sempre e, al `409`, rilegge i dati. Senza `precedente` la modifica vale come prima.
- La chiusura imposta la fine a «adesso». Chiudere una manutenzione non ancora iniziata equivale ad annullarla: diventa subito
  conclusa, senza durata, e resta nello storico.
- Come per gli incidenti: titolo fino a 120 caratteri, motivo fino a 500, messaggi fino a 1000 su una riga, al massimo 100 messaggi,
  solo servizi monitorati (`400`), manutenzione inesistente `404`, archivio non leggibile `503`.

Le manutenzioni stanno in `manutenzioni.json`, nello stesso volume dello storico. Quelle concluse prima dell'inizio della finestra di
90 giorni civili si eliminano al salvataggio successivo. Con l'archivio illeggibile il servizio resta attivo, il file non viene toccato, le scritture ricevono `503`,
`manutenzioniDisponibili` vale `false` e la gestione riprende da sola appena il file è valido, come per gli incidenti.

## Pagina di gestione del team (#435)

Il team può usare una pagina al posto dei comandi `curl`: `/gestione/` sul servizio di stato (per esempio
`http://127.0.0.1:8090/gestione/` da un tunnel SSH). Ha lo stesso stile della pagina pubblica. La pagina in sé non
contiene dati e si apre senza token; ogni operazione invia la chiave del team (`STATO_GESTIONE_TOKEN`) alle API di
gestione, e senza chiave valida risponde `401`. La chiave resta nella scheda del browser (`sessionStorage`) e sparisce
chiudendola.

Dalla pagina si può aprire un incidente, aggiungere aggiornamenti o commenti sul malfunzionamento, risolverlo con un
messaggio finale facoltativo, e pubblicare, modificare, aggiornare e chiudere una manutenzione. Gli orari si inseriscono
in ora italiana e la pagina aggiunge l'offset richiesto dall'API. Gli incidenti in corso vengono da `GET /gestione/incidenti`, e comprendono solo quelli del team: i disservizi
rilevati dalle sonde si chiudono da soli e non hanno comandi. Le manutenzioni programmate o in corso sono lette da `stato.json`; lo storico resta nella pagina pubblica. Il Caddyfile della
demo non espone `/gestione/`: come per le API, serve un tunnel o un reverse proxy solo su HTTPS.

## Dati pubblici (`stato.json`)

Solo informazioni sintetiche: niente log, dettagli interni o dati delle
pratiche. Le date sono istanti ISO 8601; stati, soglie e scadenze li decide
chi produce il file.

```json
{
  "riepilogo": "OPERATIVO",
  "ultimaRilevazione": "2026-12-05T08:00:00Z",
  "validoFinoA": "2026-12-05T08:10:00Z",
  "componenti": [
    { "id": "picus", "nome": "PICUS", "stato": "OPERATIVO", "rilevatoIl": "2026-12-05T08:00:00Z", "giorni": { "2026-12-05": "OPERATIVO" } }
  ],
  "incidenti": [
    {
      "id": "inc-1", "titolo": "Accesso lento", "impatto": "MINORE", "componenti": ["picus"],
      "iniziatoIl": "2026-12-04T09:00:00Z", "risoltoIl": null,
      "aggiornamenti": [{ "pubblicatoIl": "2026-12-04T09:05:00Z", "testo": "Stiamo verificando." }]
    }
  ],
  "incidentiDisponibili": true,
  "manutenzioni": [
    {
      "id": "man-1", "titolo": "Aggiornamento del database", "motivo": "Nuova versione",
      "componenti": ["picus"], "inizio": "2026-12-06T21:00:00Z", "fine": "2026-12-06T22:00:00Z",
      "fusoOrario": "Europe/Rome", "stato": "PROGRAMMATA", "aggiornamenti": []
    }
  ],
  "manutenzioniDisponibili": true
}
```

| Campo | Valori |
| --- | --- |
| `riepilogo` | `OPERATIVO`, `DEGRADATO`, `GUASTO_PARZIALE`, `INTERRUZIONE`, `MANUTENZIONE`, `RILEVAZIONE_SCADUTA` |
| `ultimaRilevazione` | Istante dell'ultimo ciclo di rilevazione. La chiave è presente con valore `null` prima del primo ciclo completato. |
| `validoFinoA` | Istante fino al quale vale la rilevazione. La chiave è presente con valore `null` prima del primo ciclo completato. |
| `componenti[].id`, `componenti[].nome` | Identificativo stabile e nome mostrato nella pagina. Il componente `oscuratore` ha il nome pubblico «Oscuramento dati personali», che identifica la funzione anche se cambia il modello utilizzato. |
| `componenti[].stato` | `OPERATIVO`, `DEGRADATO`, `NON_DISPONIBILE`, `IN_MANUTENZIONE`, `SCONOSCIUTO` |
| `componenti[].rilevatoIl` | Istante della rilevazione del singolo componente. La chiave è presente con valore `null` prima della prima rilevazione. |
| `componenti[].giorni` | mappa facoltativa da data italiana `YYYY-MM-DD` a stato confermato. Se il produttore omette la mappa, la pagina usa il singolo campione datato disponibile. |
| `incidentiDisponibili` | `true` se l'archivio degli incidenti è leggibile: `incidenti` vuoto vuol dire allora «nessun incidente». `false` se non lo è: `incidenti` è vuoto perché **sconosciuto**, e la pagina deve dire «Dati sugli incidenti temporaneamente non disponibili» invece di «Nessun incidente in corso». Torna `true` appena l'archivio è di nuovo valido. Se il campo manca (file di versioni precedenti) vale `true`. |
| `incidenti[].impatto` | `MINORE`, `RILEVANTE`, `CRITICO`; un incidente con `risoltoIl` passa nello storico |
| `manutenzioniDisponibili` | come `incidentiDisponibili`, per l'archivio delle manutenzioni: `false` vuol dire che `manutenzioni` è vuoto perché **sconosciuto**. Se manca vale `true`. |
| `manutenzioni[].stato` | `PROGRAMMATA`, `IN_CORSO`, `CONCLUSA`, calcolato dal servizio dalla finestra; le concluse passano nello storico |
| `manutenzioni[].ripristinataIl` | istante facoltativo della riapertura, da cui la finestra residua è informativa |

Oltre `validoFinoA` la pagina tratta la rilevazione come scaduta, anche se il
file non viene più aggiornato.
