# ADR-018 · Verifica automatica della qualità del software

- **Stato** Accettato
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #331](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/331) · [PR #333](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/333) · [PR #328](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/328) · [PR #347](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/347) · [Test e copertura](../../.github/workflows/ci.yml) · [CodeQL](../../.github/workflows/codeql.yml) · [Controllo delle dipendenze](../../.github/workflows/dependency-review.yml)

## Problema

Le modifiche al software possono introdurre errori, problemi di sicurezza o malfunzionamenti nelle funzionalità esistenti.

## Decisione

Il progetto utilizza **GitHub Actions** per eseguire automaticamente le verifiche durante lo sviluppo.

| Componente | Responsabilità |
| --- | --- |
| JUnit | Verifica del comportamento dell’applicazione Java. |
| Testcontainers | Esecuzione delle prove su PostgreSQL. |
| CodeQL | Analisi dei possibili problemi di sicurezza nel codice. |
| OSV-Scanner | Individuazione delle vulnerabilità note nelle dipendenze. |
| SonarQube Cloud | Analisi della qualità del codice e della copertura dei test. |

## Conseguenze

Il team può individuare numerosi problemi prima dell’integrazione delle modifiche. Le verifiche automatiche richiedono tempo e risorse e devono essere affiancate dalla revisione del codice.
