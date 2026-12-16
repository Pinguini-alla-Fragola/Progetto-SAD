# QS-02B · Dati dell’operatore visibili alla OPT richiedente

**Soglia non raggiunta sul commit [87a3a48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/docs/quality-scenarios/QS-02B-visibilita-dati-operatore.md).** La scheda trimestrale è protetta. Nel dettaglio della richiesta, oltre a nome, cognome e telefono, la OPT riceve anche `erogatoreAssegnatoId`, che coincide con l’identificativo dell’account personale dell’operatore assegnato. Il criterio limita a tre i dati dell’operatore ammessi nell’intera risposta.

## Prova del 16 dicembre 2026, ore 10:40–10:41 italiane

Ambiente locale isolato con Docker Compose 5.6.1, [profilo demo](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/docker-compose.demo.yml), PostgreSQL 17 e migrazioni V96 e V3. Il client HTTP usa tre sessioni separate per Banco, Operatore Demo e OPT A, su dati sintetici e volumi nuovi. Il servizio di rendicontazione è avviato e il percorso di monitoraggio usa il modulo locale.

1. Caricare i [dati di coordinamento](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/scripts/db/demo-coordinamento.sql). L’operatore interno del Banco invia la propria scheda per il terzo trimestre del 2026. La scheda contiene anagrafica, codice fiscale, luogo e data di nascita, contratto, livello, costo orario, figura professionale, ore e attività.
2. La OPT A invia una richiesta per la misura M01 a Napoli. Il Banco interpella l’operatore. Dopo la disponibilità, lo assegna e conferma l’accordo in presenza con lo stesso operatore come referente.
3. Confrontare tutti i campi del dettaglio restituito alla OPT con i dati della scheda e con l’account assegnato. Per le letture della scheda usare lo stesso URL `/api/monitoraggio/schede/{id}` nelle tre sessioni senza cambiare la scheda.

| Verifica | Risposta osservata | Esito |
| --- | --- | --- |
| OPT A legge il dettaglio della richiesta | HTTP 200. Stato confermato, data, ora, luogo e nome, cognome e numero di telefono corretti. Presente anche l’UUID dell’account dell’operatore. | Soglia non raggiunta |
| OPT A legge la scheda personale | HTTP 403, corpo di 0 byte. | Superata |
| Operatore legge la propria scheda | HTTP 200, stessa scheda, trimestre e dati inviati. | Superata |
| Banco legge la scheda dello stesso operatore | HTTP 200, stessa scheda, trimestre e dati inviati. | Superata |

La prova usa gli identificativi sintetici della richiesta `939fc2ca-1c1d-4956-b2ad-cf202640ac95` e della scheda `8671f454-a527-4b75-8a07-f327e36b8070`. L’ID ricevuto dalla OPT coincide con l’`accountId` del candidato selezionato dal Banco, `8df9b7ba-449f-42e9-8e55-c347ce400773`. Il confronto riguarda l’intera risposta HTTP. Dentro `accordo` compaiono soltanto `dataOra`, `luogo`, `nomeReferente`, `cognomeReferente` e `telefonoReferente`. Il campo aggiuntivo si trova al livello superiore.

Nel dettaglio destinato alla OPT non compaiono codice fiscale, email, dati di nascita, contratto, livello, costo, ore, attività o UUID della scheda. L’UUID aggiuntivo identifica l’account e non la pratica. La [proiezione del dettaglio](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/main/java/it/unina/picus/richieste/interno/applicazione/ProiezioniRichiesta.java#L84-L95) vi inserisce l’ID dell’erogatore e il [contratto della risposta](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/main/java/it/unina/picus/richieste/api/RichiesteApi.java#L93-L121) lo definisce come account assegnato. La [lettura della scheda per ID](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/main/java/it/unina/picus/monitoraggio/web/SchedeController.java#L88-L91) è distinta.

La verifica si chiude con un solo esito per QS-02B. Per superare la soglia attuale occorre omettere l’UUID dal dettaglio destinato alla OPT e ripetere i quattro casi.
