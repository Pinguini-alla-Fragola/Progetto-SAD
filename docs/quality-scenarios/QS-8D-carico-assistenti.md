# QS-8D Tempi della coda del Banco con gli assistenti AI attivi

**Attributo di qualità** · Performance

**Priorità proposta** · P2

**Motivazione.** Gli assistenti e la coda del Banco condividono la webapp. Durante il picco trimestrale il Banco deve poter continuare a lavorare entro i tempi di [QS-03](QS-03-performance.md), anche con più assistenti attivi.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| Dieci assistenti collegati ad account del Banco, delle OPT e degli operatori. | Per ogni account si raggiungono **60 chiamate al minuto**, fino a **4 in parallelo**. Le letture di riepiloghi, coda, dettagli, calendario e trimestre superano il limite globale di **20 simultanee**. | Il picco di QS-03 con 50 sessioni, 450 OPT, 2.000 richieste e 100 operatori. La prova prevede 2 minuti di riscaldamento e 15 di misura. | `/mcp`, gli strumenti di lettura e i moduli che interrogano. | PICUS continua a servire la coda. Oltre i limiti risponde `429` con `Retry-After`. | Almeno il **95%** delle chiamate risponde entro **1 secondo**. Le soglie di QS-03 restano rispettate. **Zero** errori `500` dovuti al carico. |

## Approccio di verifica

Ripetere la prova di QS-03 con e senza assistenti, mantenendo dati e risorse invariati. Usare un client MCP di prova con account sintetici e token emessi da PICUS. Confrontare i tempi di apertura della coda e riportare separatamente le risposte servite e quelle limitate. Per rilevare squilibri tra account, osservare anche l’ordine di partenza e la distribuzione delle risposte `429`.

Verificare che gli strumenti limitino i dati letti in ciascuna chiamata.

| Regola | Dove |
| --- | --- |
| Elenchi a pagine di 20 elementi, numerate da 1. | `StrumentoDiLettura.PER_PAGINA`, `Elenco`. |
| Dettagli, comuni e nomi degli account letti in blocco per pagina, non una lettura per riga. | `ProiezioniRichieste.dettagli`, `Riferimenti.comuni`, `Riferimenti.account`. |
| Al massimo 50 comuni, 100 OPT senza scheda e 92 giorni di calendario. Le richieste di disponibilità seguono la paginazione dei contatti. | `StrumentoCatalogo`, `LettureMonitoraggioApi`, `StrumentoCalendario`, `StrumentoRichiesteDisponibilita`. |
| Limite per account di chiamate al minuto e insieme, e limite globale di 20 chiamate contemporanee per tutto PICUS. | `agenti.web.LimitiChiamate`. |

I [riscontri di qualità](verifiche-architettura.md) riportano le misure disponibili. Se il carico compromette i tempi della coda, [ADR-022](../adr/ADR-022-assistenti-ai-mcp.md) prevede di valutare un servizio separato per gli assistenti.
