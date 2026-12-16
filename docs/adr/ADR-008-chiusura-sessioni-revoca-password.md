# ADR-008 · Chiudere le sessioni dopo una revoca o un cambio password

- **Stato** Proposta
- **Data di registrazione** 2026-12-03
- **Riferimenti** [Scenario di revoca](../quality-scenarios/QS-01C-revoca-sessione.md) · [Gestione delle sessioni](../esercizio-e-privacy.md#sessioni-dopo-il-cambio-della-password)

## Decisione

**A ogni richiesta autenticata il server controlla che l’account sia attivo e che le credenziali
siano ancora valide.** Confronta la versione delle credenziali salvata nella sessione con quella
corrente dell’account.

Se il Banco revoca l’account o l’utente cambia la password, alla prima richiesta successiva il
server chiude la vecchia sessione. Il controllo vale anche se il browser era già aperto.
Richiede una lettura aggiornata dell’account a ogni richiesta autenticata.

## Durata e protezione degli accessi

- La sessione scade dopo 30 minuti di inattività e dura al massimo 8 ore. Il
  [riconoscimento del dispositivo](ADR-013-resta-connesso-sul-dispositivo.md) segue regole
  separate.
- PICUS limita anche i tentativi per indirizzo IP. Dietro un reverse proxy, il conteggio dipende
  dalla corretta configurazione degli inoltri fidati.
- I link di attivazione e recupero contengono il token nel frammento dell’URL, dopo `#`. La
  pagina lo trasmette al server con una richiesta `POST`. Questo riduce il rischio di
  registrarlo nei log degli accessi.
  [PR #330](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/330)
