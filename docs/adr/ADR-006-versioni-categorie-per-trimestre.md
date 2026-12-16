# ADR-006 · Le categorie trimestrali prima e dopo la migrazione V71

- **Stato** Proposta
- **Data di registrazione** 2026-12-03
- **Riferimenti** [#41](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/41) · [#181](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/181) · [#246](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/246)

## Decisione proposta il 3 dicembre

**Conservare per ogni trimestre la versione delle categorie pubblicata per quel periodo.** Una
modifica del Banco in ottobre doveva lasciare intatte le voci del riepilogo di aprile.

La proposta prevedeva una versione fissa per tipo di modulo e trimestre. Il riepilogo avrebbe
usato quella versione e l’ultima scheda accettata di ogni operatore.

## Modello in uso dalla migrazione V71

La
[migrazione V71](../../src/main/resources/db/migration/V71__schede_trimestrali_modello_committente.sql)
ha sostituito le categorie configurabili con **13 conteggi obbligatori** definiti dal
committente. Ogni account OPT o Operatore invia una sola scheda per trimestre concluso. Il
riepilogo considera l’ultima versione valida di ciascuna scheda.

Il Banco può ancora gestire le
[figure professionali](../requirements/regole-funzionali.md#comunicazioni-e-monitoraggio) a cui
gli operatori attribuiscono le ore lavorate. Modificare le figure lascia invariati i 13
conteggi.
