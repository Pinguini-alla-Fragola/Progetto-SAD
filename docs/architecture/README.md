# Architettura

## Componenti in esercizio

Il [Compose principale](../../docker-compose.yml) avvia la webapp, il servizio
di Rendicontazione, PostgreSQL e RabbitMQ. Browser e app accedono alla webapp,
che gestisce sessioni, permessi, pagine Thymeleaf, API HTTP e aggiornamenti SSE.
Le viste del 15 dicembre 2026 descrivono anche la configurazione verificata il **16 dicembre**.

| Componente | Attivazione | Collegamento e dati |
| --- | --- | --- |
| Webapp | `picus-webapp` | Utenze, Catalogo, Richieste, Comunicazioni, Agenti e Registro usano il database `picus`. Aggiornamenti segnala ai client quali dati rileggere. [Flussi SSE](../adr/ADR-011-aggiornamenti-sse.md) |
| Rendicontazione | `PICUS_RENDICONTAZIONE_REMOTA=false` di default | Il modulo Monitoraggio serve le API localmente. Con `true` il gateway le inoltra a `picus-rendicontazione` via HTTP con JWT. Il servizio usa il database `rendicontazione`. [ADR-014](../adr/ADR-014-rendicontazione-servizio-separato.md) |
| Dati ed eventi | `picus-db` e `picus-broker` | PostgreSQL 17 ospita i due database. Ogni applicazione aggiorna il proprio schema tramite Flyway. RabbitMQ inoltra eventi su account, schede, rettifiche e completamento dei trimestri. |
| Oscuramento dati personali | Profilo Compose `oscuramento` e impostazione del Banco | La webapp chiama RizzoPII via HTTP sulla rete interna. Con la protezione attiva, un invio con descrizione riceve 503 se l'oscuratore è indisponibile. |
| Stato dei servizi | [Compose Stato](../../docker-compose.stato.yml), avviabile anche da solo | Interroga la webapp su `/actuator/health` e `/actuator/rendicontazione`, l’oscuratore via HTTP e la posta via SMTP se configurata. Conserva storico, incidenti e manutenzioni nel proprio volume. |
| Osservabilità | Profilo Compose `osservabilita` | Il servizio di Rendicontazione può inviare tracce e metriche via OTLP/HTTP al collettore di `picus-osservabilita`. |
| Posta | Server SMTP configurato, oppure [Mailpit per la demo](../../docker-compose.mailpit.yml) | La webapp consegna le email via SMTP. Per gli avvisi di Comunicazioni conserva coda ed esiti in PostgreSQL. |

### Consultazione del trimestre da parte del Banco

La configurazione del gateway stabilisce quale processo risponde a
`GET /api/monitoraggio/trimestri/{anno}/{trimestre}`. Se il servizio remoto è irraggiungibile, il gateway
restituisce 503. Il passaggio al percorso locale richiede il riallineamento dei
dati con le scritture sospese. [Inoltro HTTP](../../src/main/java/it/unina/picus/rendicontazioneremota/web/InoltroController.java) · [Sonda di Rendicontazione](../../src/main/java/it/unina/picus/rendicontazioneremota/web/SondaRendicontazione.java)

### Proprietà dei dati

La [matrice di proprietà dei dati](proprieta-dati.md) elenca scrittori, lettori
e dipendenze fra moduli. Il database PICUS a V96 ha 48 tabelle applicative
e 57 chiavi esterne, 29 delle quali tra moduli. Il database Rendicontazione
a V3 ha 10 tabelle e 2 chiavi esterne interne. I riferimenti agli account sono identificativi logici.

## Diagrammi

Il contesto mostra i ruoli e il percorso dal browser. CC-04 dettaglia il client MCP e il sito del fornitore. CC-01 e la vista di deployment descrivono i servizi e i canali principali.

- **CC-01.** Il container RizzoPII è facoltativo. Stato ha comunque una sonda preconfigurata per RizzoPII. La sonda SMTP si attiva quando è configurata la posta. [Configurazione delle sonde](../pagina-stato-servizi.md)
- **CC-03.** L’ultima scheda che fa scattare l’avviso è quella dell’ultimo operatore attivo. Le schede delle OPT sono indipendenti. Il servizio remoto segnala anche la riapertura di un trimestre.
- **Ricerca degli erogatori.** Nella seconda sequenza il Banco vede sia gli impegni confermati sia le pratiche da fissare. Per ordinare i candidati contano solo gli appuntamenti confermati con inizio da ora in poi. [Regole funzionali](../requirements/regole-funzionali.md)

