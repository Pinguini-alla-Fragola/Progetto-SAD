# ADR-003 · Controllo degli accessi e dei dati delle richieste

- **Stato** Accettato
- **Data** 2026-11-07
- **Responsabile** @giallo04
- **Riferimenti** [#76](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/76) · [#78](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/78) · [#25](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/25) · [#28](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/28) · [#48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/48) · [#49](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/49) · [#51](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/51) · [#52](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/52) · [#54](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/54) · [Accesso alle richieste](../quality-scenarios/QS-01A-consultazione-richieste.md) · [Dati degli assistiti](../quality-scenarios/QS-01D-identificativi-assistiti.md)

## Problema

Utenti con lo stesso ruolo possono avere responsabilità diverse sulle singole richieste. Inoltre, PICUS deve limitare la raccolta e la diffusione di dati personali.

## Decisione

Il server verifica il ruolo dell’utente e il suo coinvolgimento nella pratica prima di consentire ogni operazione.

PICUS accetta soltanto i campi previsti per la richiesta e restituisce a ciascun utente le informazioni necessarie per svolgere il proprio lavoro.

## Conseguenze

Le pratiche rimangono accessibili esclusivamente agli utenti autorizzati. Ogni nuova funzionalità deve rispettare le stesse regole di accesso e visibilità.
