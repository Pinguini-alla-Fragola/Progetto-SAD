# ADR-008: Chiudere le sessioni dopo una revoca o un cambio password

- **Stato** Proposta
- **Data di registrazione** 2026-12-03
- **Riferimenti** [Scenario di revoca](../quality-scenarios/QS-01C-revoca-sessione.md) · [Gestione delle sessioni](../esercizio-e-privacy.md#sessioni-dopo-il-cambio-della-password)

## Problema

Un account può essere revocato mentre qualcuno ha PICUS aperto. Anche dopo un cambio password, il browser può avere ancora una sessione aperta con le vecchie credenziali.

## Decisione

A ogni richiesta autenticata il server controlla che l’account sia ancora attivo e che le credenziali abbiano la stessa versione registrata all’accesso. Se l’account è stato revocato o la password è cambiata, chiude la sessione.

## Conseguenze

La revoca e il cambio password hanno effetto alla prima richiesta successiva. Questo richiede di consultare il dato aggiornato dell’account a ogni richiesta autenticata.

## Durata della sessione e protezione degli ingressi

PICUS affianca alla scadenza per inattività una durata massima della sessione. Gli ingressi di autenticazione hanno anche limiti per indirizzo IP. I nuovi link di attivazione e recupero portano il token nel frammento dell’URL e la pagina lo trasmette al server con una richiesta POST. Questo riduce l’esposizione del token nei log degli accessi. Dietro un reverse proxy, il conteggio per IP dipende dalla configurazione degli inoltri fidati. [PR #330](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/330)