| Diagramma | Anteprima | Descrizione |
| --- | --- | --- |
| System Context | ![System Context](diagrams/system-context/PICUS-System-Context.svg) | Confini di PICUS e soggetti che interagiscono con il sistema. |
| Flusso dell’architettura MVC | ![Flusso MVC](diagrams/architettura-mvc/PICUS-Architettura-MVC.svg) | Dalla richiesta del browser o dell’app alla risposta HTML, alle API o al servizio di Rendicontazione. |
| Module & Package View | ![Vista di moduli e package](diagrams/module-package-view/PICUS-Module-Package-View.svg) | Organizzazione dei moduli e dei package Java. |
| Deployment & Container View | ![Vista di deployment](diagrams/deployment-container-view/PICUS-Deployment-Container-View.svg) | Container e volumi sullo stesso host, con entrambi i profili opzionali e il servizio di stato. |
| CC-01 · Struttura runtime | ![Struttura runtime](diagrams/C%26C/Diagramma-C%26C.png) | Protocolli fra client, webapp, Rendicontazione, RabbitMQ, PostgreSQL, servizio di stato e servizi esterni. |
| CC-02 · Ingresso web e accesso ai dati | ![Ingresso web e accesso ai dati](diagrams/C%26C/Monolite-C%26C.png) | Passaggio delle richieste dal web ai moduli e accesso a PostgreSQL. |
| CC-03 · Collaborazioni tra componenti | ![Collaborazioni tra componenti](diagrams/C%26C/Collaborazioni-C%26C.png) | Collaborazioni dei moduli applicativi, inclusa la notifica al Banco quando tutti gli operatori attivi hanno inviato la scheda. |
| CC-04 · Assistenti AI | ![Assistenti AI](diagrams/C%26C/Assistenti-C%26C.png) | Collegamento degli assistenti AI con MCP e OAuth 2.1 e componenti che gli strumenti usano per conto dell’account. |
| Rendicontazione · Consultazione del trimestre | ![Consultazione del trimestre](diagrams/rendicontazione/PICUS-Consultazione-Trimestre.svg) | Percorso locale, inoltro via gateway e risposta al Banco in caso di guasto del servizio. |
| Walking skeleton 1 · Accesso e invio | ![Accesso e invio](diagrams/walking-skeleton/01-accesso-invio/PICUS-Walking-Skeleton.png) | Accesso della OPT e invio di una richiesta. |
| Walking skeleton 2 · Presa in carico e contatto | ![Presa in carico e contatto](diagrams/walking-skeleton/02-presa-in-carico/PICUS-Walking-Skeleton-2-Presa-in-carico.png) | Presa in carico, ricerca e contatto degli erogatori. |
| Walking skeleton 3 · Risposta e assegnazione | ![Risposta e assegnazione](diagrams/walking-skeleton/03-assegnazione/PICUS-Walking-Skeleton-3-Assegnazione.png) | Risposta dell’erogatore e assegnazione della richiesta. |
| Walking skeleton 4 · Conferma o rifiuto | ![Conferma o rifiuto](diagrams/walking-skeleton/04-esito/PICUS-Walking-Skeleton-4-Esito.png) | Conferma dell’appuntamento o rifiuto della richiesta. |
| Stati della richiesta | ![Stati della richiesta](diagrams/stati-richiesta/PICUS-Stati-Richiesta.svg) | Stati della richiesta e passaggi da uno stato all’altro. |
| Schema ER PostgreSQL | ![Schema ER](diagrams/schema-er/PICUS-Schema-ER.svg) | Tabelle e chiavi esterne del database PICUS a V96. |
| Schema ER · Catalogo | ![Schema ER del catalogo](diagrams/schema-er/PICUS-Schema-ER-catalogo.svg) | Colonne e chiavi di comuni, adiacenze, misure, offerte e fasce orarie delle OPT. |
| Schema ER · Utenze | ![Schema ER delle utenze](diagrams/schema-er/PICUS-Schema-ER-utenze.svg) | Colonne e chiavi di account, profili, consensi, token e inviti. |
| Schema ER · Richieste | ![Schema ER delle richieste](diagrams/schema-er/PICUS-Schema-ER-richieste.svg) | Colonne e chiavi delle richieste, dello storico dei cambi di stato, dei contatti di disponibilità e della coda degli annullamenti dopo la revoca. |
| Schema ER · Comunicazioni | ![Schema ER delle comunicazioni](diagrams/schema-er/PICUS-Schema-ER-comunicazioni.svg) | Colonne e chiavi di comunicazioni, destinatari, allegati e avvisi operativi. |
| Schema ER · Monitoraggio locale | ![Schema ER del monitoraggio](diagrams/schema-er/PICUS-Schema-ER-monitoraggio.svg) | Schede trimestrali, figure professionali con le ore dichiarate e finestre di rettifica nel database della webapp. |
| Schema ER · Eventi | ![Schema ER degli eventi](diagrams/schema-er/PICUS-Schema-ER-eventi.svg) | Eventi in uscita e messaggi ricevuti dalla webapp. |
| Schema ER · Rendicontazione | ![Schema ER della Rendicontazione](diagrams/schema-er/PICUS-Schema-ER-rendicontazione.svg) | Database del servizio a V3, con schede, compilatori, stato del trimestre e scambio di eventi. |
| Schema ER · Assistenti AI | ![Schema ER degli assistenti](diagrams/schema-er/PICUS-Schema-ER-agenti.svg) | Configurazione, client ammessi, ruoli, chiavi, tentativi, collegamenti e azioni. |
| Schema ER · Registro | ![Schema ER del registro](diagrams/schema-er/PICUS-Schema-ER-registro.svg) | Account, ruolo, istante ed esito del comando registrato. |

