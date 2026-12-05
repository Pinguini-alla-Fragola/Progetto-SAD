# PICUS

Progetto di Software Architecture Design del gruppo **Pinguini alla Fragola**,
a.a. 2026/27, Università degli Studi di Napoli Federico II.

**Docente:** Prof. Anna Rita Fasolino.

PICUS è un’applicazione web per il Banco, le Organizzazioni Partner Territoriali (OPT) e gli operatori.
Le OPT inviano le richieste di misure di accompagnamento e ne seguono lo stato.
Il Banco prende in carico le richieste e contatta le OPT o gli operatori che possono erogare la misura.
Chi viene contattato indica la propria disponibilità e il Banco conferma gli appuntamenti.
L’applicazione è pensata anche per consentire al Banco di inviare comunicazioni alle OPT e agli operatori
e di raccogliere, per la rendicontazione, i conteggi trimestrali delle OPT e le schede degli operatori.

## Team

| Nome | GitHub | Scrum Role |
|------|--------|------------|
| Antonio Caprio *(Referente)* | [@CapHello](https://github.com/CapHello) | Product Owner |
| Gianluca Cinquegrana | [@giallo04](https://github.com/giallo04) | Developer |
| Salvatore Di Costanzo | [@salvatoredc04](https://github.com/salvatoredc04) | Scrum Master |
| Alessandro Fontana | [@AlessandroFontana04](https://github.com/AlessandroFontana04) | Developer |
| Christian Formicola | [@Darkessence97](https://github.com/Darkessence97) | Developer |
| Manuel Fornataro 🐧 | [@man-for04](https://github.com/man-for04) | Developer |
| Giovanni Fragola | [@giob22](https://github.com/giob22) | Developer |
| Roberta Giovengo 🍓 | [@bobby273](https://github.com/bobby273) | Developer |

## Documentazione

- [Indice della documentazione](docs/README.md)
- [Documento di progetto (PDF)](docs/Documentazione_SAD_2026.pdf)
- [Requisiti e modelli di analisi](docs/requirements/README.md)
- [Scenari di qualità](docs/quality-scenarios/README.md)
- [Architettura](docs/architecture/README.md)
- [Registro delle decisioni](docs/adr/README.md)
- [Review delle iterazioni](docs/reviews/README.md)
- [Regole di contribuzione](.github/CONTRIBUTING.md)

## 🏭 Project management

Il team usa Scrum e segue le storie, le attività e il loro avanzamento nel
[backlog su GitHub Projects](https://github.com/orgs/Pinguini-alla-Fragola/projects/2).

<!-- BURNDOWN:START — grafico dello sprint in corso, aggiornato ogni sera dal workflow "burndown"; non modificare il link -->
## 📉 Avanzamento dello sprint

![Burndown dello sprint in corso](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/raw/burndown-data/burndown-latest.svg)

*Il grafico si aggiorna ogni giorno. Gli sprint precedenti sono nel branch [`burndown-data`](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/tree/burndown-data).*
<!-- BURNDOWN:END -->

## Build e test

Per compilare PICUS ed eseguire i test, installa Java 25 e avvia Docker:
con un JDK diverso la build si ferma subito.
Poi apri il terminale nella cartella del progetto ed esegui il comando.

```bash
bash ./mvnw verify
```

Su Windows, in PowerShell, usa `.\mvnw.cmd verify`.

Per eseguire i test unitari contrassegnati con `@Tag("unit")` senza Docker,
usa `bash ./mvnw -Pfast test` oppure `.\mvnw.cmd -Pfast test`.

### Report di copertura

Genera il report JaCoCo con `bash ./mvnw -Pcoverage verify` oppure
`.\mvnw.cmd -Pcoverage verify` in PowerShell. Per applicare il tema PICUS,
esegui il comando seguente dopo Maven e apri `target/site/jacoco/index.html`.

```console
python scripts/applica_tema_jacoco.py target/site/jacoco
```

Su GitHub Actions il report viene generato automaticamente su `main`.
Per ottenerlo su un altro branch della repository, apri **Actions → Java CI →
Run workflow**, seleziona il branch e attiva **Genera il report JaCoCo**.
Il risultato è scaricabile come artefatto **copertura-java**, con lo stesso
tema dei Javadoc.

## Avvio locale

Copia [`.env.example`](.env.example) in `.env` e imposta la password del
database `PICUS_DB_PASSWORD`. Controlla i prerequisiti, la configurazione
Compose e la disponibilità della porta 8080 con Python 3.

```console
python scripts/doctor.py
```

Dalla cartella del progetto avvia PICUS con Docker Compose. È lo stack di
esercizio: non crea account di prova.

```bash
docker compose up --build
```

Con `COMPOSE_PROFILES=oscuramento`, già presente in `.env.example`, lo stack
avvia anche `picus-oscuramento`, che sostituisce i dati personali nelle
descrizioni delle richieste prima del salvataggio. La prima build scarica il
modello e richiede qualche minuto. Dettagli in
[Esercizio e trattamento dei dati](docs/esercizio-e-privacy.md#oscuramento-dei-dati-personali-nelle-descrizioni).

Le altre variabili di `.env.example` sono facoltative; il commento accanto a
ciascuna spiega quando serve.

### Primo account Banco

Su un'installazione nuova non esiste alcun account, e OPT e Operatori li
registra solo il Banco. Il primo account Banco nasce dalla variabile
`PICUS_BANCO_INIZIALE_EMAIL`, senza password nella configurazione.

1. In `.env` configura la posta (`PICUS_MAIL_HOST`, `PICUS_MAIL_USERNAME`,
   `PICUS_MAIL_PASSWORD` e l'indirizzo pubblico `PICUS_APP_BASE_URL`) e
   imposta `PICUS_BANCO_INIZIALE_EMAIL` con l'indirizzo del Banco.
2. Avvia lo stack con `docker compose up --build`. Se il database non ha
   ancora un account Banco, PICUS lo crea in attesa di attivazione e invia a
   quell'indirizzo il link di attivazione, valido 72 ore. Se un Banco esiste
   già, non crea nulla.
3. Apri il link, scegli la password e accedi da <http://localhost:8080/login>.
   Il primo accesso è riuscito se si apre l'area del Banco, da cui si
   registrano OPT e Operatori.
4. Togli `PICUS_BANCO_INIZIALE_EMAIL` da `.env`.

Il log di `picus-webapp` indica se il link è partito, senza riportare
l'indirizzo né il link. Se la posta non era configurata o l'invio non è
riuscito, correggi la configurazione, riavvia e chiedi un nuovo link con lo
stesso indirizzo dalla pagina di attivazione, <http://localhost:8080/attiva>.
Un indirizzo non valido o già usato da un account di un altro ruolo ferma
l'avvio. La demo ignora la variabile anche se resta in `.env`: il suo Banco è
l'account di prova.

### Demo con account di prova

Imposta in `.env` anche `PICUS_DEMO_PASSWORD` e aggiungi il file
`docker-compose.demo.yml`, che attiva il profilo `demo`.

```bash
docker compose -f docker-compose.yml -f docker-compose.demo.yml up --build
```

Apri <http://localhost:8080> e accedi con `banco@picus.test` e la password
che hai impostato in `PICUS_DEMO_PASSWORD`.

### Demo del coordinamento

Con Docker avviato, le due password in `.env` e porta 8080 libera, lancia la
demo dalla radice del repository. Il comando avvia PICUS con
`docker-compose.demo.yml` e i suoi account di prova in un progetto Compose
dedicato, poi carica i dati sintetici per il percorso dalla richiesta
all'accordo.

```console
python scripts/demo_coordinamento.py
```

Con `--mailpit` avvia anche Mailpit: le email di attivazione e recupero
password arrivano nella casella su <http://localhost:8025>.

Gli account, i passaggi della demo e i comandi per arrestarla sono nella
[guida al coordinamento](docs/reviews/demo-coordinamento.md).

## Diagrammi e release dello sprint

Dopo una modifica ai sorgenti dei diagrammi, rigenera le anteprime SVG
dalla radice del repository.

```console
python scripts/verifica_diagrammi.py --aggiorna
```

Per PlantUML aggiungi `--plantuml-jar "/percorso/plantuml.jar"`. La
[guida ai diagrammi](docs/architecture/README.md#aggiornare-le-anteprime-svg)
elenca i renderer richiesti e spiega come scegliere il commit di confronto.

Per preparare la bozza della release con JAR, PDF e note di rilascio, apri
**Actions → Prepara la release dello sprint → Run workflow**, seleziona
`main` e indica un tag già pubblicato. [Guida alla release](.github/SETUP.md#bozza-di-release-dello-sprint)
