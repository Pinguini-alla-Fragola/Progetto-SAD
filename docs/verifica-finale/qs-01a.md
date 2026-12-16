# QS-01A · Accesso della OPT alla singola richiesta

Il 16 dicembre 2026 la OPT interpellata ha letto i dati necessari per rispondere a R1. Con la stessa sessione ha ricevuto un diniego senza dati su R2. La prova ha raggiunto la [soglia di sicurezza](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/087c7a70512a317f2e7e6ff9578592922b244df7/docs/quality-scenarios/QS-01A-consultazione-richieste.md) sul [commit af531d1](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/af531d126ce364dd7e85202e4d657174d3a9d6ba) della [PR #733](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/733), chiusa senza integrazione in `main`.

## Le due richieste

La OPT B ha aperto due richieste per la misura M01 a Napoli. Il Banco le ha prese in carico e ha interpellato la OPT A solo per R1. Abbiamo usato dati sintetici e volumi nuovi nella demo locale con Docker Compose 5.6.1 e PostgreSQL 17.

| Verifica | Risposta del server |
| --- | --- |
| A apre R1 prima dell’assegnazione | HTTP 200 con ID della richiesta, codice e nome della misura, tipo di destinatario e comune. |
| A sostituisce l’ID di R1 con quello di R2 | HTTP 403 con risposta vuota. |
| A cerca entrambe le pratiche in blocco | Elenco vuoto. Il contatto consente solo la lettura singola. |
| B apre la propria richiesta R2 | HTTP 200 con stato *Presa in carico*. |
| Il Banco assegna R1 ad A e A ripete le letture | HTTP 200 per R1 in stato *In programmazione*. R2 restituisce ancora 403 senza dati. |
| A riapre R1 dopo 69 secondi di inattività, con scadenza a 60 secondi | HTTP 401 con risposta vuota. |

## Differenza rispetto alla prima prova

Su [87a3a48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/87a3a481fa452ff97599b0fa0d29822a19039b58) la OPT leggeva il contatto, ma riceveva 403 anche su R1. Nella [versione corretta](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/af531d126ce364dd7e85202e4d657174d3a9d6ba/src/main/java/it/unina/picus/richieste/interno/applicazione/ServizioConsultazioneRichieste.java#L112-L135) la risposta prima dell’assegnazione esclude descrizione, identità della OPT richiedente e dati dell’appuntamento. I [test di regressione](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/af531d126ce364dd7e85202e4d657174d3a9d6ba/src/test/java/it/unina/picus/richieste/api/ContattiDisponibilitaAccessiTest.java#L58-L105) verificano che il ritiro del contatto o il rifiuto della proposta interrompano anche questo accesso limitato.
