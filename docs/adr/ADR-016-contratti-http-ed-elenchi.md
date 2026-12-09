# ADR-016 · Uniformare i contratti HTTP e interrogare gli elenchi sul server

- **Stato** Proposta
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #335](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/335) · [PR #337](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/337) · [PR #339](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/339)

## Problema

I moduli esponevano formati di errore diversi e leggevano in modo diverso lo stesso JSON. Rubrica, richieste e altri elenchi in crescita venivano trasferiti per intero per poter cercare nel browser.

## Decisione

Le API di scrittura espongono DTO tipizzati, un lettore JSON condiviso e una risposta di errore uniforme. Il server rifiuta i corpi ambigui con chiavi duplicate. Per gli elenchi paginati il server applica ricerca, filtri e ordinamento sull’intero insieme visibile al chiamante, poi restituisce la pagina richiesta.

## Conseguenze

Il client può mostrare errori e risultati coerenti tra moduli. Il volume trasferito dipende dalla dimensione della pagina. Cambiare pagina o filtro richiede una lettura al server e le query devono garantire un ordinamento stabile.
