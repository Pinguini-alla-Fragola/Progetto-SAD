# ADR-005 · Gestione dei destinatari e delle conferme di lettura

- **Stato** Accettato
- **Data di registrazione** 2026-12-03
- **Riferimenti** [#55](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/55) · [#143](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/143) · [#144](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/144)

## Problema

I destinatari di una comunicazione possono cambiare nel tempo. Il Banco deve poter ricostruire a chi è stato inviato un messaggio e chi ne ha confermato la lettura.

## Decisione

PICUS salva l’elenco dei destinatari al momento dell’invio della comunicazione.

Il Banco può scegliere se registrare la conferma all’apertura del messaggio oppure richiedere una conferma esplicita tramite un pulsante.

## Conseguenze

Le modifiche successive agli account o alle impostazioni lasciano invariati i destinatari e le conferme già registrate. Il Banco può consultare lo storico delle comunicazioni e dei riscontri.
