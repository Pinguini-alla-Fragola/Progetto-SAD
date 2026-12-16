# ADR-001 · Architettura modulare dell’applicazione

- **Stato** Accettato
- **Data** 2026-11-07
- **Responsabile** @CapHello
- **Riferimenti** [#76](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/76) · [#77](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/77) · [#25](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/25) · [#28](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/28) · [#48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/48) · [#49](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/49) · [#51](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/51) · [#52](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/52) · [Viste tecniche](../architecture/README.md#diagrammi)

## Problema

PICUS gestisce utenze, richieste, catalogo, comunicazioni e monitoraggio. Il team deve poter modificare una funzionalità senza intervenire sull’intera applicazione.

## Decisione

L’applicazione principale è un monolite modulare sviluppato con **Spring Boot** secondo il modello MVC. Ogni modulo gestisce i propri dati e comunica con gli altri attraverso operazioni definite.

**Thymeleaf** genera le pagine, **PostgreSQL** conserva i dati e **Flyway** aggiorna la struttura del database.

La pagina di stato è un servizio indipendente. Anche la Rendicontazione può essere eseguita separatamente.

## Conseguenze

La struttura semplifica lo sviluppo e la distribuzione dell’applicazione principale. I moduli interni condividono le stesse risorse e vengono aggiornati insieme.

### Vincoli di esercizio (una sola istanza)

La webapp richiede una sola istanza perché conserva in memoria le sessioni, i contatori dei tentativi di accesso e le connessioni per gli aggiornamenti in tempo reale.
