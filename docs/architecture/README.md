# Architettura

## Componenti in esercizio

La webapp Spring Boot serve le pagine Thymeleaf e le API HTTP. Utenze, Catalogo,
Richieste, Comunicazioni, Monitoraggio e Registro operazioni condividono il processo
e il database PostgreSQL. Il package `shared` raccoglie tipi e infrastruttura comuni.
Le API Java definiscono i confini logici. Alcune operazioni condividono anche la
transazione, per esempio la conferma di un accordo e il controllo dell'erogatore.

| Componente | Attivazione | Collegamento e dati |
| --- | --- | --- |
| Webapp e PostgreSQL | [Compose principale](../../docker-compose.yml) | Browser → webapp via HTTP(S), webapp → PostgreSQL via JDBC. Flyway applica le migrazioni. |
| Oscuramento dati personali | Profilo Compose `oscuramento` e impostazione del Banco | La webapp chiama RizzoPII via HTTP sulla rete interna. Con la protezione attiva, un invio con descrizione riceve 503 se l'oscuratore è indisponibile. |
| Stato dei servizi | [Compose Stato](../../docker-compose.stato.yml), avviabile anche da solo | Pagina e JSON via HTTP. Il servizio interroga gli endpoint di salute e, se configurato, SMTP. Conserva incidenti e storico nel proprio volume. |
| Posta | Server SMTP configurato, oppure [Mailpit per la demo](../../docker-compose.mailpit.yml) | La webapp consegna le email via SMTP. Per gli avvisi di Comunicazioni conserva coda ed esiti in PostgreSQL. |

La voce **Rendicontazione** della [pagina di stato](../pagina-stato-servizi.md)
interroga per impostazione predefinita lo stesso endpoint di salute della webapp.
Il riepilogo trimestrale del Banco usa il modulo Monitoraggio. La
[proposta gRPC](../adr/ADR-011-riepilogo-trimestrale-grpc.md) descrive un possibile
rilascio successivo e i criteri per deciderlo.

La [matrice di proprietà dei dati](proprieta-dati.md) elenca scrittori, lettori
e dipendenze fra moduli. Sullo schema V65 verificato in PostgreSQL 17 ci sono
37 tabelle applicative e 46 chiavi esterne. Di queste, 22 attraversano un confine
di modulo.

## Diagrammi

### Viste del sistema

<details>
<summary>Contesto di sistema</summary>

![Utenti, confine PICUS e servizi collegati](diagrams/system-context/PICUS-System-Context.svg)

Il tratteggio indica le integrazioni opzionali o attive su configurazione.

</details>

<details>
<summary>Deployment e container</summary>

![Reverse proxy, container, volumi e sonde di stato](diagrams/deployment-container-view/PICUS-Deployment-Container-View.svg)

Stato può girare su un host distinto. La sonda della rendicontazione usa
l’endpoint della webapp nell’assetto predefinito. Il tratteggio indica
i collegamenti opzionali o attivi su configurazione.

</details>

<details>
<summary>Flusso di una richiesta MVC</summary>

![Sequenza dal browser alla risposta HTML o JSON](diagrams/architettura-mvc/PICUS-Architettura-MVC.svg)

</details>

<details>
<summary>Moduli e package Java</summary>

![Sei moduli e package shared sotto it.unina.picus](diagrams/module-package-view/PICUS-Module-Package-View.svg)

I package `web` contengono ingressi HTTP, `api` definisce i contratti
pubblici e `interno` contiene implementazione e persistenza. In
`richieste.interno` i package di applicazione, dominio e persistenza sono
distinti. Gli import Java tra moduli passano per le API pubbliche.

| Modulo che importa | API importate |
| --- | --- |
| Catalogo, Comunicazioni e Registro | Utenze |
| Monitoraggio e Richieste | Catalogo, Comunicazioni e Utenze |

</details>

### Componenti e connettori

<details>
<summary>CC-01 · Struttura runtime</summary>

![Processi, protocolli e archivi in esercizio](diagrams/C%26C/Diagramma-C%26C.svg)

</details>

<details>
<summary>CC-02 · Ingresso web e persistenza</summary>

![Filtri e controller, sei moduli e accesso al database comune](diagrams/C%26C/Monolite-C%26C.svg)

</details>

<details>
<summary>CC-03 · Collaborazioni tra moduli</summary>

![Chiamate Java ed evento di revoca](diagrams/C%26C/Collaborazioni-C%26C.svg)

Comunicazioni invoca `DestinatariAvvisi`, implementata da Richieste.
Utenze invoca `RiferimentiCatalogo`, implementata da Catalogo. Monitoraggio
chiede di registrare l’avviso al Banco nella stessa transazione dell’ultima
scheda prevista per il trimestre.

</details>

### Persistenza PostgreSQL

![Dipendenze tra i moduli e conteggio delle chiavi esterne su V65](diagrams/schema-er/PICUS-Schema-ER.svg)

Ogni freccia va dal modulo che contiene le FK al modulo referenziato.
I dettagli omettono il prefisso ripetuto nelle tabelle del modulo e mostrano
chiavi e campi utili per leggere le relazioni. La
[matrice di proprietà dei dati](proprieta-dati.md#relazioni-tra-proprietari)
spiega la notazione e rimanda alle migrazioni per le definizioni complete.

- [Catalogo](diagrams/schema-er/PICUS-Schema-ER-catalogo.svg)
- [Utenze](diagrams/schema-er/PICUS-Schema-ER-utenze.svg)
- [Richieste](diagrams/schema-er/PICUS-Schema-ER-richieste.svg)
- [Comunicazioni](diagrams/schema-er/PICUS-Schema-ER-comunicazioni.svg)
- [Monitoraggio](diagrams/schema-er/PICUS-Schema-ER-monitoraggio.svg)
- [Registro](diagrams/schema-er/PICUS-Schema-ER-registro.svg)

### Flussi applicativi

- [Walking skeleton 1 · Accesso e invio](diagrams/walking-skeleton/01-accesso-invio/PICUS-Walking-Skeleton.png)
- [Walking skeleton 2 · Presa in carico e contatto](diagrams/walking-skeleton/02-presa-in-carico/PICUS-Walking-Skeleton-2-Presa-in-carico.png)
- [Walking skeleton 3 · Risposta e assegnazione](diagrams/walking-skeleton/03-assegnazione/PICUS-Walking-Skeleton-3-Assegnazione.png)
- [Walking skeleton 4 · Conferma o rifiuto](diagrams/walking-skeleton/04-esito/PICUS-Walking-Skeleton-4-Esito.png)
- [Stati della richiesta](#stati-della-richiesta)
- [Sequenza del riepilogo trimestrale via gRPC proposto](../adr/ADR-011-riepilogo-trimestrale-grpc.md#sequenza-di-lettura-e-guasto)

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

![Stati e transizioni della richiesta](diagrams/stati-richiesta/PICUS-Stati-Richiesta.svg)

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
