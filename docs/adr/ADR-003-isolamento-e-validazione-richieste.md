# ADR-003 — Chi può vedere una richiesta e quali dati può inviare

- **Stato** Accettata
- **Data** 2026-11-07
- **Responsabile** @giallo04
- **Riferimenti** [#76](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/76) · [#78](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/78) · [#25](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/25) · [#28](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/28) · [#48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/48) · [#49](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/49) · [#51](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/51) · [#52](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/52) · [#54](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/54) · [Accesso alle richieste](../quality-scenarios/QS-01A-consultazione-richieste.md) · [Dati degli assistiti](../quality-scenarios/QS-02A-identificativi-assistiti.md)

## Problema

Due OPT possono avere lo stesso ruolo e permessi diversi sulla stessa pratica. Serve anche evitare che il modulo raccolga dati come il nome o il codice fiscale dell’assistito.

## Decisione

Il server controlla per ogni richiesta il ruolo e il legame con la pratica. La OPT titolare, il Banco autorizzato e gli erogatori coinvolti vedono solo i dati che servono al loro compito. Il modulo accetta misura, tipo di destinatario, comune e una descrizione facoltativa. Un campo extra fa respingere l’intero invio.

## Conseguenze

I permessi dipendono dalla sessione e dai dati salvati. Risposte e log omettono i valori respinti. La descrizione va compilata senza dati identificativi. La gestione di eventuali identificativi nel testo libero resta da definire.
