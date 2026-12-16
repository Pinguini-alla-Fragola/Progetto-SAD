# ADR-003 · Chi può vedere una richiesta e quali dati può inviare

- **Stato** Accettata
- **Data** 2026-11-07
- **Responsabile** @giallo04
- **Riferimenti** [#76](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/76) · [#78](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/78) · [#25](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/25) · [#28](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/28) · [#48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/48) · [#49](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/49) · [#51](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/51) · [#52](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/52) · [#54](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/54) · [Accesso alle richieste](../quality-scenarios/QS-01A-consultazione-richieste.md) · [Dati degli assistiti](../quality-scenarios/QS-01D-identificativi-assistiti.md)

## Decisione

**Il server verifica sia il ruolo dell’account sia il suo rapporto con la pratica.** Per
esempio, due OPT hanno lo stesso ruolo e solo una è titolare della richiesta. L’altra può essere
coinvolta come erogatrice o essere del tutto estranea alla pratica.

PICUS ricava l’identità dalla sessione e il legame con la richiesta dai dati salvati. A ogni
operazione restituisce solo le informazioni necessarie al Banco, alla OPT titolare o
all’erogatore coinvolto.

## Dati ammessi

- **Obbligatori** — misura, destinatario (persona o nucleo) e comune.
- **Facoltativi** — una descrizione del bisogno senza dati identificativi e, solo per un nucleo,
  il numero di persone a cui serve la misura. Se indicato, il numero deve essere un intero
  positivo. Solo la OPT titolare e il Banco possono leggere questi due campi.
- **Campi estranei** — se la richiesta contiene un campo aggiuntivo, per esempio il codice
  fiscale dell’assistito, il server respinge l’intero invio. Risposte e log omettono il valore
  rifiutato.

## Evoluzione

Dopo la decisione iniziale, PICUS ha introdotto il
[numero di persone del nucleo](../requirements/regole-funzionali.md#richiesta-e-accordo) e
l’[oscuramento facoltativo](ADR-021-oscuramento-locale-dati-personali.md). Se il Banco lo
attiva, PICUS sostituisce con segnaposto i dati personali riconosciuti nella descrizione, nelle
preferenze di appuntamento e nel motivo di annullamento. Chi compila questi campi deve comunque
evitare di identificare gli assistiti.
