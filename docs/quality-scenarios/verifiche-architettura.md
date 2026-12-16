# Verifiche di PICUS e della Rendicontazione

## Prove locali del 16 dicembre con e senza assistenti AI

Sul [commit d3469ddcb](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/d3469ddcbc5980ea6faaf671e5f529c01bd5b597)
il team ha ripetuto il picco di fine trimestre in due ambienti locali avviati
in successione. Nel primo ha usato solo l’interfaccia web. Nel secondo ha
aggiunto dieci assistenti che chiedevano dati a PICUS tramite MCP.
Per entrambi ha usato Java 25, PostgreSQL 17 e Chrome sulla stessa macchina.

| Prova | Senza assistenti | Con assistenti |
| --- | --- | --- |
| [QS-02A](QS-02A-picco-trimestrale.md) · Operazioni web riuscite | 200 su 200 | 200 su 200 |
| Aperture della coda del Banco entro 2 secondi | 60 su 60 | 60 su 60 |
| Invii ritrovati una sola volta nel database | 80 su 80 | 80 su 80 |
| [QS-02B](QS-02B-carico-assistenti.md) · Letture MCP | Nessuna | 4.500 servite e 4.500 limitate |

Tra le letture servite, il 95% ha ricevuto risposta entro 28,22 ms.
Le altre hanno ricevuto HTTP 429 con `Retry-After: 1`. Nessun errore 5xx o
di trasporto. Le chiamate partite per prime hanno ottenuto più risposte
utili. Il risultato documenta la latenza e il limite complessivo, mentre
restano da verificare la distribuzione equa tra gli account e il comportamento
sull’installazione remota. [Metodo, risultati e limiti della prova](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/710#user-content-picco710)

La [PR #710](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/710)
raccoglie anche le prove su accessi, isolamento degli account, conferma delle
azioni e aggiornamenti SSE. Il [catalogo degli scenari](README.md) riporta i
codici attuali. I risultati seguenti si riferiscono alla versione del 7 dicembre.

## Prove sul monolite del 7 dicembre

Il riferimento per le verifiche del 7 dicembre 2026 è
[`f97c624d`](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/f97c624da9c50d6e9b0407c3e548533b11657f32).
L'artefatto Surefire del [job Java CI](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/47833652560)
contiene 215 rapporti XML, con 3.064 casi registrati, 6 saltati, zero fallimenti
e zero errori. I casi seguenti risultano tutti eseguiti.

| Comportamento | Prova ed esito |
| --- | --- |
| Riepilogo trimestrale del Banco | 24 casi in [RiepilogoSchedeBlackBoxTest](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/f97c624da9c50d6e9b0407c3e548533b11657f32/src/test/java/it/unina/picus/monitoraggio/web/RiepilogoSchedeBlackBoxTest.java) sulle rotte HTTP. Coprono periodo, aggregati, trimestre vuoto e permessi. |
| Revoca e concorrenza | 8 casi in [RevocaEConcorrenzaOptPostgresTest](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/f97c624da9c50d6e9b0407c3e548533b11657f32/src/test/java/it/unina/picus/utenze/web/RevocaEConcorrenzaOptPostgresTest.java). Il collaudo di un eventuale servizio identità dovrà ripetere anche la gara fra revoca e conferma a processi separati. |
| Scritture concorrenti | 2 casi per [invio e disattivazione misura](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/f97c624da9c50d6e9b0407c3e548533b11657f32/src/test/java/it/unina/picus/richieste/web/InvioRichiestaCatalogoConcorrenzaTest.java) e 1 per [rettifiche concorrenti](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/f97c624da9c50d6e9b0407c3e548533b11657f32/src/test/java/it/unina/picus/monitoraggio/web/RettificheSchedeConcorrenzaTest.java). |
| Passkey | 40 casi per l'accesso e 21 per registrazione e rimozione con autenticatore virtuale. La [prova su dispositivo fisico](../altro/collaudo-passkey.md#prova-reale-su-dispositivo) del 13 dicembre documenta separatamente accesso e annullamento per i tre ruoli su Windows 11 e Chrome. Il caso di revoca è coperto dai test automatici. |
| Schema PostgreSQL | Dopo le 57 migrazioni fino a V65 sono stati confrontati schema e diagrammi: 37 tabelle, 255 colonne e 46 chiavi esterne. [Matrice al 7 dicembre](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/7f6aa3551e62d72bb11fdce99fe7aede9042abe1/docs/architecture/proprieta-dati.md) |
| Picco trimestrale del monolite | 50 sessioni browser, 200 operazioni riuscite su 200. Il p95 per la coda Banco è 240 ms, con 270 ms nei picchi. Per gli invii è 107 ms per le richieste, 61 ms per le schede e 49 ms per i conteggi. Tutte le 80 scritture confermate nella misura sono state riconciliate con PostgreSQL. [Verbale QS-02A](esito-qs-02a-baseline.md) |
| Ripristino della baseline | Da un backup di PostgreSQL, due pratiche e le relative transizioni sono state ripristinate e consultate con una nuova sessione OPT. Il primo nuovo invio è stato confermato a 12,07 s dal fermo, su dati sintetici locali. [Verbale QS-05A](esito-ripristino-baseline.md) |

Per il **servizio di stato** il [workflow dedicato del 6 dicembre](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/47688748095)
ha completato build e test, avviato il solo Compose di Stato e letto pagina e
dati pubblici. La revisione del servizio in quel run (`a636893c`) coincide con
quella inclusa nella baseline del 7 dicembre. [Prove d'indipendenza da PICUS](../../servizio-stato/src/test/java/it/unina/picus/stato/IndipendenzaDaPicusTest.java)

Il 7 dicembre è stata provata anche la copia dei due archivi di Stato. Dopo
il ripristino sono risultati leggibili i giorni di tre componenti e un
incidente con il suo aggiornamento. È stato possibile risolvere l’incidente
dalla nuova istanza. [Procedura ed esito](../altro/pagina-stato-servizi.md#copia-e-ripristino-dello-storico-e-degli-incidenti)

## Verifica del contratto gRPC del 7 dicembre

La [soluzione integrata il 12 dicembre](../adr/ADR-014-rendicontazione-servizio-separato.md) usa HTTP ed eventi RabbitMQ. Le verifiche gRPC seguenti riguardano l’alternativa di sola lettura descritta nella [ADR-019](../adr/ADR-019-riepilogo-trimestrale-grpc.md).

Il [contratto v1](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/7164e229c746a66c69948a7b5a30f51a6bd7e3e5/docs/architecture/contratti/rendicontazione/v1/riepilogo.proto)
è stato compilato il 7 dicembre con `grpcio-tools 1.86.0`. La prova ha
verificato la RPC unaria, i tipi di richiesta e risposta e la presenza dei
campi del periodo. Dopo serializzazione e lettura è stato controllato un
trimestre vuoto e un esempio con zero dichiarato, chiave assente e totale
`9007199254740993` conservato esattamente. Gli [esempi wire del consumatore](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/7164e229c746a66c69948a7b5a30f51a6bd7e3e5/docs/architecture/contratti/rendicontazione/v1/test_riepilogo.py)
fissano i byte della v1 per poter rilevare anche una rinumerazione dei campi.
Per riprodurre la prova storica, usare il commit `7164e229c` e dalla sua radice avviare Python con `grpcio-tools==1.86.0`.

```sh
python docs/architecture/contratti/rendicontazione/v1/test_riepilogo.py
```

### Casi per il primo client e server gRPC

| Caso | Risultato da verificare nei due processi |
| --- | --- |
| Parità dei dati | Con lo stesso archivio logico, confrontare con l'HTTP storico numero di schede e mappa per trimestri vuoti, provvisori, pubblicati e rettificati. Distinguere zero, assenza e categorie sovrapposte. |
| Autorizzazione | Senza identità valida la RPC restituisce `UNAUTHENTICATED`. Con identità OPT o Operatore restituisce `PERMISSION_DENIED` e zero dati. Verificare anche la prima operazione dopo revoca. |
| Periodo | Verificare i limiti inclusivi 2000–2100 e 1–4, campi omessi e valori fuori intervallo. Il client web conserva l'esito di validazione HTTP 400. |
| Guasto del servizio | Arrestare soltanto Rendicontazione. Verificare un errore temporaneo sul riepilogo, una sonda dedicata in guasto, accesso e coordinamento pratiche ancora disponibili. Dopo il riavvio controllare il recupero del servizio. |
| Picco trimestrale | Ripetere [QS-02A](QS-02A-picco-trimestrale.md) sul candidato con risorse, dati e distribuzione dei ruoli uguali alla [prova sul monolite](esito-qs-02a-baseline.md). Confrontare tempi dal clic, errori per tipo e conferme rispetto ai dati salvati. |

## Ripristino e ritorno al percorso locale

Per la demo corrente seguire il [runbook di backup e ripristino del VPS](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/ops/demo-vps/docs/deploy-demo/README.md#backup-postgresql).
Il servizio Stato usa un volume distinto per giorni e incidenti, con una
[procedura per la copia e il ripristino](../altro/pagina-stato-servizi.md#copia-e-ripristino-dello-storico-e-degli-incidenti).
Per le verifiche del monolite valgono [QS-04A](QS-04A-ripristino-applicazione.md)
e [QS-05A](QS-05A-ripristino-da-backup.md).

Per la prova di lettura dell'[ADR-019](../adr/ADR-019-riepilogo-trimestrale-grpc.md):

1. Annotare release, migrazioni e punto di acquisizione della copia. Ripristinare gli archivi su risorse isolate con dati sintetici. Avviare il monolite, quindi ricostruire la copia di lettura fino al punto concordato.
2. Confrontare per trimestre il numero di schede, le ultime versioni accettate e tutti i totali. Verificare la distinzione tra dato assente e zero anche su un trimestre storico.
3. Riattivare la sonda e provare login, pratica e riepilogo Banco. Registrare orari, risorse, identificativi sintetici ed esito. Durante la fase in sola lettura si può riportare la webapp al percorso locale.
4. Prima di un'eventuale estrazione delle scritture, collaudare un ripristino che includa eventi non consegnati, deduplicazione e posizione di lettura. Per tornare al vecchio archivio sospendere le scritture coinvolte, riconciliare gli aggiornamenti dal nuovo archivio e riaprire un solo scrittore.

Il confronto prima/dopo e la prova di guasto distribuito richiedono un
servizio gRPC eseguibile. La valutazione delle soglie con il PO resta
tracciata in [Q-07](../altro/open-questions.md#q-07-qualità-e-dimensionamento).
