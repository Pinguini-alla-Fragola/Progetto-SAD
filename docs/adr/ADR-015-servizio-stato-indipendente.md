# ADR-015 · Servizio indipendente per lo stato del sistema

- **Stato** Accettato
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #351](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/351) · [PR #356](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/356) · [PR #393](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/393) · [Pagina di stato](../altro/pagina-stato-servizi.md)

## Problema

Gli utenti devono poter conoscere lo stato di PICUS anche quando l’applicazione principale è indisponibile.

## Decisione

La pagina di stato è gestita da un servizio **Spring Boot** indipendente, denominato `picus-stato`.

Il servizio controlla la disponibilità dei componenti e conserva autonomamente lo storico dei controlli, degli incidenti e degli interventi di manutenzione.

## Conseguenze

La pagina di stato può rimanere consultabile durante un’interruzione dell’applicazione principale. Il servizio richiede risorse e attività di manutenzione dedicate.
