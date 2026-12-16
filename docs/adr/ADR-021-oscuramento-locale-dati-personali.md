# ADR-021 · Oscurare i dati personali prima del salvataggio

- **Stato** Proposta
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #346](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/346) · [PR #354](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/354) · [Esercizio e privacy](../esercizio-e-privacy.md)

## Decisione

**Quando la protezione è attiva, PICUS sostituisce i dati personali
riconosciuti con segnaposto prima di salvare il testo.** Il Banco controlla
l’impostazione «Privacy dei dati». Mostrare il testo oscurato solo a video
lascerebbe gli identificativi nell’archivio.

La webapp invia il testo a RizzoPII sulla rete privata dell’installazione.
Il modello riconosce i dati personali in italiano. PICUS integra il risultato
con controlli sui formati strutturati. I valori riconosciuti diventano
segnaposto come `[Persona 1]`. PICUS non conserva una tabella di corrispondenza
e non scrive il testo originale nei log dell’oscuramento.

## Se RizzoPII non risponde

Il profilo Compose `oscuramento` avvia il servizio. La scelta del Banco
stabilisce se usarlo. Con la protezione attiva, un errore del servizio
durante il controllo del testo blocca l’operazione con HTTP 503.

| Campo da proteggere | Effetto del guasto | Quando si può procedere senza il testo |
| --- | --- | --- |
| Descrizione della richiesta | La nuova richiesta non viene registrata. | La descrizione è facoltativa. |
| Motivo dell’annullamento | La richiesta conserva il suo stato. | Il motivo è facoltativo solo nello stato *Creata*. |
| Preferenze organizzative | La nuova proposta di appuntamento non viene registrata. | Le preferenze sono facoltative. |

Quando il campo è vuoto e facoltativo, PICUS evita la chiamata al servizio.
Se il Banco disattiva la protezione, PICUS salva il testo come inserito.
Per motivi e preferenze restano i controlli che respingono email, numeri di
telefono, codici fiscali e IBAN. Il riconoscimento automatico può lasciare
dati personali nel testo. Chi scrive deve sempre omettere gli identificativi
degli assistiti, come previsto dall’[ADR-003](ADR-003-isolamento-e-validazione-richieste.md).
