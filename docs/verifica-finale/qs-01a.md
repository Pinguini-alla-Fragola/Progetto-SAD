# QS-01A · Accesso alla singola richiesta durante l’interpello

**Soglia raggiunta sul [commit af531d1](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/af531d126ce364dd7e85202e4d657174d3a9d6ba) della [PR #733](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/733).** Con la stessa sessione la OPT interpellata per R1 ha letto il dettaglio necessario per decidere sulla disponibilità e ha ricevuto un diniego senza dati su R2. La OPT titolare ha letto R2. Dopo la scadenza della sessione il tentativo su R1 ha restituito 401 senza dati.

## Dati visibili prima dell’assegnazione

Nella [prima verifica su 87a3a48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/411e2d6f149ca6483b63bd9e3ee358ae7cf08457/docs/verifica-finale/qs-01a.md) la lettura del contatto riusciva, ma aprire R1 per identificativo dava 403. La [scheda QS-01A](../quality-scenarios/QS-01A-consultazione-richieste.md) richiede che l’interpellato possa consultare R1. Le [regole funzionali](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/af531d126ce364dd7e85202e4d657174d3a9d6ba/docs/requirements/regole-funzionali.md#L34) circoscrivono questa consultazione ai dati minimi. La [nuova vista](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/af531d126ce364dd7e85202e4d657174d3a9d6ba/src/main/java/it/unina/picus/richieste/interno/applicazione/ServizioConsultazioneRichieste.java#L112-L135) espone solo cinque campi per un contatto a cui l’account può ancora rispondere.

| Dato | Campo |
| --- | --- |
| Riferimento della pratica | `richiestaId` |
| Misura proposta | `misuraId` e `nomeMisura` |
| Persona o nucleo | `tipoDestinatario` |
| Comune | `comuneCodice` |

La descrizione, l’identità della OPT titolare e i dati di appuntamento restano esclusi. La funzione interna per leggere la pratica completa e i permessi di annullamento conservano le regole precedenti.

## Replica del 16 dicembre 2026, ore 11:13–11:14 italiane

Profilo demo locale, Docker Compose 5.6.1, PostgreSQL 17, migrazioni V96 e V3, dati sintetici e volumi nuovi. La OPT titolare ha inviato due richieste M01 per una persona a Napoli. Il Banco ha preso in carico entrambe e ha interpellato l’altra OPT solo per R1. Abbiamo usato la stessa funzione HTTP di lettura per entrambe le pratiche.

| Controllo | Esito |
| --- | --- |
| L’interpellata apre R1 | HTTP 200. I cinque campi corrispondono alla pratica e al contatto. |
| La stessa sessione apre R2 | HTTP 403, corpo di zero byte. |
| L’interpellata richiede entrambe in blocco prima dell’assegnazione | Elenco vuoto. Il contatto consente solo la consultazione singola limitata. |
| La titolare legge R2 | HTTP 200. Identificativo e stato Presa in carico corretti. |
| Dopo la disponibilità e l’assegnazione di R1 | R1 restituisce HTTP 200 con la vista dell’assegnataria e stato In programmazione. R2 restituisce ancora 403 senza dati. |
| A sessione scaduta, l’assegnataria riapre R1 | HTTP 401, corpo di zero byte. |

Il timeout locale era di un minuto. Il client di prova ha mantenuto la sola sessione, senza riconoscimento persistente del dispositivo. L’ultima lettura autorizzata ha restituito 200 prima dell’attesa di 69 secondi. I [test di regressione](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/af531d126ce364dd7e85202e4d657174d3a9d6ba/src/test/java/it/unina/picus/richieste/api/ContattiDisponibilitaAccessiTest.java#L58-L105) controllano anche la revoca della vista minima dopo il ritiro del contatto o il rifiuto della proposta.
