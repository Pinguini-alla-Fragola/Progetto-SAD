<h1 style="text-align: center;">PICUS</h1>

<p style="text-align: center;">
  <img src="docs/assets/picus-logo.svg" alt="Logo di PICUS, un pinguino con una fragola" width="116" height="116">
</p>

<p style="text-align: center;">
  <a href="https://sonarcloud.io/dashboard?id=Pinguini-alla-Fragola_Progetto-SAD"><img src="https://sonarcloud.io/api/project_badges/measure?project=Pinguini-alla-Fragola_Progetto-SAD&amp;metric=alert_status" alt="Quality Gate Status"></a>
  <a href="https://sonarcloud.io/dashboard?id=Pinguini-alla-Fragola_Progetto-SAD"><img src="https://sonarcloud.io/api/project_badges/measure?project=Pinguini-alla-Fragola_Progetto-SAD&amp;metric=reliability_rating" alt="Reliability Rating"></a>
  <a href="https://sonarcloud.io/dashboard?id=Pinguini-alla-Fragola_Progetto-SAD"><img src="https://sonarcloud.io/api/project_badges/measure?project=Pinguini-alla-Fragola_Progetto-SAD&amp;metric=security_rating" alt="Security Rating"></a>
  <a href="https://sonarcloud.io/dashboard?id=Pinguini-alla-Fragola_Progetto-SAD"><img src="https://sonarcloud.io/api/project_badges/measure?project=Pinguini-alla-Fragola_Progetto-SAD&amp;metric=sqale_rating" alt="Maintainability Rating"></a>
  <a href="https://sonarcloud.io/dashboard?id=Pinguini-alla-Fragola_Progetto-SAD"><img src="https://sonarcloud.io/api/project_badges/measure?project=Pinguini-alla-Fragola_Progetto-SAD&amp;metric=coverage" alt="Coverage"></a>
  <a href="https://sonarcloud.io/dashboard?id=Pinguini-alla-Fragola_Progetto-SAD"><img src="https://sonarcloud.io/api/project_badges/measure?project=Pinguini-alla-Fragola_Progetto-SAD&amp;metric=ncloc" alt="Lines of Code"></a>
</p>

---

Progetto di Software Architecture Design del gruppo **Pinguini alla Fragola**,
a.a. 2026/27, Università degli Studi di Napoli Federico II.

**Docente** · Prof. Anna Rita Fasolino.

PICUS è un’applicazione web per il Banco, le Organizzazioni Partner Territoriali (OPT) e gli operatori.
Le OPT inviano le richieste di misure di accompagnamento e ne seguono lo stato.
Il Banco prende in carico le richieste e contatta le OPT o gli operatori che possono erogare la misura.
Chi viene contattato indica la propria disponibilità e il Banco conferma gli appuntamenti.
Il Banco invia comunicazioni alle OPT e agli operatori, ne consulta i riscontri e raccoglie i conteggi
trimestrali delle OPT e le schede degli operatori. Il registro delle operazioni permette al Banco
di consultare gli esiti dei comandi e delle chiamate degli assistenti AI collegati.
La Rendicontazione può essere gestita dalla webapp o dal servizio
dedicato. La pagina pubblica di stato ha un proprio servizio. [Moduli e deployment](docs/architecture/README.md)

## Team

| Nome | GitHub | Scrum Role |
|------|--------|------------|
| Antonio Caprio *(Referente)* | [@CapHello](https://github.com/CapHello) | Product Owner |
| Gianluca Cinquegrana | [@giallo04](https://github.com/giallo04) | Developer |
| Salvatore Di Costanzo | [@salvatoredc04](https://github.com/salvatoredc04) | Scrum Master |
| Alessandro Fontana | [@AlessandroFontana04](https://github.com/AlessandroFontana04) | Tester|
| Christian Formicola | [@Darkessence97](https://github.com/Darkessence97) | Tester |
| Manuel Fornataro 🐧 | [@man-for04](https://github.com/man-for04) | Tester |
| Giovanni Fragola | [@giob22](https://github.com/giob22) | Developer |
| Roberta Giovengo 🍓 | [@bobby273](https://github.com/bobby273) | Tester |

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
Linux:
bash ./mvnw verify

Windows Powershell:
.\mvnw.cmd verify
```

Per eseguire senza Docker tutti i test che non sono contrassegnati con `@Tag("integrazione")`,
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

Installa Python 3.10 o successivo e avvia Docker con Docker Compose. Copia
[`.env.example`](.env.example) in `.env` e imposta le password senza le
quali Docker Compose non avvia lo stack:

- `PICUS_DB_PASSWORD`, del database di PICUS;
- `PICUS_DEMO_PASSWORD` per usare gli account di prova;
- `PICUS_IMPOSTAZIONI_PASSWORD` per l'accesso alle impostazioni del Banco;
- `RENDICONTAZIONE_DB_PASSWORD`, del database del servizio di Rendicontazione;
- `PICUS_BROKER_PASSWORD`, di RabbitMQ, il broker degli eventi.

Tutte le password devono essere di almeno 12 caratteri. Le ultime due vanno scritte solo con lettere e cifre.

Dalla radice del progetto, esegui:

```console
python scripts/demo_coordinamento.py
```

Dal menu scegli tra production (esercizio) e demo. In modalità demo puoi aggiungere
Mailpit e la simulazione Campania (con i dati fittizi).
Il comando stampa i controlli di Docker, della configurazione e delle porte prima
di avviare PICUS su <http://localhost:8080>. La barra mostra le fasi completate.
Quando hai finito, premi Invio nel terminale per arrestare lo stack e conservare
i dati. Per eseguire solo i controlli dello stack di esercizio, usa
`python scripts/doctor.py --esercizio --solo-avvio`.

Oltre alle password di Compose, il controllo di esercizio verifica
l’indirizzo pubblico HTTPS, il mittente se usi la posta, la password delle
impostazioni, la chiave delle impronte e le due chiavi degli assistenti AI.
I nomi delle variabili e i requisiti sono in [`.env.example`](.env.example).
Se Docker ha meno di 10 GiB liberi o il controllo non riesce a misurarli,
compare un avviso. Puoi comunque proseguire.

Su un server puoi avviare direttamente lo stack di esercizio con
`docker compose up -d --build` e arrestarlo con `docker compose --profile "*" down`.

PICUS va eseguito come una sola istanza: aggiornamenti in tempo reale, limiti
di accesso e sessioni vivono nella memoria del processo (vedi i
[vincoli di esercizio](docs/adr/ADR-001-monolite-modulare-mvc.md#vincoli-di-esercizio-una-sola-istanza)).

Consulta la [guida alla demo](docs/reviews/demo-coordinamento.md) per gli account,
le opzioni e l’arresto dei servizi, o la [guida al primo account Banco](docs/esercizio-e-privacy.md#primo-account-banco)
per configurare lo stack di esercizio.

