# Demo del coordinamento delle richieste

La demo mostra il percorso dall’invio della richiesta alla consultazione
dell’accordo con dati sintetici.

## Avviare l’ambiente di demo

Avvia Docker, copia [`.env.example`](../../.env.example) in `.env` e imposta
`PICUS_DB_PASSWORD` e `PICUS_DEMO_PASSWORD`. Dalla radice del repository lancia:

```console
python scripts/demo_coordinamento.py
```

Scegli **Demo di coordinamento** nel menu. Puoi aggiungere Mailpit per provare
le email e caricare i dati della simulazione Campania. Il launcher
stampa i controlli di avvio e si ferma se uno fallisce. Nel terminale mostra
il progresso di Docker e aggiorna la barra di preparazione sulla stessa
riga. Per vedere le fasi come messaggi statici, imposta la variabile
d’ambiente `NO_COLOR=1` o reindirizza l’output a un file o a una pipe.

Lo script avvia il progetto Compose `picus-demo-coordinamento` con un volume
proprio e gli account di prova. Al primo avvio su un volume nuovo carica la
[fixture SQL](../../scripts/db/demo-coordinamento.sql), che abilita la OPT B
per `M01`, con fasce il martedì mattina e il giovedì pomeriggio, e l’operatore
del Centro PICUS per `M01` e `M04`. Quest’ultimo
diventa disponibile anche a distanza. Gli avvii successivi non la riapplicano,
neppure su un volume preparato da una versione precedente dello script: in quel
caso il primo avvio registra la fixture e conserva i valori scelti durante le prove,
anche se nel frattempo il Banco ha cambiato il codice di `M01` o `M04`.

Quando compare **Demo pronta**, apri <http://localhost:8080>. Il launcher
avvia anche il [monitor dei servizi](../altro/pagina-stato-servizi.md) e attende la
prima rilevazione. Puoi consultarla dal collegamento nella pagina di accesso
o su <http://localhost:8090/stato/>. Se un servizio accessorio è
indisponibile, il monitor segnala il problema e la demo resta accessibile.

Premi Invio nel terminale del launcher a fine prova. Il comando arresta i
servizi del progetto, inclusi il monitor, Mailpit e il servizio di oscuramento,
e conserva i volumi. Lo stesso vale per la modalità **Esercizio**.

Per avviare la demo in background con la modalità esplicita, usa
`python scripts/demo_coordinamento.py --demo --detach`. Senza terminale,
il launcher restituisce sempre il controllo e usa lo stack di esercizio
se ometti la modalità e le opzioni della demo. Per arrestare la demo in
background:

```console
docker compose -f docker-compose.yml -f docker-compose.demo.yml -f docker-compose.mailpit.yml -f docker-compose.stato.yml --profile "*" -p picus-demo-coordinamento down --timeout 45
```

Per arrestare lo stack di esercizio usa
`docker compose -f docker-compose.yml -f docker-compose.stato.yml --profile "*" down --timeout 45`.

### Provare le email con Mailpit

Scegli Mailpit nel menu e apri <http://localhost:8025>. Le email di
attivazione e recupero password della demo arrivano nella casella locale.

Per avviare la demo con Mailpit senza passare dal menu, esegui:

```console
python scripts/demo_coordinamento.py --mailpit
```

Per eseguire soltanto i controlli per questa configurazione usa
`python scripts/doctor.py --solo-avvio --mailpit`. L’elenco
delle opzioni è disponibile con `--help`. Se il comando Python sul tuo
sistema è `python3`, usalo al posto di `python`.

