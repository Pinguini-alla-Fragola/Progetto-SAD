# ADR-005: Salvare i destinatari quando parte una comunicazione

- **Stato** Proposta
- **Data di registrazione** 2026-12-03
- **Riferimenti** [#55](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/55) · [#143](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/143) · [#144](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/144)

## Problema

Il Banco deve poter sapere chi ha ricevuto un avviso e chi deve ancora confermarlo, anche se nel frattempo cambia la composizione del gruppo.

## Decisione

PICUS salva la comunicazione con l’elenco degli account destinatari al momento dell’invio. Per ciascun account conserva data e ora della prima conferma di lettura: per impostazione quando l’account apre la comunicazione o, se il Banco sceglie la conferma esplicita, con il pulsante «Confermo la lettura». Conserva anche come è arrivata ogni conferma, secondo il gesto del destinatario: la pagina aperta conferma solo se il Banco chiede ancora la conferma all’apertura quando la conferma viene registrata, altrimenti il riscontro resta da dare e la pagina mostra il pulsante; il pulsante premuto vale con entrambe le scelte e resta una conferma con il pulsante. Un cambio di scelta successivo non cambia le conferme già date.

## Conseguenze

Il Banco può ricostruire l’invio originale e individuare chi sollecitare.
