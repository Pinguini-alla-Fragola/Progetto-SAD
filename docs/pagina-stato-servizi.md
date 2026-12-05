# Pagina pubblica sullo stato dei servizi

La pagina sta in `src/main/resources/static/stato/` ed è autonoma: HTML, CSS e
JavaScript non dipendono dal resto dell'applicazione. L'applicazione la serve
in `/stato/index.html`, senza autenticazione, e la pagina di accesso la
collega con «Stato servizi» (`urlStatoServizi` nel modello sostituisce il
percorso predefinito).

## Pubblicazione indipendente

Perché resti consultabile con PICUS fermo, si copiano i file della cartella
`stato/` su un altro host statico insieme al file dei dati:

- `data-sorgente` sul `<body>` indica il file dei dati, `stato.json` nella
  stessa cartella se non cambiato;
- `data-accesso` indica la pagina di accesso a PICUS per il collegamento
  nella testata;
- il carattere dei titoli si legge da `../fonts/`: se manca, la pagina usa
  il carattere di sistema.

La pagina rilegge i dati ogni minuto mentre è visibile. Se il file non
risponde, lo dice e, se li aveva, lascia visibili gli ultimi dati ricevuti.

## Servizio di stato

`servizio-stato/` è un'applicazione Spring Boot separata da PICUS, con processo, immagine e configurazione propri
(#298). Serve la pagina di questa cartella, presa dalla stessa sorgente di PICUS senza copie, e i dati pubblici:

| Percorso | Contenuto |
| --- | --- |
| `/stato/index.html` | la pagina, con `stato.css`, `stato.js` e il carattere in `/fonts/` |
| `/stato/stato.json` | i dati pubblici, in sola lettura, leggibili anche da altri host (CORS) |
| `/actuator/health` | solo lo stato di salute del servizio, per l'healthcheck di Docker |

Ogni altra richiesta e ogni scrittura sono negate. Il servizio non usa sessioni né cookie.

I servizi monitorati stanno in `stato.componenti` di `servizio-stato/src/main/resources/application.yml`: ogni voce
ha `id`, `nome`, `url-health` (interno, mai pubblicato) ed `essenziale`. Aggiungere un servizio, come Rendicontazione
quando diventerà un servizio a parte, vuol dire aggiungere o cambiare una voce. Finché non c'è la rilevazione tutti
i componenti risultano `SCONOSCIUTO` e il riepilogo `RILEVAZIONE_SCADUTA`: il servizio non dichiara mai uno stato
che non ha verificato.

Con Docker Compose si avvia con il profilo `stato`, aggiungendo `COMPOSE_PROFILES=stato` al file `.env`
(porta `127.0.0.1:8090`, da pubblicare con il reverse proxy su un indirizzo proprio). Dalla radice del repository:

```bash
bash ./mvnw -f servizio-stato/pom.xml verify
docker compose --profile stato up --build picus-stato
```

Per collegare la pagina di accesso di PICUS a questo servizio si imposta `urlStatoServizi` all'indirizzo pubblico
del servizio.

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
