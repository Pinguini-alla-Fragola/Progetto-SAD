# ADR-022 · Integrazione degli assistenti AI tramite MCP

- **Stato** Accettato
- **Data di registrazione** 2026-12-13, aggiornata il 2026-12-15
- **Riferimenti** [ADR-001](ADR-001-monolite-modulare-mvc.md) · [ADR-008](ADR-008-chiusura-sessioni-revoca-password.md) · [ADR-013](ADR-013-resta-connesso-sul-dispositivo.md) · [ADR-014](ADR-014-rendicontazione-servizio-separato.md) · specifica MCP 2026-07-28 · [QS-01F](../quality-scenarios/QS-01F-privacy-assistenti.md) · [QS-01G](../quality-scenarios/QS-01G-azioni-assistenti.md) · [QS-01H](../quality-scenarios/QS-01H-isolamento-assistenti.md) · [QS-02B](../quality-scenarios/QS-02B-carico-assistenti.md) · [QS-04B](../quality-scenarios/QS-04B-spegnimento-assistenti.md)

## Problema

Banco, OPT e operatori possono utilizzare assistenti AI per consultare le informazioni di PICUS e preparare operazioni. L’integrazione deve rispettare i permessi degli utenti, proteggere i dati riservati e mantenere il controllo sulle azioni eseguite.

## Decisione

PICUS integra il protocollo **Model Context Protocol (MCP)** attraverso il modulo Agenti dell’applicazione principale.

Il Banco stabilisce quali assistenti possono collegarsi e per quali ruoli. Ogni utente autorizza il collegamento e decide quali permessi concedere.

Gli assistenti possono svolgere tre tipi di operazioni.

- Consultare le informazioni consentite al proprio account.
- Preparare operazioni che richiedono la conferma dell’utente.
- Segnare le notifiche come lette senza ulteriori conferme.

Le proposte di appuntamento vengono completate e confermate direttamente in PICUS. Il sistema limita le informazioni condivise con gli assistenti e il numero di operazioni consentite.

## Conseguenze

Gli assistenti utilizzano gli stessi controlli di accesso dell’applicazione principale. Il Banco può disattivare un assistente o limitarne l’utilizzo per ruolo.

L’integrazione condivide le risorse della webapp e richiede controlli sul carico e sulla riservatezza delle informazioni.