### Aggiornare le anteprime SVG

Installa Python 3 con Pillow e i renderer per i formati che modifichi.
Graphviz (`dot`) e Mermaid CLI (`mmdc`) devono essere nel `PATH`.
Per PlantUML, usa Java 25 e indica il percorso del JAR. Le versioni sono
riportate nel [workflow dei diagrammi](../../.github/workflows/diagrams.yml).

```console
python scripts/verifica_diagrammi.py --aggiorna --plantuml-jar "/percorso/plantuml.jar"
```

Il comando rigenera gli SVG delle sorgenti nuove o modificate rispetto
all'antenato comune con `origin/main`. Senza quel riferimento confronta i file
di lavoro con `HEAD`. Usa `--base` per scegliere un altro commit e ometti
`--plantuml-jar` se hai modificato solo diagrammi Mermaid o DOT.

## Stati della richiesta

Il diagramma segue il ciclo definito in [ADR-002](../adr/ADR-002-ciclo-di-vita-richiesta.md).
Sulle frecce, le parentesi prima del comando indicano chi può eseguirlo e
a quali condizioni. Le parentesi dopo il comando indicano il risultato.

| Da | Comando | Chi lo esegue e a quali condizioni | Esito |
| --- | --- | --- | --- |
| Avvio | `invia()` | OPT titolare, con un invio valido | Creata, in coda |
| Creata | `prendiInCarico()` | Banco | Presa in carico, ricerca aperta |
| Presa in carico | `assegnaErogatore()` | Banco, dopo una risposta positiva | In programmazione |
| In programmazione | `confermaAccordo()` | Banco, con accordo completo | Confermata, dettagli immutabili |
| Presa in carico | `rifiutaRichiesta()` | Banco, con esito negativo per ogni opzione, remoto incluso se compatibile, e nessun contatto in attesa | Rifiutata, nessun erogatore disponibile |
| In programmazione | `rifiutaRichiesta()` | Banco, con accordo impraticabile e nessun contatto in attesa | Rifiutata, nessun erogatore disponibile |
| Creata, Presa in carico, In programmazione, Confermata, Rifiutata | `annullaRichiesta()` | Banco, OPT titolare o erogatore assegnato. Il motivo è facoltativo solo da Creata | Annullata, dettagli conservati |
| In programmazione, Confermata | `annullaPerRevocaErogatore()` | Sistema, alla revoca dell’account dell’erogatore assegnato | Annullata, motivo registrato |

L’annullamento è previsto dalla [#54](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/54).
La [matrice](../requirements/regole-funzionali.md#matrice-di-annullamento)
riporta le autorizzazioni per ciascun ruolo.

Per rigenerare PNG e SVG dal [sorgente DOT](diagrams/stati-richiesta/PICUS-Stati-Richiesta.dot),
eseguire dalla radice del progetto con Graphviz nel `PATH`.

```powershell
$stati = 'docs/architecture/diagrams/stati-richiesta/PICUS-Stati-Richiesta'
dot -Tpng "$stati.dot" -o "$stati.png"
dot -Tsvg -Gdpi=72 "$stati.dot" -o "$stati.svg"
$svg = (Get-Content -LiteralPath "$stati.svg" -Raw -Encoding UTF8) -replace '<svg width="[\d.]+pt" height="[\d.]+pt"', '<svg width="100%"'
[IO.File]::WriteAllText((Resolve-Path -LiteralPath "$stati.svg").Path, $svg)
```

## Javadoc

Il [Javadoc di PICUS](https://pinguini-alla-fragola.github.io/Progetto-SAD/) documenta i package e le classi Java.