I servizi opzionali definiti da `COMPOSE_PROFILES` in `.env` si avviano anche
con Mailpit. Vedi la [guida al trattamento dei dati](../altro/esercizio-e-privacy.md#oscuramento-dei-dati-personali-nelle-descrizioni)
per configurare l’oscuramento delle descrizioni.

### Simulare un anno di utilizzo

Il flag `--dati-fittizi` carica la [simulazione Campania](../../scripts/db/demo-opt-mappa.sql):

- 450 OPT in 200 comuni delle cinque province e 60 operatori distribuiti sul territorio.
- Le 450 OPT sintetiche e le due OPT della demo base hanno una sede su una strada reale
  del proprio comune e una delle [cinque foto stock](../../scripts/db/foto-opt/README.md).
- Ogni offerta attiva generata per le 450 OPT Campania ha fasce settimanali
  per la singola misura. Gli sportelli hanno combinazioni diverse di giorni,
  mattine e pomeriggi, anche per misure della stessa OPT.
- Circa 6.500 richieste nell’ultimo anno, con pratiche da lavorare, interpelli,
  appuntamenti in presenza e a distanza, rifiuti e annullamenti.
- Avvisi operativi e 48 comunicazioni del Banco, con allegati e riscontri sia
  confermati sia mancanti.
- Quattro trimestri conclusi di schede trimestrali sul modello del committente:
  in ogni trimestre mancano alcune schede di operatori e alcuni conteggi di OPT.
  Nei quattro trimestri le OPT dichiarano circa 220.000 destinatari finali. I
  conteggi rappresentano dichiarazioni delle OPT e possono comprendere persone
  già conteggiate in altri periodi.

```console
python scripts/demo_coordinamento.py --mailpit --dati-fittizi
```

Usa la password `PICUS_DEMO_PASSWORD` per questi percorsi:

| Account | Percorso |
| --- | --- |
| `banco@picus.test` | Filtra la coda per stato, apri una pratica presa in carico e visualizza i candidati sulla mappa. Controlla i riscontri mancanti e il riepilogo dei quattro trimestri conclusi. |
| `opt-a@picus.test` | Apri le richieste già presenti, consulta un accordo e conferma una comunicazione ricevuta. |
| Da `opt-mappa-001@example.invalid` a `opt-mappa-450@example.invalid` | Accedi come una delle 450 OPT sintetiche. Il numero della mail corrisponde al codice struttura `OPT-MAPPA-NNN`. |
| `operatore@picus.test` | Apri gli avvisi operativi e consulta le schede trimestrali. Sono disponibili anche gli account da `operatore-demo-01@example.invalid` a `operatore-demo-03@example.invalid`. |

Per le prove sugli orari e sul carico parti dalle OPT sintetiche di Napoli.
Le pratiche dedicate sono visibili anche a `opt-a@picus.test`, che le ha inviate.

| Caso | Percorso |
| --- | --- |
| Due fasce nello stesso giorno | Accedi con `opt-mappa-265@example.invalid`. Nell’offerta `M01` (Accoglienza e ascolto) trovi il martedì 09:00–12:00 e 14:00–17:00. Nel calendario trovi due conferme il martedì e una proposta il giovedì alle 11:00. |
| Orari diversi per misura | Apri «Orientamento da fissare con orari diversi» con l’OPT 265 o il Banco. Nella misura `M02` il mercoledì è evidenziato dalle 15:00 alle 18:00. Prova a selezionare le 10:00 di un mercoledì futuro per vedere l’avviso fuori fascia. |
| Fasce di un'altra OPT | Apri «Accoglienza da fissare con la OPT 256» con `opt-mappa-256@example.invalid` o il Banco. Per `M01` trovi il giovedì 10:00–12:30 e il venerdì 14:00–17:00. |
| Carico degli erogatori | Come Banco, apri «Confronto del carico degli erogatori di Napoli». Confronta in elenco e sulla mappa le OPT 265, 255 e 256. La fixture aggiunge due conferme future alla 265, una alla 255 e pratiche da fissare alle OPT 265 e 256, oltre allo storico già presente. |
| Confronto CSV | Come Banco, esporta l’anagrafica OPT. In una copia del CSV mantieni l’intestazione e la riga dell’OPT 265 e cambia il nome lasciando la stessa email. Carica la copia da «Nuova OPT» → «Da file CSV» e controlla il confronto in anteprima. |

Gli appuntamenti di questi casi sono datati rispetto al primo caricamento
e si consultano nel calendario della settimana in cui sono stati fissati.

Gli avvisi e le comunicazioni dello storico compaiono nell’app. Mailpit mostra
le email generate dalle azioni che esegui durante la prova.

I dati restano nel volume della demo. Ripetere l’avvio conserva le modifiche
fatte durante le prove. Se il volume contiene già la fixture precedente delle
450 OPT, il primo avvio con la simulazione aggiorna la loro distribuzione
preservando gli account e i riferimenti esistenti.

Al primo caricamento delle sedi e delle foto vengono compilati anche i profili dei
volumi già popolati. Sedi e foto già presenti vengono conservate.

Il launcher completa le offerte Campania e l’offerta di coordinamento
`OPT B / M01`. Registra l’ID di ogni coppia creata dal seed, anche se il
Banco cambia poi il codice della misura. Nei volumi precedenti ricostruisce
le coppie verificabili tramite gli ID delle misure iniziali. In caso di
origine ambigua, per esempio un codice iniziale riassegnato a un’altra
misura, il caricamento si interrompe con un errore esplicito.

Le fasce vengono aggiunte alle sole coppie attive del seed ancora vuote e
ne incrementano la versione. Le fasce già salvate sono conservate.
Nei volumi già popolati le OPT sintetiche attive senza password ricevono
quella configurata in `PICUS_DEMO_PASSWORD`. Le credenziali personalizzate
rimangono valide.

Se il primo caricamento si interrompe perché mancano pratiche, verifica che
le misure `M01` e `M02`, le offerte delle OPT 255, 256 e 265 a Napoli e gli
account del campione siano disponibili. Dopo averli ripristinati puoi
rilanciare lo stesso comando.

## Cambiare la password degli account demo

Aggiorna `PICUS_DEMO_PASSWORD` in `.env` e rilancia lo script. La demo
aggiorna gli account di prova usati per il login, inclusi quelli della
simulazione già caricata. Restano gli stessi account e dati. Le sessioni
e i link di recupero degli account con password aggiornata scadono.

Le modifiche alla password fatte durante una prova restano valide ai riavvii
finché il valore di `PICUS_DEMO_PASSWORD` resta lo stesso.

## Password del database e volumi esistenti

Nella demo, aggiorna `PICUS_DB_PASSWORD` o `RENDICONTAZIONE_DB_PASSWORD`
in `.env` e rilancia lo script.
Se usi Compose direttamente, includi `docker-compose.demo.yml` ed esegui
di nuovo `docker compose up -d`. Il controllo delle credenziali della demo
aggiorna PostgreSQL prima di avviare la webapp e il servizio di
Rendicontazione e conserva i dati. Su un volume creato prima del servizio crea
anche il suo ruolo e il suo database, quindi non serve nessun passo a mano.
Usa una password su una sola riga. `docker compose restart` riavvia i
container con le variabili già caricate. La
[rotazione in esercizio](../altro/esercizio-e-privacy.md#password-di-postgresql-in-esercizio) è manuale.

Se Flyway segnala una differenza nel checksum di una migrazione, il volume
contiene una versione diversa di quel file. Per riusare i dati, fai una
copia del volume e confronta la migrazione applicata con quella del ramo
prima di riallineare lo schema. Vedi la
[guida all’aggiornamento del database](../altro/aggiornamento-database.md).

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
