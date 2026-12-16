# ADR-008 · Interruzione delle sessioni dopo la revoca o il cambio di password

- **Stato** Accettato
- **Data di registrazione** 2026-12-03
- **Riferimenti** [Scenario di revoca](../quality-scenarios/QS-01C-revoca-sessione.md) · [Gestione delle sessioni](../altro/esercizio-e-privacy.md#sessioni-dopo-il-cambio-della-password)

## Problema

Un account revocato o una password modificata potrebbero lasciare aperte sessioni precedentemente autorizzate.

## Decisione

PICUS utilizza **Spring Security** per verificare, a ogni operazione autenticata, che l’account sia ancora attivo e che le credenziali utilizzate per l’accesso siano valide.

Dopo una revoca o un cambio di password, le sessioni precedenti vengono invalidate alla prima operazione successiva.

## Conseguenze

Le vecchie sessioni non consentono ulteriori operazioni. Il sistema deve effettuare un controllo aggiuntivo durante l’utilizzo dell’applicazione.
