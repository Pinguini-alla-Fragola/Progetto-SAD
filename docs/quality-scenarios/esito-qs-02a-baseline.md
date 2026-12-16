# QS-02A · Baseline locale prima dell’estrazione

**7 dicembre 2026 · Webapp PICUS al commit `f97c624d`.** Le soglie proposte da QS-02A sono state raggiunte in questa esecuzione locale. Su 200 operazioni misurate si sono verificati 0 errori. Il p95 di apertura della coda Banco è stato di **240 ms**, di **270 ms** nelle aperture simultanee ai quattro invii. [Scenario e soglie proposte](QS-02A-picco-trimestrale.md)

Il riscaldamento è iniziato alle 16:33:58 e la misura è durata dalle 16:35:58 alle 16:50:58, ora italiana.

## Tempi osservati nel browser

| Operazione | Numero | Mediana, ms | p95, ms | Massimo, ms | Entro la soglia proposta |
| --- | ---: | ---: | ---: | ---: | --- |
| Banco · apertura della coda filtrata | 60 | 172 | 240 | 279 | 60/60 entro 2 s |
| ↳ con quattro invii simultanei | 20 | 213 | 270 | 279 | 20/20 entro 2 s |
| ↳ nelle altre aperture | 40 | 164 | 189 | 227 | 40/40 entro 2 s |
| Altre consultazioni OPT e operatori | 60 | 121 | 150 | 196 | — |
| OPT · invio di una richiesta | 40 | 76 | 107 | 116 | 40/40 entro 3 s |
| Operatore · invio di una scheda | 20 | 38 | 61 | 73 | 20/20 entro 3 s |
| OPT · salvataggio dei conteggi | 20 | 34 | 49 | 59 | 20/20 entro 3 s |

I tempi iniziano al comando di clic del browser e terminano quando l’elemento atteso diventa visibile nel DOM. Per il Banco, l’apertura dal collegamento del manuale carica una nuova pagina, con filtro *In programmazione* e ordine di arrivo già selezionati nella stessa sessione. Il client aspetta che la lista abbia terminato il caricamento, verifica lo stato di tutte le righe visualizzate e l’ordine dei loro orari di invio. Per le scritture, il punto di arrivo è la conferma della webapp. Le altre consultazioni comprendono 30 aperture dell’elenco delle pratiche da parte delle OPT e 30 aperture del modulo della scheda da parte degli operatori. Il rilevamento verifica la visibilità nel layout del browser headless. Il tempo fino alla presentazione fisica sullo schermo può differire. Mediana e p95 usano il rango `ceil(p × n)`. I tempi riportati sono arrotondati al millisecondo.

## Integrità degli invii

| Oggetto | Conferme nella misura | Conferme nel riscaldamento | Righe corrispondenti nel DB finale | Conferme mancanti | Righe eccedenti |
| --- | ---: | ---: | ---: | ---: | ---: |
| Nuove richieste | 40 | 6 | 46 | 0 | 0 |
| Schede operatore | 20 | 3 | 23 | 0 | 0 |
| Conteggi OPT | 20 | 3 | 23 | 0 | 0 |

Il confronto abbina ogni ricevuta della richiesta all’ID e all’account in PostgreSQL, ogni scheda all’ID indicato nella conferma, all’operatore e al trimestre, ogni conteggio a OPT, anno, trimestre, misura, voce e valore. L’esportazione finale comprende anche le operazioni di riscaldamento. I riferimenti di invio delle nuove richieste sono tutti distinti e valorizzati. Il database è passato da 2.000 a 2.046 richieste, con 23 schede e 23 conteggi finali.

## Configurazione della prova

