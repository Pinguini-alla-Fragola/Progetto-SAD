# QS-01A · Quali dettagli può consultare una OPT interpellata

**Soglia non raggiunta.** La [scheda QS-01A](../quality-scenarios/QS-01A-consultazione-richieste.md) richiede che la OPT interpellata possa leggere il dettaglio di R1. PICUS le mostra le informazioni necessarie per rispondere alla proposta di disponibilità. Il dettaglio completo diventa visibile con l’assegnazione. Le verifiche di riservatezza su R2 sono riuscite.

## Prova del 16 dicembre 2026

Due esecuzioni su database temporanei con dati sintetici, [PICUS 87a3a48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/docker-compose.demo.yml), profilo demo, Docker Compose 5.6.1, PostgreSQL 17 e migrazioni V96 e V3. Il client ha usato HTTP locale e sessioni distinte per ciascun ruolo. Nella seconda esecuzione, dalle 10:48 alle 10:49 italiane, abbiamo verificato anche la scadenza isolando la sessione dal riconoscimento del dispositivo.

La OPT titolare ha creato due richieste per la misura M01 a Napoli, entrambe per una persona. Il Banco le ha prese in carico e ha interpellato l’altra OPT solo per R1. Abbiamo confrontato i risultati con la stessa sessione di questa OPT, prima e dopo l’assegnazione.

| Azione | Risultato osservato | Rispetto alla scheda |
| --- | --- | --- |
| La OPT interpellata legge il contatto per R1 | HTTP 200 con i dati necessari per rispondere | Controllo del contatto riuscito |
| La stessa OPT apre il dettaglio di R1 prima dell’assegnazione | HTTP 403, corpo vuoto | La scheda richiede il dettaglio già in questa fase |
| La stessa OPT apre R2 | HTTP 403, corpo vuoto | Nessun dato di R2 restituito |
| La OPT titolare apre R2 | HTTP 200, pratica presa in carico | Lettura autorizzata riuscita |
| Dopo la disponibilità e l’assegnazione, la OPT interpellata ripete entrambe le letture | R1 restituisce HTTP 200, stato In programmazione. R2 restituisce ancora 403 senza dati | Accesso circoscritto alla pratica assegnata |
| A sessione scaduta, la OPT prova a riaprire R1 | HTTP 401, corpo vuoto | Nessun dato di R1 restituito |

Per la prova di scadenza il timeout locale era di un minuto. Con il riconoscimento del dispositivo attivo, l’inattività da sola aveva consentito una nuova lettura. Nella ripetizione il client ha mantenuto la sola sessione, senza riconoscimento persistente. La lettura autorizzata ha restituito 200 prima dell’attesa e 401 dopo 69 secondi di inattività.

## Decisione da prendere

Il [contratto del contatto](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/test/java/it/unina/picus/richieste/api/ContattiDisponibilitaAccessiTest.java#L37-L47) e le [regole di accesso](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/main/java/it/unina/picus/richieste/interno/dominio/RegoleAccessoRichiesta.java#L152-L171) distinguono la disponibilità dall’assegnazione. Va chiarito con il PO quale insieme di dati serva prima dell’assegnazione. Il conteggio della review applica il testo vigente della scheda e mantiene invariati i permessi.
