# ADR-002 · Gestione del ciclo di vita delle richieste

- **Stato** Accettato
- **Data** 2026-11-07, aggiornata il 2026-12-10
- **Responsabile** @salvatoredc04
- **Riferimenti** [#76](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/76) · [#29](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/29) · [#48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/48) · [#49](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/49) · [#51](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/51) · [#52](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/52) · [#54](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/54) · [Regole per richiesta e accordo](../altro/regole-funzionali.md#richiesta-e-accordo) · [Regole per annullare](../altro/regole-funzionali.md#matrice-di-annullamento)

## Problema

Una richiesta attraversa diverse fasi, dalla creazione alla definizione dell’appuntamento. Gestire separatamente lo stato della richiesta e quello dell’appuntamento potrebbe generare informazioni incoerenti.

## Decisione

PICUS mantiene un unico stato per ogni richiesta. Le operazioni disponibili dipendono dallo stato corrente e dai permessi dell’utente.

Il sistema utilizza il pattern **State** per organizzare le regole che determinano i passaggi tra gli stati e registra le variazioni della pratica.

## Conseguenze

Tutti gli utenti coinvolti consultano una situazione coerente. L’introduzione di nuove fasi richiede l’aggiornamento delle regole del ciclo di vita.

Anche il database controlla i passaggi registrati nello storico. Un nuovo passaggio richiede quindi, oltre alla modifica degli stati, una migrazione che aggiorni il vincolo `ck_richieste_transizioni_arco`.
