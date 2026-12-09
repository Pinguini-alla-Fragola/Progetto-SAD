# ADR-018 · Verificare persistenza, sicurezza e copertura nella CI

- **Stato** Proposta
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #331](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/331) · [PR #333](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/333) · [PR #328](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/328) · [PR #347](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/347)

## Problema

Un database di prova diverso da quello di esercizio può mascherare errori nelle query e nei vincoli. I soli test Java lasciano scoperti i rischi delle dipendenze e la copertura del codice eseguito nel browser.

## Decisione

Le prove di persistenza usano PostgreSQL tramite Testcontainers. Maven esegue i test Java su JVM parallele con contesti isolati. CodeQL analizza il codice e OSV-Scanner verifica il grafo delle dipendenze Maven risolte. SonarQube Cloud riceve la copertura Java e il report LCOV per JavaScript.

## Conseguenze

Le verifiche esercitano il motore dati in uso e rendono consultabili risultati distinti per codice, dipendenze e copertura. La suite richiede Docker e risorse sufficienti per i processi paralleli. I risultati della scansione dipendono anche dai dati aggiornati sulle vulnerabilità.
