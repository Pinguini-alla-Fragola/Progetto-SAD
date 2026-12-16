# ADR-005 · Salvare i destinatari quando parte una comunicazione

- **Stato** Proposta
- **Data di registrazione** 2026-12-03
- **Riferimenti** [#55](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/55) · [#143](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/143) · [#144](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/144)

## Decisione

**PICUS salva i destinatari insieme alla comunicazione.** Anche se il gruppo cambia in seguito,
il Banco può ricostruire a chi aveva inviato il messaggio e chi deve ancora confermarne la
lettura.

## Quando vale la conferma

Per ogni account destinatario PICUS registra data, ora e modalità della prima conferma. Di norma
basta aprire la comunicazione. Il Banco può chiedere invece di premere «Confermo la lettura».

| Gesto del destinatario | Cosa registra PICUS |
| --- | --- |
| Apre la comunicazione | Conferma all’apertura, purché questa modalità sia ancora attiva quando il server salva il riscontro. Altrimenti la pagina mostra il pulsante e attende la conferma. |
| Preme «Confermo la lettura» | Conferma con pulsante, valida con entrambe le impostazioni. |

Un cambio di impostazione lascia invariati i riscontri già registrati. Il clic sul link
dell’avviso email è un dato distinto dalla conferma di lettura.
