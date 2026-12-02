# ADR-008 — Chiudere le sessioni dopo una revoca o un cambio password

- **Stato** Proposta
- **Data di registrazione** 2026-12-03
- **Riferimenti** [Scenario di revoca](../quality-scenarios/QS-01C-revoca-sessione.md) · [Gestione delle sessioni](../esercizio-e-privacy.md#sessioni-dopo-il-cambio-della-password)

## Problema

Un account può essere revocato mentre qualcuno ha PICUS aperto. Anche dopo un cambio password, il browser può avere ancora una sessione aperta con le vecchie credenziali.

## Decisione

A ogni richiesta autenticata il server controlla che l’account sia ancora attivo e che le credenziali abbiano la stessa versione registrata all’accesso. Se l’account è stato revocato o la password è cambiata, chiude la sessione.

## Conseguenze

La revoca e il cambio password hanno effetto alla prima richiesta successiva. Questo richiede di consultare il dato aggiornato dell’account a ogni richiesta autenticata.
