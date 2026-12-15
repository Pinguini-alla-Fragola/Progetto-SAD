# Avvio da clone pulito e verifica del coordinamento

**Esito del 15 dicembre 2026 · Avvio riuscito e percorsi di conferma e rifiuto verificati.** La prima prova è stata eseguita tra le 22:24 e le 22:25, ora italiana, sul [commit `bfc6814`](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/bfc68143f8f83b60ca103ffdc65c38766078c390). Il client ha eseguito richieste HTTP contro i servizi reali avviati con Docker Compose. Il risultato riguarda i percorsi descritti e la configurazione locale di questa prova.

## Ambiente e riproduzione

- Windows, Docker Compose v5.6.1, [stack base](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/docker-compose.yml) e [profilo demo](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/docker-compose.demo.yml). Accesso esclusivamente su `127.0.0.1:8080`. La prova ha usato il monitoraggio locale, senza selezionare l’inoltro remoto.
- Clone dal repository GitHub con fine riga LF, directory di lavoro pulita, nessun file `.env` preesistente. Progetto Compose isolato con volumi nuovi e valori di prova temporanei per database, RabbitMQ, utenze demo e chiavi interne. Le chiavi sono state generate per la sessione.
- Per l’avvio ordinario seguire il [README](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/README.md#avvio-locale). Per ripetere la verifica diretta impostare prima le variabili indicate nel [modello di configurazione](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/.env.example). Solo per la prova HTTP in loopback usare `PICUS_COOKIE_SECURE=false`, come nel [profilo locale Mailpit](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/docker-compose.mailpit.yml). Conservare i cookie sicuri in esercizio con HTTPS.

Il comando usato per costruire e attendere lo stack, da eseguire in una copia isolata con un nome di progetto libero, è il seguente.

```console
docker compose --project-name picus-verifica-gr01 -f docker-compose.yml -f docker-compose.demo.yml up -d --build --wait --wait-timeout 210
```

Dopo l’inizializzazione degli account, caricare la [fixture di coordinamento](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/scripts/db/demo-coordinamento.sql) esclusivamente nel database di prova, con `psql -X -U picus -d picus -v ON_ERROR_STOP=1`, come nel [launcher](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/scripts/demo_coordinamento.py). Per la procedura guidata consultare la [demo del coordinamento](../reviews/demo-coordinamento.md).

## Riscontri di avvio

| Controllo | Evidenza osservata |
| --- | --- |
| Disponibilità dei servizi | `picus-db`, `picus-broker`, `picus-webapp` e `picus-rendicontazione` risultano `healthy` e `running`. Il servizio di inizializzazione delle credenziali termina prima dell’avvio applicativo. |
| Persistenza | PostgreSQL 17, database distinti `picus` e `rendicontazione`. L’ultima migrazione riuscita in ciascuna tabella Flyway risulta rispettivamente V96 e V3. |
| Accesso | `GET /login` restituisce HTTP 200. Con sessioni separate per Banco, OPT A e Operatore Demo, `POST /api/auth/login` restituisce HTTP 204. |

Una prima prova con i cookie sicuri predefiniti aveva restituito HTTP 401 all’accesso del Banco. Il client HTTP locale non reinviava il cookie di sessione su una connessione in chiaro. La ripetizione con l’opzione locale prevista ha completato il percorso senza modifiche al codice. La prova non copre il rilascio HTTPS.

## Prova end-to-end con dati sintetici

La misura è M01, il comune è Napoli. Il client conserva un contenitore di cookie per ruolo e acquisisce il token CSRF delle rispettive sessioni. La pratica sintetica `05b8b920-2771-4a93-b2e2-f01d6859b818` identifica il caso nel verbale. La ripetizione genera un nuovo identificativo.

| Passaggio | Risultato atteso e osservato |
| --- | --- |
| La OPT A invia una richiesta per una persona | Risposta 201 e stato `CREATA`. Il Banco trova lo stesso identificativo nella coda. |
| Il Banco prende in carico la richiesta | Stato `PRESA_IN_CARICO`. Tra i candidati compare l’Operatore Demo nello stesso comune. |
| Il Banco interpella l’operatore | L’operatore riceve un contatto a cui può rispondere. Dopo la risposta `DISPONIBILE`, la pratica rimane in carico al Banco. |
| Il Banco assegna e conferma l’accordo in presenza | Prima `IN_PROGRAMMAZIONE`, poi `CONFERMATA`. |
| Il Banco riceve l’esito e OPT e operatore riaprono la richiesta | Coincidono stato, erogatore assegnato, data, ora, luogo e recapiti del referente di prova per tutti i ruoli coinvolti. |

## Prova end-to-end con esito di rifiuto

Su una nuova istanza con la stessa revisione e lo stesso profilo, il 15 dicembre dalle 22:28 alle 22:28 (ora italiana), la OPT A ha aperto la pratica sintetica `8a5bbc72-63d8-4744-b975-75b110b40c0e` per la misura M01 a Napoli.

1. L’Operatore Demo ha risposto di non essere disponibile. La pratica è rimasta in carico al Banco senza assegnazione né appuntamento. Il comando di rifiuto definitivo era ancora bloccato.
2. Il Banco ha interpellato OPT B nel comune limitrofo. Dopo il secondo diniego lo storico mostrava gli esiti e il comando di rifiuto definitivo era disponibile.
3. Il Banco ha registrato il rifiuto. Il controllo ha trovato lo stato `RIFIUTATA` senza accordo né assegnazione nel dettaglio di Banco e OPT A. La OPT A ha ritrovato la pratica nell’elenco e la dicitura «Nessun erogatore disponibile» nella pagina HTML.

## Limiti della verifica

Al termine di ciascuna prova sono stati rimossi i soli container, le reti e i volumi del progetto temporaneo. Il clone è rimasto pulito.

La verifica riguarda le API e, per il rifiuto, il contenuto della pagina HTML. Restano distinti il percorso visuale nel browser e nell’app, la controproposta, l’accessibilità, l’usabilità con persone e i profili opzionali. Ripetere la verifica sulla revisione comunicata per la review.
