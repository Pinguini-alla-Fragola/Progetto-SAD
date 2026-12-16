# ADR-016 · Gestione delle richieste HTTP e degli elenchi sul server

- **Stato** Accettato
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #335](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/335) · [PR #337](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/337) · [PR #339](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/339)

## Problema

Con l’aumento dei dati registrati, trasferire interi elenchi al browser può rallentare l’applicazione. Regole differenti per la gestione dei dati ricevuti possono inoltre produrre comportamenti incoerenti.

## Decisione

PICUS utilizza regole comuni per interpretare e validare i dati ricevuti attraverso le **API HTTP**.

Per gli elenchi delle richieste e degli account, il server esegue la ricerca, applica i filtri e ordina i risultati prima di restituire la pagina richiesta.

## Conseguenze

Il browser riceve soltanto i dati necessari alla visualizzazione. Le ricerche considerano l’intero insieme delle informazioni accessibili all’utente, anche quando i risultati sono distribuiti su più pagine.
