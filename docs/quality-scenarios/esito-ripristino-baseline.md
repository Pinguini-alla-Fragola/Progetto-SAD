# Ripristino del database PICUS da backup

Il **7 dicembre 2026**, una OPT ha effettuato un nuovo accesso, consultato due pratiche recuperate e ricevuto conferma per un nuovo invio **12,07 secondi** dopo l’inizio del fermo simulato. La rilettura della nuova pratica e il controllo diretto sul database si sono conclusi a **12,30 secondi**. Entrambe le pratiche presenti al momento della copia e le loro tre transizioni sono state recuperate integralmente. [Scenario QS-05B](QS-05B-ripristino-da-backup.md)

## Condizioni di prova

Prova locale singola sulla [baseline `f97c624d`](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/tree/f97c624da9c50d6e9b0407c3e548533b11657f32). Il JAR è stato compilato dai sorgenti del commit con Java 25. Due container PostgreSQL 17.12 distinti hanno ospitato, in successione, origine e destinazione. Entrambi usavano un volume dati temporaneo in memoria e una porta su loopback. Il dump in formato custom, di 137.119 byte, è stato conservato sul filesystem dell’host, separato dal database di origine.

Il profilo demo ha creato gli account sintetici sul database sorgente. La OPT ha presentato via HTTP una richiesta per una persona e una per un nucleo di tre persone. Il Banco ha preso in carico la seconda. Prima del backup sono stati acquisiti il dettaglio restituito dalle API e tutte le colonne delle righe di `richieste` e `richieste_transizioni`, ordinate per identificativo.

## Procedura ed esiti

| Passo | Riscontro |
|---|---|
| Salvare il database con `pg_dump -Fc -U picus -d picus`. | Dump concluso in **0,25 s**. In quel momento erano presenti due pratiche, una `CREATA` e una `PRESA_IN_CARICO`. |
| Inviare una terza richiesta dopo il backup e controllarne la persistenza nell’origine. | La terza richiesta era presente prima del fermo. Costituisce il controllo del punto di ripristino. |
| Fermare e rimuovere il database di origine con i suoi dati temporanei, arrestare PICUS e avviare un nuovo PostgreSQL. | Il nuovo database conteneva zero tabelle nello schema `public` prima del ripristino. |
| Caricare il dump con `pg_restore --exit-on-error --single-transaction -U picus -d picus`. | Ripristino concluso in **0,19 s**. Presenti le **57 migrazioni Flyway fino alla V65**. Le due righe delle pratiche e le tre dello storico coincidevano su ogni colonna con le copie di confronto. La richiesta inviata dopo il backup era assente. |
| Riavviare lo stesso JAR sul database ripristinato, con il profilo predefinito. | `/actuator/health` ha restituito `UP` a **11,30 s** dal fermo. Il caricamento dei dati demo era disabilitato. |
| Effettuare un nuovo login OPT e consultare entrambe le pratiche. | Login HTTP **204**, dettagli HTTP **200**. Le due risposte, comprensive degli identificativi e dei rispettivi stati, coincidevano integralmente con i dettagli acquisiti prima del backup. Controllo concluso a **11,97 s** dal fermo. |
| Inviare una nuova richiesta e verificarne la lettura. | HTTP **201** a **12,07 s** dal fermo. La lettura HTTP e il controllo SQL hanno ritrovato il nuovo identificativo. Totale finale di tre pratiche, comprese le due ripristinate. |

Il cronometro è partito all’invocazione dell’arresto del database sorgente alle **16:31:12,716 CET**. Per l’età del punto di ripristino si prende l’inizio del dump come limite prudente: precedeva il fermo di **0,53 s al massimo**, arrotondando per eccesso. Le misure rientrano nelle soglie proposte da QS-05B di otto ore per riprendere l’operatività e 24 ore per l’età della copia.

La misura riguarda il monolite, un solo database e un dataset sintetico locale. Il volume dei dati, il trasferimento della copia, il recupero su un host di esercizio e la frequenza effettiva dei backup incidono sui tempi operativi. Il collaudo ha esercitato le API HTTP con una nuova sessione e protezione CSRF. La verifica grafica nel browser e il ripristino coordinato di più archivi hanno un perimetro distinto.
