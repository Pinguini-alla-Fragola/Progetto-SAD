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
