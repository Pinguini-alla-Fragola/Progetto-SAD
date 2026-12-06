# Pagina pubblica sullo stato dei servizi

La pagina appartiene al servizio di stato e sta in `servizio-stato/src/main/resources/`: l'HTML in
`pagina-stato/`, CSS, JavaScript e carattere in `static/`. PICUS non la ospita: la pagina di accesso la collega con
«Stato servizi» (`urlStatoServizi` nel modello sostituisce il percorso predefinito `/stato/`, che il reverse proxy
instrada al servizio).

## Pubblicazione indipendente

Perché resti consultabile con PICUS fermo, la pagina si può pubblicare anche su un altro host statico. Dalla cartella
`servizio-stato/src/main/resources/` si copiano questi file, tutti sotto `stato/` sull'host:

| Sorgente | Destinazione |
| --- | --- |
| `pagina-stato/index.html` | `stato/index.html` |
| `static/stato/stato.css` e `stato.js` | `stato/stato.css` e `stato/stato.js` |
| `static/stato/fonts/` (carattere e licenza) | `stato/fonts/` |
| il file dei dati | `stato/stato.json` |

I riferimenti sono relativi alla cartella `stato/`:

- `data-sorgente` sul `<body>` indica il file dei dati, `stato.json` nella
  stessa cartella se non cambiato;
- `data-accesso` indica la pagina di accesso a PICUS per il collegamento
  nella testata, e lo stesso indirizzo è nell'`href` del collegamento, che vale senza JavaScript: su un host
  statico vanno cambiati tutti e due;
- il carattere dei titoli si legge da `fonts/`: se manca, la pagina usa
  il carattere di sistema.

La pagina rilegge i dati ogni minuto mentre è visibile. Se il file non
risponde, lo dice e, se li aveva, lascia visibili gli ultimi dati ricevuti.

## Servizio di stato

`servizio-stato/` è un'applicazione Spring Boot separata da PICUS, con processo, immagine e configurazione propri
(#298). Contiene la pagina e la serve da solo, senza file di PICUS: nel pacchetto l'HTML non è una risorsa statica, esce solo
dal controller che inserisce il link di accesso configurato. Serve anche i dati pubblici:

| Percorso | Contenuto |
| --- | --- |
| `/stato/index.html` | la pagina, con `stato.css`, `stato.js` e il carattere in `/stato/fonts/` |
| `/stato/stato.json` | i dati pubblici, in sola lettura, leggibili anche da altri host (CORS) |
| `/actuator/health` | solo lo stato di salute del servizio, per l'healthcheck di Docker |

Le richieste `HEAD` agli stessi percorsi sono ammesse (servono ai monitor di disponibilità) e un file che non esiste
risponde 404. Ogni altra richiesta e ogni scrittura sono negate. Il servizio non usa sessioni né cookie e non crea
utenti: nel log non compare nessuna password.

I servizi monitorati stanno in `stato.componenti` di `servizio-stato/src/main/resources/application.yml`: ogni voce
ha `id`, `nome`, `url-health` (interno, mai pubblicato) ed `essenziale`. Aggiungere un servizio, come Rendicontazione
quando diventerà un servizio a parte, vuol dire aggiungere o cambiare una voce. Finché non c'è la rilevazione tutti
i componenti risultano `SCONOSCIUTO` e il riepilogo `RILEVAZIONE_SCADUTA`: il servizio non dichiara mai uno stato
che non ha verificato.

### Avvio

Il servizio ha un file Compose proprio, `docker-compose.stato.yml`, che non richiede il database né le altre
variabili di PICUS. Dalla radice del repository:

```bash
# Su un host che ospita solo la pagina di stato
docker compose -f docker-compose.stato.yml up -d --build

# Sullo stesso host di PICUS: si aggiunge al file principale e raggiunge picus-webapp sulla rete di Compose
docker compose -f docker-compose.yml -f docker-compose.stato.yml up -d --build
```

Il file principale resta com'è: non servono profili e `COMPOSE_PROFILES`, per esempio `oscuramento`, non cambia.
Il servizio ascolta su `127.0.0.1:8090`, e il reverse proxy lo pubblica su un indirizzo proprio. Compose passa al
servizio le variabili che trova nell'ambiente o nel file `.env`. Una variabile vuota vale quanto una variabile assente:
si usa il predefinito.

| Variabile | Significato | Predefinito |
| --- | --- | --- |
| `STATO_URL_ACCESSO` | dove porta il link «Accedi a PICUS» della pagina | `/login` |
| `STATO_VALIDITA` | oltre questo tempo i dati sono considerati scaduti | `PT5M` |
| `STATO_PICUS_URL`, `STATO_RENDICONTAZIONE_URL`, `STATO_OSCURATORE_URL` | indirizzi interni di health dei servizi | health di PICUS e dell'oscuratore (RizzoPII) sulla rete Compose |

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
    { "id": "picus", "nome": "PICUS", "stato": "OPERATIVO", "rilevatoIl": "2026-12-05T08:00:00Z" }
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
| `incidenti[].impatto` | `MINORE`, `RILEVANTE`, `CRITICO`; un incidente con `risoltoIl` passa nello storico |
| `manutenzioni[].stato` | `PROGRAMMATA`, `IN_CORSO`, `CONCLUSA`; le concluse passano nello storico |

Oltre `validoFinoA` la pagina tratta la rilevazione come scaduta, anche se il
file non viene più aggiornato.
