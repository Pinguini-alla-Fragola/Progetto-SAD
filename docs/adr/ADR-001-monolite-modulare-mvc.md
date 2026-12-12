# ADR-001: Un’unica applicazione con moduli separati

- **Stato** Accettata
- **Data** 2026-11-07
- **Responsabile** @CapHello
- **Riferimenti** [#76](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/76) · [#77](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/77) · [#25](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/25) · [#28](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/28) · [#48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/48) · [#49](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/49) · [#51](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/51) · [#52](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/52)

## Problema

PICUS gestisce utenze, catalogo, richieste, comunicazioni e monitoraggio. Se questi moduli accedono liberamente ai dati l’uno dell’altro, diventa difficile capire dove cambiare una regola e quali funzioni ne risentono.

## Decisione

Distribuiamo una sola applicazione Spring Boot, con pagine generate sul server da Thymeleaf e un database PostgreSQL. Ogni modulo gestisce i propri dati. Gli altri moduli li usano solo tramite la sua interfaccia pubblica. Flyway aggiorna lo schema del database all’avvio. Le dipendenze tra moduli restano senza cicli.

## Conseguenze

L’applicazione è semplice da avviare e rilasciare. I moduli condividono il rilascio, quindi le modifiche allo schema vanno coordinate e un guasto può coinvolgere più funzioni. Nella decisione iniziale il monitoraggio era il primo candidato a diventare un servizio separato via gRPC.

La [vista di deployment](../architecture/README.md#componenti-in-esercizio) mostra la configurazione del 12 dicembre. Il gateway inoltra le richieste via HTTP quando è attiva la Rendicontazione remota. I due processi scambiano eventi tramite RabbitMQ. [ADR-014](ADR-014-rendicontazione-servizio-separato.md) · [Alternativa gRPC considerata il 7 dicembre](ADR-019-riepilogo-trimestrale-grpc.md)

## Applicazione ai confini dei moduli

Ogni modulo espone ai chiamanti solo i contratti Java di cui hanno bisogno e dichiara le proprie regole di accesso HTTP. ArchUnit controlla in build, tra le altre cose, i cicli tra moduli e i riferimenti ai package interni di un altro modulo. Così un nuovo chiamante può dipendere da un contratto circoscritto e una violazione dei confini emerge prima del rilascio. [PR #335](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/335) · [PR #339](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/339)

Nel browser ogni pagina ha un modulo JavaScript di ingresso. Le sue parti si coordinano con eventi espliciti e la vista della richiesta carica la mappa quando serve. Questo limita il codice scaricato dalle altre pagine e richiede di mantenere coerenti gli eventi tra i moduli della vista. Gli eventi dal server seguono l’[ADR-011](ADR-011-aggiornamenti-sse.md). [PR #340](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/340)

## Regole dei confini verificate in build

Le regole valgono per ogni modulo, anche per quelli aggiunti in seguito: nessuna elenca i moduli o gli adattatori per nome. Le controlla `ArchitetturaModuliTest`, che gira anche con `./mvnw -Pfast test`.

| Regola | Test |
| --- | --- |
| I moduli non formano cicli di dipendenze. | `moduliSenzaCicli` |
| Un modulo usa un altro modulo solo tramite la sua `api` (oltre a `shared`): mai il suo `web`, il suo `interno` o altri package. | `altriModuliSoloTramiteApi` |
| `shared` non dipende da alcun modulo né dall’applicazione e non conosce i percorsi delle API dei moduli: ognuno dichiara le proprie regole HTTP, comprese quelle delle impostazioni del Banco. | `sharedIndipendenteDaiModuli`, `sharedSenzaPercorsiDeiModuli` |
| `shared.operazioni`, kernel condiviso del registro delle operazioni, non dipende da altro codice del progetto. | `operazioniSenzaAltroCodiceDelProgetto` |
| L’`api` di un modulo non dipende dal suo `interno`. | `apiSenzaInterno` |
| Il dominio non dipende da Spring, JPA, Hibernate né PDFBox, né dagli strati applicazione e persistenza. | `dominioSenzaFramework`, `dominioSenzaApplicazioneNePersistenza` |
| Il `web` usa del proprio `interno` solo `applicazione` e `dominio`: persistenza e adattatori (`integrazioni`, `localizzazione`, `esportazione` e i prossimi) restano fuori. | `webSoloApplicazioneEDominio` |
| Lo strato `interno` non dipende dal `web`. | `internoSenzaWeb` |
| Lo strato applicazione usa la persistenza tramite porte del dominio. Le dipendenze dirette già presenti in utenze sono congelate (`src/test/resources/archunit-store`): ne falliscono solo di nuove. | `applicazioneSenzaNuovaPersistenza` |

Convenzioni che le regole presuppongono:

- **`api`** contiene i contratti tra moduli. Può fare anche da facciata del `web` dello stesso modulo, come in richieste, ma non espone tipi dell’`interno`.
- **`web`** può usare i tipi del proprio dominio come valori (stati, regole, identificativi), non le entità o i repository.
- **`interno`** espone `public` solo i tipi usati fuori dal proprio package; gli altri restano visibili solo nel package.

## Vincoli di esercizio: una sola istanza

PICUS gira come **un solo processo** dell’applicazione. Alcuni componenti tengono lo stato in memoria e funzionerebbero per istanza, senza errori visibili, se si avviasse una seconda replica (per esempio per un rilascio senza interruzione):

| Componente | Stato per processo | Cosa cambiare per più istanze |
| --- | --- | --- |
| Aggiornamenti SSE (`RegistroConnessioni`, `ChiusuraFlussiAccount`, `ChiusuraFlussiSessione`) | flussi aperti, limiti di connessione, chiusura alla revoca | segnali su un canale comune, per esempio `LISTEN/NOTIFY` di PostgreSQL ([ADR-011](ADR-011-aggiornamenti-sse.md)) |
| Limitatori di accesso e di richieste (`LimitatoreAccessi`, `LimitatoreRichieste`, `LimitatoreIngressiFilter`) | contatori dei tentativi | uno store condiviso dei contatori |
| Sessioni HTTP, con la sfida delle passkey e lo sblocco delle impostazioni del Banco | sessioni in memoria di Tomcat | Spring Session JDBC, oppure sticky session sul proxy |

Sono già sicuri con più istanze, perché si coordinano sul database: la coda degli avvisi email (`CodaAvvisiEmailJdbc`), la coda degli inviti dell’importazione delle OPT (`CodaInvitiImportazioneOpt`) e quella degli annullamenti per revoca (`CodaAnnullamentiRevoca`), tutte con `for update skip locked`, e la conservazione del registro delle operazioni (`ConservazioneRegistro`).
