# Avvio da clone pulito e verifica del coordinamento

Il 16 dicembre 2026 abbiamo avviato PICUS con Docker Compose da un clone pulito del [commit 87a3a48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/87a3a481fa452ff97599b0fa0d29822a19039b58). **Entrambe le prove via API sono riuscite.** In un caso la OPT richiedente ha ritrovato l’appuntamento concordato. Nell’altro ha potuto leggere il rifiuto definitivo dopo due risposte negative.

## Ambiente di prova

Abbiamo usato Windows, Docker Compose 5.6.1, il [file Compose di base](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/docker-compose.yml) e il [profilo demo](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/docker-compose.demo.yml). Ogni prova è partita con volumi nuovi, credenziali temporanee e dati sintetici. Il client HTTP ha mantenuto sessioni separate per ciascun ruolo, con cookie e token CSRF propri.

| Controllo | Risultato osservato |
| --- | --- |
| Servizi | Database, RabbitMQ, webapp e servizio di Rendicontazione erano in esecuzione e risultavano `healthy`. Il Banco usava la Rendicontazione locale. |
| Persistenza | PostgreSQL 17 ospitava due database con migrazioni Flyway distinte. L’ultima versione applicata era V96 per `picus` e V3 per `rendicontazione`. |
| Accesso | La pagina `/login` ha restituito HTTP 200. Banco, OPT A e Operatore Demo hanno ricevuto HTTP 204 da `POST /api/auth/login`. |

## Appuntamento confermato

Nella prima prova, dalle 10:14:21 alle 10:15:17 ora italiana, la OPT A ha aperto una richiesta per la misura M01 a Napoli. Il server ha risposto con HTTP 201 e lo stato `CREATA`.

1. Il Banco ha ritrovato lo stesso identificativo in coda, preso in carico la pratica e interpellato l’Operatore Demo dello stesso comune.
2. L’operatore ha risposto `DISPONIBILE`. La pratica è rimasta in stato `PRESA_IN_CARICO` fino all’assegnazione.
3. Il Banco ha assegnato la pratica e confermato l’accordo in presenza. Lo stato è passato da `IN_PROGRAMMAZIONE` a `CONFERMATA`.
4. Banco, OPT e operatore hanno letto lo stesso esito. Corrispondevano anche erogatore, data, ora, luogo e recapiti del referente.

## Rifiuto definitivo

Nella seconda prova, dalle 10:15:19 alle 10:15:57, la OPT A ha inviato una nuova richiesta per la stessa misura a Napoli.

1. L’Operatore Demo ha rifiutato. Il Banco aveva ancora un candidato e il comando di rifiuto definitivo era disabilitato.
2. Il Banco ha interpellato la OPT B di un comune limitrofo. Dopo il secondo diniego lo storico mostrava entrambe le risposte e il Banco ha potuto registrare il rifiuto.
3. Banco e OPT A hanno trovato lo stato `RIFIUTATA`, senza assegnazione né appuntamento. La OPT A ha ritrovato la richiesta nell’elenco e la dicitura «Nessun erogatore disponibile» nella pagina HTML.

## Come ripetere la prova

Per l’avvio ordinario vale il [README aggiornato](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/087c7a70512a317f2e7e6ff9578592922b244df7/README.md#avvio-locale). Per riprodurre il collaudo, seguire le [istruzioni di avvio della versione provata](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/README.md#avvio-locale) in una copia isolata senza file `.env` preesistenti. Impostare le [variabili di prova](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/.env.example) con credenziali e chiavi temporanee. Solo per HTTP locale su `127.0.0.1:8080` usare `PICUS_COOKIE_SECURE=false`, come nel [profilo locale](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/docker-compose.mailpit.yml).

```console
docker compose --project-name picus-verifica-gr01 -f docker-compose.yml -f docker-compose.demo.yml up -d --build --wait --wait-timeout 210
```

Dopo l’inizializzazione degli account, caricare i [dati di coordinamento](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/scripts/db/demo-coordinamento.sql) nel solo database di prova, seguendo lo [script di avvio](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/scripts/demo_coordinamento.py). La [guida alla demo](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/087c7a70512a317f2e7e6ff9578592922b244df7/docs/reviews/demo-coordinamento.md) descrive i ruoli e i dati disponibili.

Il collaudo copre le API e, per il rifiuto, il contenuto della pagina HTML. Restano fuori dalla prova il percorso visivo nel browser e nell’app, le controproposte, HTTPS e l’inoltro alla Rendicontazione remota. I [risultati dei test automatici](risultati-test.md) e le [prove di usabilità](scenari-qualita.md) sono riportati separatamente.
