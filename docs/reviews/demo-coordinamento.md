# Demo del coordinamento delle richieste

La demo mostra il percorso dall’invio della richiesta alla consultazione
dell’accordo con dati sintetici.

## Avviare l’ambiente di demo

Avvia Docker, imposta in `.env` le due password `PICUS_DB_PASSWORD` e
`PICUS_DEMO_PASSWORD` come indicato in
[Demo con account di prova](../../README.md#demo-con-account-di-prova) e
verifica che la porta 8080 sia libera prima del primo avvio. Dalla radice
del repository, esegui:

```console
python scripts/demo_coordinamento.py
```

Se Python 3 si avvia con `python3`, usa quel comando al posto di `python`.
Lo script avvia il progetto Compose `picus-demo-coordinamento` con un volume
proprio e aggiunge `docker-compose.demo.yml`, che attiva il profilo `demo` e i
suoi account di prova. Attende PICUS e carica la [fixture SQL](../../scripts/db/demo-coordinamento.sql).
La fixture abilita la OPT B per `M01` e l’operatore del Centro PICUS per
`M01` e `M04`, che diventa disponibile anche a distanza.

Quando compare **Demo pronta**, apri <http://localhost:8080>.
Puoi ripetere il comando sullo stesso volume. A fine demo, arresta
i servizi conservando i dati:

```console
docker compose -p picus-demo-coordinamento down
```

### Provare le email con Mailpit

Per provare i link di attivazione e recupero password, avvia la demo con
il profilo Mailpit e apri la casella locale su <http://localhost:8025>.

```console
python scripts/demo_coordinamento.py --mailpit
```

Il profilo Mailpit sostituisce quello di `.env`, quindi il servizio di
oscuramento non parte: invia le richieste di prova senza descrizione, perché
quelle con una descrizione sono rifiutate.

Al termine arresta anche Mailpit.

```console
docker compose -f docker-compose.yml -f docker-compose.demo.yml -f docker-compose.mailpit.yml --profile mailpit -p picus-demo-coordinamento down
```

### Simulare un anno di utilizzo

Il flag `--dati-fittizi` carica la [simulazione Campania](../../scripts/db/demo-opt-mappa.sql):

- 450 OPT in 200 comuni delle cinque province e 60 operatori distribuiti sul territorio.
- Le 450 OPT sintetiche e le due OPT della demo base hanno una sede su una strada reale
  del proprio comune e una delle [cinque foto stock](../../scripts/db/foto-opt/README.md).
- Circa 6.500 richieste nell’ultimo anno, con pratiche da lavorare, interpelli,
  appuntamenti in presenza e a distanza, rifiuti e annullamenti.
- Avvisi operativi e 48 comunicazioni del Banco, con allegati e riscontri sia
  confermati sia mancanti.
- Quattro trimestri conclusi di schede Operatore e conteggi OPT. Su `M01`,
  la somma di `PERSONE_RAGGIUNTE` nei quattro trimestri è 230.000. I conteggi
  rappresentano dichiarazioni delle OPT e possono comprendere persone già
  conteggiate in altri periodi o su altre misure.

```console
python scripts/demo_coordinamento.py --mailpit --dati-fittizi
```

Usa la password `PICUS_DEMO_PASSWORD` per questi percorsi:

| Account | Percorso |
| --- | --- |
| `banco@picus.test` | Filtra la coda per stato, apri una pratica presa in carico e visualizza i candidati sulla mappa. Controlla i riscontri mancanti e il riepilogo dei quattro trimestri conclusi. |
| `opt-a@picus.test` | Apri le richieste già presenti, consulta un accordo e conferma una comunicazione ricevuta. |
| `opt-mappa-001@example.invalid` | Consulta la cronologia, le offerte e i conteggi trimestrali di una OPT del dataset. Sono disponibili anche le OPT `002` e `003`. |
| `operatore@picus.test` | Apri gli avvisi operativi e consulta le schede trimestrali. Sono disponibili anche gli account da `operatore-demo-01@example.invalid` a `operatore-demo-03@example.invalid`. |

Gli avvisi e le comunicazioni dello storico compaiono nell’app. Mailpit mostra
le email generate dalle azioni che esegui durante la prova.

I dati restano nel volume della demo. Ripetere l’avvio conserva le modifiche
fatte durante le prove. Se il volume contiene già la fixture precedente delle
450 OPT, il primo avvio con la simulazione aggiorna la loro distribuzione
preservando gli account e i riferimenti esistenti.

Al primo caricamento delle sedi e delle foto vengono compilati anche i profili dei
volumi già popolati. Sedi e foto già presenti vengono conservate.

## Riprodurre il percorso

Apri tre profili del browser o sessioni separate. Usa la password impostata
in `PICUS_DEMO_PASSWORD` per accedere con gli account sintetici.

1. **OPT A** (`opt-a@picus.test`). Invia una richiesta per `M01` a Napoli
   usando dati sintetici. Annota l’ID e verifica lo stato **Creata**.
2. **Banco** (`banco@picus.test`). Prendi in carico la richiesta. Tra i
   candidati compaiono l’operatore di Napoli e la OPT B di Pozzuoli. Invia
   il contatto di disponibilità all’operatore.
3. **Operatore** (`operatore@picus.test`). Apri il contatto ricevuto e rispondi
   positivamente. La richiesta resta **Presa in carico** fino all’assegnazione.
4. **Banco**. Assegna la richiesta all’operatore. Quando passa **In programmazione**,
   registra un accordo in presenza con dati di esempio.
5. **OPT A**. Riapri lo stesso ID e verifica lo stato **Confermata** e i dettagli
   dell’accordo.

Per provare la variante a distanza, crea una richiesta per `M04` a Portici.
Il Banco vede due opzioni per l’operatore, una nel comune limitrofo e una a
distanza. Dopo il diniego dell’opzione locale, può contattare l’operatore per
quella a distanza e registrare l’accordo con data, ora e link.
