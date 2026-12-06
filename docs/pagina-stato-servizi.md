# Pagina pubblica sullo stato dei servizi

La pagina appartiene al servizio di stato e sta in `servizio-stato/src/main/resources/`: l'HTML in
`pagina-stato/`, CSS, JavaScript e favicon in `static/`. PICUS non la ospita: la pagina di accesso la collega con
«Stato servizi» (`urlStatoServizi` nel modello sostituisce il percorso predefinito `/stato/`, che il reverse proxy
instrada al servizio).

## Pubblicazione indipendente

Per pubblicare la pagina su un host statico, copiare i file da `servizio-stato/src/main/resources/`
nella directory `stato/` dell'host e aggiungere il file dei dati.

| Sorgente | Destinazione |
| --- | --- |
| `pagina-stato/index.html` | `stato/index.html` |
| `static/stato/picus.svg` | `stato/picus.svg` |
| `static/stato/stato.css` | `stato/stato.css` |
| `static/stato/stato.js` | `stato/stato.js` |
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
| `/stato/index.html` | la pagina, con `stato.css` e `stato.js` |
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
Rallentamenti e guasti contano nella stessa sequenza per ciascun servizio. Dal terzo campione consecutivo
di disservizio, ogni lettura entra nello storico con la propria gravità. Un campione operativo o un riavvio
azzera il conteggio. I giorni senza uno stato confermato
sono tratteggiati. Un clic o un tocco su una barra apre la scheda del giorno
con lo stato del servizio e gli eventuali incidenti o manutenzioni. La durata degli incidenti indica il tempo
ricaduto in quel giorno italiano. Con la tastiera si entra nella riga con Tab, si sceglie la data con le
frecce e si apre la scheda con Invio o Spazio. Esc la chiude. Su schermi piccoli e dispositivi touch la scheda
offre anche i pulsanti «Giorno precedente» e «Giorno successivo». Gli eventi conclusi sono raggruppati per giorno.

Il monitor apre un incidente al primo campione di disservizio confermato e lo chiude alla successiva rilevazione
operativa. Registra gli incidenti in `giorni.json.incidenti.json`, accanto allo storico giornaliero. Le finestre
programmate si importano da `manutenzioni.json`, nello stesso volume. Il formato è un array di oggetti con
`id`, `titolo`, `motivo`, `componenti`, `inizio` e `fine`. Il servizio rilegge il calendario a ogni ciclo
e calcola lo stato di ciascuna finestra.

### Avvio

Il servizio ha un file Compose proprio, `docker-compose.stato.yml`, che non richiede il database né le altre
variabili di PICUS. Dalla radice del repository:

```bash
# Su un host che ospita solo la pagina di stato
docker compose -f docker-compose.stato.yml up -d --build

# Sullo stesso host di PICUS: si aggiunge al file principale e raggiunge picus-webapp sulla rete di Compose
docker compose -f docker-compose.yml -f docker-compose.stato.yml up -d --build
```

Il monitor parte anche da solo. Nella composizione integrata con il profilo `oscuramento`, raggiunge
PICUS sulla rete predefinita e il controllo `/health` di RizzoPII sulla rete interna `oscuramento`.
L'Oscuratore rimane collegato esclusivamente alla rete interna, senza porte pubblicate.
Il servizio ascolta su `127.0.0.1:8090`, e il reverse proxy lo pubblica su un indirizzo proprio. Compose passa al
servizio le variabili che trova nell'ambiente o nel file `.env`. Una variabile vuota vale quanto una variabile assente:
si usa il predefinito.

| Variabile | Significato | Predefinito |
| --- | --- | --- |
| `STATO_URL_ACCESSO` | dove porta il link «Accedi a PICUS» della pagina | `/login` |
| `STATO_VALIDITA` | oltre questo tempo i dati sono considerati scaduti | `PT5M` |
| `STATO_PICUS_URL`, `STATO_RENDICONTAZIONE_URL`, `STATO_OSCURATORE_URL` | indirizzi interni di health dei servizi | health di PICUS e dell'oscuratore (RizzoPII) sulla rete Compose |
| `STATO_POSTA_URL` | destinazione SMTP vista dal monitor, nella forma `smtp://host:porta` | vuoto, la posta è esclusa dal monitoraggio e dal riepilogo |
| `STATO_ARCHIVIO` | percorso scrivibile dello storico giornaliero | `/var/lib/picus-stato/giorni.json` nel volume Compose `storico-stato`, `~/.picus/stato/giorni.json` con il JAR |

