# ADR-013 · Accesso persistente sui dispositivi personali

- **Stato** Accettato
- **Data di registrazione** 2026-12-11
- **Riferimenti** [#532](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/532) · [#518](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/518) · [ADR-008](ADR-008-chiusura-sessioni-revoca-password.md) · [ADR-011](ADR-011-aggiornamenti-sse.md) · [OWASP Session Management](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html)

## Problema

Gli utenti che utilizzano frequentemente PICUS devono poter accedere rapidamente all’applicazione senza reinserire continuamente le credenziali.

## Decisione

Dopo un accesso riuscito, PICUS riconosce il dispositivo per un periodo di **30 giorni**, rinnovato al successivo ripristino dell’accesso.

L’utente può interrompere l’accesso automatico tramite la funzione di uscita. Anche la revoca dell’account e il cambio di password interrompono gli accessi precedenti.

## Conseguenze

L’utilizzo quotidiano risulta più semplice. Sui dispositivi condivisi è necessario effettuare esplicitamente l’uscita per impedire l’accesso ad altre persone.
