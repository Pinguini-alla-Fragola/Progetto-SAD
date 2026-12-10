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

L’applicazione è semplice da avviare e rilasciare. I moduli condividono il rilascio, quindi le modifiche allo schema vanno coordinate e un guasto può coinvolgere più funzioni. Il monitoraggio è il primo candidato a diventare un servizio separato via gRPC.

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
