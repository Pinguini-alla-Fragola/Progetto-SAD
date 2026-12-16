# ADR-021 · Oscuramento dei dati personali prima del salvataggio

- **Stato** Accettato
- **Data di registrazione** 2026-12-09
- **Riferimenti** [PR #346](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/346) · [PR #354](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/354) · [Esercizio e privacy](../altro/esercizio-e-privacy.md)

## Problema

Durante la compilazione dei campi di testo libero, gli utenti potrebbero inserire involontariamente informazioni che permettono di identificare gli assistiti.

## Decisione

PICUS permette al Banco di attivare un sistema di oscuramento automatico basato su **RizzoPII**, eseguito all’interno dell’infrastruttura del progetto.

Il sistema analizza le descrizioni delle richieste, i motivi degli annullamenti e le preferenze relative agli appuntamenti. I dati personali riconosciuti vengono sostituiti con segnaposto prima del salvataggio.

## Conseguenze

Si riduce il rischio di conservare informazioni personali indesiderate. Quando la protezione è attiva e il servizio di oscuramento è indisponibile, PICUS impedisce il salvataggio dei testi interessati.

Il riconoscimento automatico può essere incompleto. Gli utenti devono comunque evitare di inserire dati identificativi.
