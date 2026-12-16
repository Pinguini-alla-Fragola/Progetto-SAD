# ADR-006 · Gestione delle figure professionali degli operatori

- **Stato** Accettato
- **Data di registrazione** 2026-12-03, aggiornata il 2026-12-16
- **Riferimenti** [PR #592](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/592) · [Figure professionali](../../src/main/resources/db/migration/V89__figure_professionali.sql) · [ADR-007](ADR-007-schede-trimestrali-e-riepiloghi.md)

## Problema

Gli operatori possono svolgere attività riconducibili a più figure professionali. Il Banco deve poter aggiornare l’elenco delle figure disponibili e conservare le informazioni relative ai trimestri precedenti.

## Decisione

PICUS permette al Banco di gestire le figure professionali direttamente dalle impostazioni.

Durante la compilazione della scheda trimestrale, ogni operatore può indicare una o più figure professionali e dichiarare le ore lavorate per ciascuna. Il sistema calcola le ore complessive e i relativi costi.

Le figure già utilizzate nelle schede possono essere disattivate, ma non eliminate.

## Conseguenze

Il Banco può adeguare l’elenco delle figure professionali alle proprie esigenze senza modificare il software. Le ore e i costi dichiarati restano disponibili nei riepiloghi dei trimestri precedenti.
