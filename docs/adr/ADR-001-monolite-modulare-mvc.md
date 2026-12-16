# ADR-001 · Una webapp Spring Boot suddivisa in moduli

- **Stato** Accettata
- **Data** 2026-11-07
- **Responsabile** @CapHello
- **Riferimenti** [#76](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/76) · [#77](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/77) · [#25](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/25) · [#28](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/28) · [#48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/48) · [#49](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/49) · [#51](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/51) · [#52](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/52)

## Decisione

**PICUS riunisce i moduli della webapp in una sola applicazione Spring Boot.** Ogni modulo
gestisce i propri dati e offre agli altri solo le operazioni pubbliche necessarie. Il team può
così individuare dove modificare una regola e quali funzioni ne risentono.

Le pagine sono generate sul server con Thymeleaf. La webapp usa PostgreSQL e aggiorna lo schema
all’avvio con Flyway. Un solo rilascio semplifica l’avvio, ma richiede di coordinare le
modifiche allo schema. Un guasto della webapp può coinvolgere più funzioni.

## Servizi separati

La [vista di deployment](../architecture/README.md#componenti-in-esercizio) mostra come si è
evoluta la scelta iniziale. La **webapp** continua a gestire l’accesso e può servire le schede
trimestrali con il modulo Monitoraggio. Se si attiva l’inoltro, il gateway invia le richieste
via HTTP al servizio di Rendicontazione. I due processi si scambiano eventi tramite RabbitMQ.
Anche la pagina di stato ha un processo autonomo.

Per il Monitoraggio si era valutata una prima separazione via gRPC. Il
[riepilogo in sola lettura proposto il 7 dicembre](ADR-019-riepilogo-trimestrale-grpc.md) resta
un’alternativa scartata. Il percorso in uso è descritto in
[ADR-014](ADR-014-rendicontazione-servizio-separato.md).

## Come collaborano i moduli

- **Server.** Ogni modulo espone i contratti Java nel package `api` e dichiara le proprie regole
  di accesso HTTP, comprese quelle per le impostazioni del Banco.
  [PR #335](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/335) ·
  [PR #339](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/339)
- **Browser.** Ogni pagina carica il proprio modulo JavaScript. Le sue parti comunicano tramite
  eventi e la pagina della richiesta carica la mappa solo quando serve. Questo riduce i download
  e richiede di mantenere coerenti gli eventi della pagina. Gli aggiornamenti dal server seguono
  [ADR-011](ADR-011-aggiornamenti-sse.md).
  [PR #340](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/340)

Nel package `interno` si rendono pubblici solo i tipi che servono ad altri package. Il livello
`web` può usare stati, regole e identificativi del proprio dominio. Per accedere ai dati passa
dai servizi, evitando di esporre le entità o di usare direttamente i repository.

## Controlli automatici

[ArchitetturaModuliTest](../../src/test/java/it/unina/picus/ArchitetturaModuliTest.java) usa
ArchUnit e si esegue anche con `./mvnw -Pfast test`. Le regole valgono anche per ogni nuovo
modulo o adattatore.

| Regola | Test |
| --- | --- |
| Le dipendenze fra moduli non formano cicli. | `moduliSenzaCicli` |
| Un modulo accede agli altri solo tramite le loro `api`. | `altriModuliSoloTramiteApi` |
| Il codice comune in `shared` è indipendente dai moduli e dall’applicazione. I percorsi HTTP dei moduli restano nei moduli. | `sharedIndipendenteDaiModuli`, `sharedSenzaPercorsiDeiModuli` |
| Il codice del registro in `shared.operazioni` è indipendente dal resto del progetto. | `operazioniSenzaAltroCodiceDelProgetto` |
| L’`api` può servire anche il `web` dello stesso modulo, come in Richieste. Non dipende da `interno`. | `apiSenzaInterno` |
| Il dominio resta indipendente da Spring, JPA, Hibernate, PDFBox e dai livelli di applicazione e persistenza. | `dominioSenzaFramework`, `dominioSenzaApplicazioneNePersistenza` |
| Il livello `web` può usare solo due parti di `interno`, `applicazione` e `dominio`. Persistenza e adattatori restano esclusi. | `webSoloApplicazioneEDominio` |
| Il codice di `interno` è indipendente dal `web`. | `internoSenzaWeb` |
| L’applicazione accede alla persistenza tramite interfacce del dominio. In Utenze le eccezioni esistenti sono in `src/test/resources/archunit-store`. Ogni nuova dipendenza diretta fa fallire il test. | `applicazioneSenzaNuovaPersistenza` |

## Vincoli di esercizio (una sola istanza)

La webapp richiede **una sola istanza**. Con due repliche, anche durante un rilascio, ogni
processo vedrebbe solo una parte delle connessioni, dei contatori e delle sessioni.

| Dati in memoria | Cosa cambiare per usare più istanze |
| --- | --- |
| Flussi SSE, limiti e chiusure alla revoca (`RegistroConnessioni`, `ChiusuraFlussiAccount`, `ChiusuraFlussiSessione`) | Distribuire i segnali fra le istanze, per esempio con `LISTEN/NOTIFY` di PostgreSQL, e coordinare limiti e chiusure. |
| Tentativi di accesso e richieste (`LimitatoreAccessi`, `LimitatoreRichieste`, `LimitatoreIngressiFilter`) | Condividere i contatori. |
| Sessioni Tomcat, sfide delle passkey e sblocco delle impostazioni del Banco | Usare Spring Session JDBC o indirizzare ogni sessione sempre alla stessa replica tramite il proxy. |

Le code degli avvisi email (`CodaAvvisiEmailJdbc`), degli inviti OPT
(`CodaInvitiImportazioneOpt`) e degli annullamenti per revoca (`CodaAnnullamentiRevoca`)
coordinano già il lavoro in PostgreSQL con `FOR UPDATE SKIP LOCKED`. Anche
`ConservazioneRegistro` si coordina sul database.
