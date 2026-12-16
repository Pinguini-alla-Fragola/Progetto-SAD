# QS-01E · Dati del referente visibili alla OPT richiedente

Il 16 dicembre 2026 la OPT ha letto data, ora e luogo dell’appuntamento. Del referente ha ricevuto **solo nome, cognome e telefono**, come prevede [QS-01E](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/087c7a70512a317f2e7e6ff9578592922b244df7/docs/quality-scenarios/QS-01E-visibilita-dati-operatore.md). La prova riguarda il [commit af531d1](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/af531d126ce364dd7e85202e4d657174d3a9d6ba) della [PR #733](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/733), chiusa senza integrazione in `main`.

## Stesso appuntamento, tre account

L’operatore pagato dal Banco ha compilato una scheda con dati personali, contrattuali ed economici sintetici per il terzo trimestre 2026. Il Banco gli ha assegnato una richiesta M01 a Napoli e lo ha indicato come referente dell’appuntamento in presenza. Abbiamo usato tre sessioni HTTP separate nella demo locale con Docker Compose 5.6.1 e PostgreSQL 17.

| Lettura | Risultato |
| --- | --- |
| La OPT apre il dettaglio singolo | HTTP 200. I recapiti sono corretti. Mancano l’ID dell’account dell’operatore e i dati riservati della scheda. |
| La OPT consulta le richieste in blocco | HTTP 200. La voce coincide con il dettaglio singolo. |
| Il Banco e l’operatore consultano la pratica | Entrambi vedono l’identificativo dell’assegnatario corretto. |
| La OPT richiede la scheda personale con un ID valido | HTTP 403 con risposta vuota. |
| L’operatore e il Banco aprono la stessa scheda | HTTP 200 per entrambi. Trimestre e dati coincidono con quelli inseriti. |

## Differenza rispetto alla prima prova

Nel [primo collaudo su 87a3a48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/87a3a481fa452ff97599b0fa0d29822a19039b58) la risposta alla OPT conteneva l’ID personale nel campo `erogatoreAssegnatoId`. La [correzione](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/af531d126ce364dd7e85202e4d657174d3a9d6ba/src/main/java/it/unina/picus/richieste/web/RichiesteController.java#L100-L135) controlla il ruolo di chi legge per ogni pratica. Un [test di regressione](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/af531d126ce364dd7e85202e4d657174d3a9d6ba/src/test/java/it/unina/picus/richieste/web/RichiesteControllerTest.java#L589-L633) copre anche un elenco in cui la stessa OPT è richiedente per una pratica e assegnataria per un’altra.
