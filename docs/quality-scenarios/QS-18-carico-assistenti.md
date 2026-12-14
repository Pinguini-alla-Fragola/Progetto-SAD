# QS-18 Gli assistenti AI non rallentano la coda del Banco

**Attributo di qualità** · Performance

**Priorità proposta** · P2

**Motivazione.** Gli strumenti degli assistenti girano nello stesso processo della coda del Banco (ADR-022). Durante il picco trimestrale le loro letture non devono togliere alla coda il tempo di risposta di QS-03, anche quando molti account le usano insieme.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| Dieci assistenti AI collegati ad account del Banco, delle OPT e degli operatori. | Ogni assistente chiama strumenti di lettura al limite consentito (**60 chiamate al minuto**, **4 insieme** per account): riepilogo, coda, dettagli, calendario, quadro del trimestre. Insieme superano il limite globale di **20 chiamate contemporanee**. | Il carico di picco di QS-03 (50 sessioni, 450 OPT, 2.000 richieste, 100 operatori), con 2 minuti di riscaldamento e 15 di misura. | `/mcp`, gli strumenti di lettura e le letture dei moduli che usano. | PICUS risponde agli assistenti e continua a servire la coda del Banco; oltre il limite dell’account o il limite globale risponde `429` con `Retry-After`. | Il **95%** delle chiamate di strumento risponde entro **1 secondo**; le soglie di QS-03 restano rispettate; **zero** errori `500` dovuti al carico. |

## Approccio di verifica

Ripetere la prova di QS-03 con e senza gli assistenti e confrontare i tempi delle aperture della coda. Gli assistenti si simulano con un client MCP di prova che chiama gli strumenti con token veri.

Il codice tiene il costo di ogni chiamata indipendente dal numero di righe in archivio:

| Regola | Dove |
| --- | --- |
| Elenchi a pagine di 20 elementi, numerate da 1. | `StrumentoDiLettura.PER_PAGINA`, `Elenco`. |
| Dettagli, comuni e nomi degli account letti in blocco per pagina, non una lettura per riga. | `ProiezioniRichieste.dettagli`, `Riferimenti.comuni`, `Riferimenti.account`. |
| Tetti fissi: 50 comuni cercati, 100 OPT senza scheda, 92 giorni di calendario, gli ultimi 500 avvisi di disponibilità. | `StrumentoCatalogo`, `LettureMonitoraggioApi`, `StrumentoCalendario`, `AvvisiOperativiApi`. |
| Limite per account di chiamate al minuto e insieme, e limite globale di 20 chiamate contemporanee per tutto PICUS. | `agenti.web.LimitiChiamate`. |

Se la prova non regge, la strada indicata da ADR-022 è estrarre il modulo `agenti` in un servizio separato.