Per monitorare la posta, impostare `STATO_POSTA_URL` nel `.env` a una destinazione raggiungibile da
`picus-stato`. Con `docker-compose.mailpit.yml` nello stesso progetto si può usare `smtp://mailpit:1025`.
Se Postfix gira sull’host Linux del VPS, aggiungere `extra_hosts: ["host.docker.internal:host-gateway"]`
a `picus-stato` in un override Compose e usare `smtp://host.docker.internal:25`. Postfix deve ascoltare
su un indirizzo raggiungibile dal container. Se gira in un altro progetto Compose, collegare anche il monitor
alla rete di Postfix, dichiarandola `external: true` con il suo nome effettivo, e usare il nome DNS di
Postfix su quella rete. Il volume dello storico va associato a una sola istanza scrivente e conservato
durante le ricreazioni del contenitore.

Se il file dello storico è illeggibile, il monitor registra un avviso e pubblica i nuovi campioni in memoria.
Al primo salvataggio conserva l'originale nello stesso volume con suffisso `.illeggibile-<UUID>` e crea
un nuovo archivio. Se non riesce a conservare l'originale, ritenta al ciclo successivo.

### Collegamenti tra PICUS e la pagina

Con un reverse proxy sullo stesso host bastano i predefiniti, che sono percorsi relativi. La regola del proxy è: `/stato/`
verso `127.0.0.1:8090` (il servizio) e tutto il resto verso PICUS. Senza proxy, per esempio in locale con PICUS su
`127.0.0.1:8080` e il servizio su `127.0.0.1:8090`, i due indirizzi vanno scritti per esteso nel file `.env` (sono
già in `.env.example`, commentati):

```bash
PICUS_STATO_URL=http://127.0.0.1:8090/stato/
STATO_URL_ACCESSO=http://127.0.0.1:8080/login
```

Poi si avviano insieme, come in «Avvio»: `docker compose -f docker-compose.yml -f docker-compose.stato.yml up -d --build`.

- **Dalla pagina a PICUS.** Con la pagina sullo stesso host di PICUS (il reverse proxy instrada `/login` a PICUS)
  basta il predefinito `/login`. Con la pagina su un host autonomo si imposta `STATO_URL_ACCESSO` all'indirizzo
  pubblico completo, per esempio `https://picus.example.org/login`: il servizio lo scrive nel link della pagina al
  momento di servirla.
- **Da PICUS alla pagina.** La pagina di accesso mostra «Stato servizi». Si imposta `PICUS_STATO_URL`
  (`picus.stato-servizi.url`) all'indirizzo pubblico del servizio, per esempio `https://stato.example.org/stato/`; se è
  vuoto, o se non è un indirizzo http o https valido (nel log compare un avviso e PICUS parte comunque), il link porta a
  `/stato/` dello stesso host, che il reverse proxy instrada al servizio.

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
  "manutenzioni": [
    {
      "id": "man-1", "titolo": "Aggiornamento del database", "motivo": "Nuova versione",
      "componenti": ["picus"], "inizio": "2026-12-06T21:00:00Z", "fine": "2026-12-06T22:00:00Z",
      "fusoOrario": "Europe/Rome", "stato": "PROGRAMMATA", "aggiornamenti": []
    }
  ]
}
```

| Campo | Valori |
| --- | --- |
| `riepilogo` | `OPERATIVO`, `DEGRADATO`, `GUASTO_PARZIALE`, `INTERRUZIONE`, `MANUTENZIONE`, `RILEVAZIONE_SCADUTA` |
| `componenti[].stato` | `OPERATIVO`, `DEGRADATO`, `NON_DISPONIBILE`, `IN_MANUTENZIONE`, `SCONOSCIUTO` |
| `componenti[].giorni` | mappa facoltativa da data italiana `YYYY-MM-DD` a stato confermato. Se il produttore omette la mappa, la pagina usa il singolo campione datato disponibile. |
| `incidenti[].impatto` | `MINORE`, `RILEVANTE`, `CRITICO`; un incidente con `risoltoIl` passa nello storico |
| `manutenzioni[].stato` | `PROGRAMMATA`, `IN_CORSO`, `CONCLUSA`; le concluse passano nello storico |

Oltre `validoFinoA` la pagina tratta la rilevazione come scaduta, anche se il
file non viene più aggiornato.
