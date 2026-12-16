# ADR-018 · Verificare persistenza, sicurezza e copertura nella CI

- **Stato** Proposta
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #331](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/331) · [PR #333](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/333) · [PR #328](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/328) · [PR #347](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/347)

## Decisione

La verifica automatica di ogni modifica distingue **comportamento del software,
rischi delle dipendenze e copertura dei test**. Una query che funziona con
un database di prova può fallire su PostgreSQL. Anche la sola copertura Java
lascerebbe fuori il codice eseguito dal browser.

| Domanda | Come si verifica |
| --- | --- |
| Le query e i vincoli funzionano sul motore in uso? | Maven esegue i test Java su JVM parallele con contesti isolati. Le prove di persistenza avviano PostgreSQL tramite Testcontainers. |
| La modifica introduce problemi nel codice o nelle librerie? | [CodeQL](../../.github/workflows/codeql.yml) analizza il codice. [OSV-Scanner](../../.github/workflows/dependency-review.yml) confronta le dipendenze effettivamente risolte da Maven nella PR e nel ramo di partenza. |
| Quale codice eseguono i test? | La [pipeline di verifica](../../.github/workflows/ci.yml) invia a SonarQube Cloud i report JaCoCo per Java e LCOV per JavaScript. |

## Come leggere i risultati

I test segnalano i comportamenti che differiscono dalle attese. La copertura
indica quali parti del codice sono state eseguite. Le scansioni dipendono
anche dall’aggiornamento dei dati sulle vulnerabilità note. Per ripetere
le prove di persistenza servono Docker e risorse sufficienti per i processi
paralleli.
