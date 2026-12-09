# ADR-014 · Oscurare i dati personali prima del salvataggio

- **Stato** Proposta
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #346](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/346) · [PR #354](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/354) · [Esercizio e privacy](../esercizio-e-privacy.md)

## Problema

Il testo libero delle richieste può identificare le persone assistite. Un filtro applicato solo alla visualizzazione lascerebbe il testo originale nell’archivio. L’uso di un servizio esterno richiederebbe di trasmettere la descrizione fuori dall’installazione.

## Decisione

Quando il Banco attiva la protezione, PICUS invia la descrizione a RizzoPII sulla rete privata dell’installazione. Il modello riconosce i dati personali in italiano e l’applicazione affianca controlli sui formati strutturati. Prima di salvare la richiesta sostituisce i valori riconosciuti con segnaposto, senza conservare una tabella di corrispondenza.

## Conseguenze

Il testo originale non viene registrato nei log o nel database durante l’oscuramento. La protezione dipende dal riconoscimento del modello e delle regole. Se il servizio è indisponibile, PICUS può accettare una richiesta priva di descrizione e blocca il salvataggio di una descrizione in chiaro finché la protezione è attiva.
