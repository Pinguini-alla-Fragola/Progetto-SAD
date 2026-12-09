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

La [vista di deployment corrente](../architecture/README.md#componenti-in-esercizio)
comprende anche il servizio di stato e il profilo di oscuramento. La
[proposta ADR-012](ADR-012-riepilogo-trimestrale-grpc.md) approfondisce il primo caso d'uso di Monitoraggio.

## Applicazione ai confini dei moduli

Ogni modulo espone ai chiamanti solo i contratti Java di cui hanno bisogno e dichiara le proprie regole di accesso HTTP. ArchUnit controlla in build, tra le altre cose, i cicli tra moduli e i riferimenti ai package interni di un altro modulo. Così un nuovo chiamante può dipendere da un contratto circoscritto e una violazione dei confini emerge prima del rilascio. [PR #335](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/335) · [PR #339](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/339)

Nel browser ogni pagina ha un modulo JavaScript di ingresso. Le sue parti si coordinano con eventi espliciti e la vista della richiesta carica la mappa quando serve. Questo limita il codice scaricato dalle altre pagine e richiede di mantenere coerenti gli eventi tra i moduli della vista. Gli eventi dal server seguono l’[ADR-011](ADR-011-aggiornamenti-sse.md). [PR #340](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/340)