| Voce | Configurazione |
| --- | --- |
| Applicazione | JAR ricostruito dal sorgente del commit `f97c624da9c50d6e9b0407c3e548533b11657f32`, JDK 25, Spring Boot 4.1.2, profilo `demo`. |
| Database | PostgreSQL 17.12 su Docker Desktop 29.9.2, volume temporaneo in memoria, porte casuali di loopback. La macchina virtuale Docker disponeva di 2 CPU logiche e circa 3,83 GiB. |
| Host e browser | Windows 11, Ryzen 5 9600X a 6 core e 12 CPU logiche, 31,06 GiB di RAM. Chrome headless 158.0.8127.88, Puppeteer 25.18.1 e Node 24.11.1. Browser e JVM sullo stesso host, traffico HTTP locale. |
| Sessioni | 50 contesti Chrome autenticati separatamente. Un Banco, 29 OPT e 20 operatori. Ogni sessione mantiene i propri cookie. |
| Dati iniziali | 450 OPT, 100 operatori e 2.000 pratiche sintetiche, metà create e metà in programmazione. I dati sono stati caricati e analizzati in PostgreSQL prima di autenticare gli utenti. |
| Dati delle operazioni | Una misura attiva per le offerte, comune di Napoli, destinatario persona, descrizione facoltativa vuota. Schede con ore e costo sintetici, conteggi con una voce intera. |

## Come ripetere e confrontare

1. Ricostruire il JAR dal commit indicato. Isolare database e password demo in un ambiente temporaneo locale. Applicare le migrazioni reali, caricare i dati sintetici e controllare i conteggi iniziali.
2. Autenticare i 50 utenti prima del carico. Preparare i campi dei moduli attraverso l’interfaccia prima del clic cronometrato. Per la coda, impostare il filtro di stato e il criterio *Ordine di arrivo*.
3. Scaldare l’applicazione per 120 secondi con la stessa cadenza. La prova inizia con 2.000 pratiche e il riscaldamento ne crea altre sei. Usare il secondo trimestre 2026 per le scritture di riscaldamento e il terzo per la misura, su un’applicazione che considera entrambi conclusi.
4. Per 900 secondi, aprire la coda Banco ogni 15 secondi e iniziare una consultazione OPT o operatore sei secondi più tardi, alternando i due ruoli. Ogni 45 secondi affiancare all’apertura Banco due invii di richieste, una scheda e un salvataggio conteggi, ruotando gli account. Nei 20 gruppi, la differenza massima misurata fra l’avvio delle cinque azioni è stata di 1 ms.
5. Confrontare i tempi clic–conferma e riconciliare individualmente gli invii confermati con le righe finali. Per confrontare una futura versione distribuita mantenere dati, filtri, cadenza, configurazione del database e risorse del generatore di carico.

Il fascicolo locale di verifica `work/qs03-baseline/` del workspace raccoglie la fixture SQL, il generatore Puppeteer, le ricevute JSONL e la riconciliazione. Nella copia dei soli script il comando PowerShell `./ripeti.ps1 -Repository <clone>` avvia una nuova prova. La procedura richiede l’immagine Docker `postgres:17`, JDK 25, Maven con le dipendenze in cache, Python, Node, Chrome e Puppeteer. I percorsi di Chrome, Java e Puppeteer si possono indicare tramite `QS_CHROME`, `QS_JAVA` e `QS_PUPPETEER`.

### Portata del risultato

La misura riguarda una singola esecuzione sulla macchina descritta. Il database in memoria, la rete di loopback e la condivisione dell’host fra browser e JVM incidono sui tempi. Le scritture usano descrizioni vuote e la configurazione della prova esclude SMTP, RizzoPII e reverse proxy. Nei picchi vengono avviate insieme cinque azioni su 50 sessioni autenticate. I 20 invii di schede coprono 20 operatori attivi su 100 per il trimestre misurato. Il percorso dell’ultima scheda e del relativo avviso al Banco resta da provare separatamente. Questa baseline fornisce il confronto per una futura versione distribuita. Le latenze delle RPC, la gestione dei timeout e il recupero dei servizi richiedono una prova dedicata.
