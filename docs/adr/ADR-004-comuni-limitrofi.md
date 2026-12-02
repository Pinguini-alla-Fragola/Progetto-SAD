# ADR-004 — Come PICUS decide quali comuni sono limitrofi

- **Stato** Proposta
- **Data di registrazione** 2026-12-03
- **Riferimenti** [Catalogo territoriale della Campania](../architecture/catalogo-territoriale-campania.md) · [Regole per la ricerca dell’erogatore](../requirements/regole-funzionali.md#richiesta-e-accordo)

## Problema

Il Banco deve poter cercare erogatori nei comuni vicini seguendo un criterio uguale per tutti.

## Decisione

Usiamo i confini ISTAT della Campania. Due comuni sono limitrofi quando condividono un tratto di confine. La ricerca parte dal comune della richiesta e poi considera quelli confinanti.

## Conseguenze

La regola è uguale per tutte le ricerche ed è verificabile dai dati del catalogo. La vicinanza amministrativa può differire dai tempi di viaggio.
