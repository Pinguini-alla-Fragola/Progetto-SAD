# Demo del coordinamento delle richieste

La demo mostra il percorso dall’invio della richiesta alla consultazione
dell’accordo con dati sintetici.

## Avviare l’ambiente di demo

Avvia Docker, copia [`.env.example`](../../.env.example) in `.env` e imposta
`PICUS_DB_PASSWORD` e `PICUS_DEMO_PASSWORD`. Dalla radice del repository lancia:

```console
python scripts/demo_coordinamento.py
```

Scegli **Demo di coordinamento** nel menu. L’opzione RizzoPII avvia il
servizio di oscuramento (la prima build scarica il modello). Puoi aggiungere
Mailpit per provare le email e i dati della simulazione Campania. Il launcher
stampa i controlli di avvio e si ferma se uno fallisce. Nel terminale mostra
anche indicatori colorati e il progresso di Docker. Imposta la variabile
d’ambiente `NO_COLOR=1` per usare l’output statico. L’output reindirizzato
a un file o a una pipe usa automaticamente il formato statico.

Lo script avvia il progetto Compose `picus-demo-coordinamento` con un volume
proprio e gli account di prova. Dopo l’avvio carica la
[fixture SQL](../../scripts/db/demo-coordinamento.sql), che abilita la OPT B
per `M01` e l’operatore del Centro PICUS per `M01` e `M04`. Quest’ultimo
diventa disponibile anche a distanza.

Quando compare **Demo pronta**, apri <http://localhost:8080>. Per arrestare la
demo e gli eventuali servizi opzionali conservando i dati, esegui:

```console
docker compose -f docker-compose.yml -f docker-compose.demo.yml -f docker-compose.mailpit.yml --profile "*" -p picus-demo-coordinamento down
```

Puoi ripetere l’avvio sullo stesso volume. Se scegli **Esercizio**, lo script
usa invece il progetto Compose di base. Per arrestarlo conservando i dati
usa `docker compose -f docker-compose.yml --profile "*" down`.

### Provare le email con Mailpit

Scegli Mailpit nel menu e apri <http://localhost:8025>. Le email di
attivazione e recupero password della demo arrivano nella casella locale.

Per avviare la demo senza menu, passa le opzioni da terminale. Per esempio,
questo comando attiva sia Mailpit sia RizzoPII:

```console
python scripts/demo_coordinamento.py --mailpit --oscuramento
```

Per eseguire soltanto i controlli per questa configurazione usa
`python scripts/doctor.py --solo-avvio --mailpit --oscuramento`. L’elenco
delle opzioni è disponibile con `--help`. Se il comando Python sul tuo
sistema è `python3`, usalo al posto di `python`.

Con l’oscuramento attivo nel Banco, le richieste con una descrizione richiedono
che il servizio RizzoPII sia in esecuzione e abbia finito di caricare il modello.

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
python scripts/demo_coordinamento.py --mailpit --oscuramento --dati-fittizi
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
