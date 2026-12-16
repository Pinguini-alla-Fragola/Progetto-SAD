# ADR-011 · Aggiornamento automatico delle informazioni

- **Stato** Accettato
- **Data di registrazione** 2026-12-08
- **Riferimenti** [#439](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/439) · [#440](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/440) · [Aggiornamenti automatici](../altro/esercizio-e-privacy.md#aggiornamenti-automatici)

## Problema

Banco, OPT e operatori lavorano contemporaneamente sulle stesse pratiche. Le informazioni visualizzate possono diventare obsolete durante l’utilizzo dell’applicazione.

## Decisione

PICUS utilizza i **Server-Sent Events (SSE)** per avvisare il browser quando cambiano informazioni rilevanti.

Ricevuto l’avviso, il browser richiede al server i dati aggiornati, rispettando i normali controlli di accesso.

## Conseguenze

Gli utenti ricevono gli aggiornamenti senza dover ricaricare manualmente la pagina. Si riducono le richieste periodiche al server, che deve però gestire le connessioni aperte e le eventuali riconnessioni.
