# ADR-007 · Gestione delle schede trimestrali e dei riepiloghi

- **Stato** Accettato
- **Data di registrazione** 2026-12-03, aggiornata il 2026-12-16
- **Riferimenti** [PR #453](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/453) · [PR #511](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/511) · [Regole di monitoraggio](../requirements/regole-funzionali.md#comunicazioni-e-monitoraggio) · [ADR-006](ADR-006-figure-professionali.md)

## Problema

Il Banco deve raccogliere informazioni omogenee sulle attività delle OPT e degli operatori, evitando duplicazioni e conteggi incoerenti.

## Decisione

PICUS adotta il modello di rendicontazione definito dal committente. Ogni OPT e ogni operatore compila una sola scheda per trimestre concluso, contenente **13 conteggi obbligatori**.

Gli operatori inseriscono anche i dati personali, contrattuali ed economici previsti, comprese le ore per figura professionale.

Il Banco può configurare separatamente i periodi di rettifica delle OPT e degli operatori. Il riepilogo trimestrale considera l’ultima versione valida di ciascuna scheda.

## Conseguenze

Il Banco dispone di dati confrontabili e aggiornati. Le rettifiche sostituiscono i valori precedenti, evitando che la stessa attività venga conteggiata più volte.
