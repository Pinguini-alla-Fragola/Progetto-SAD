# QS-01F Visibilità dei dati agli assistenti AI

**Attributo di qualità** · Sicurezza

**Priorità proposta** · P1

**Motivazione.** Le risposte degli strumenti arrivano al fornitore dell’assistente scelto dall’utente. PICUS limita i dati trasmessi a quelli necessari per capire lo stato del lavoro. I contenuti liberi e i dati identificativi delle persone restano in PICUS.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| L’assistente AI collegato al Banco, a una OPT o a un operatore. | L’assistente usa tutti gli strumenti di lettura del ruolo su richieste, proposte, accordi, annullamenti, comunicazioni e schede. | PICUS è operativo. Gli assistenti sono abilitati. I campi da proteggere contengono valori sintetici riconoscibili. | Gli strumenti di lettura del modulo `agenti` e i dati che restituiscono. | Il riepilogo indica misura, comune, persona o nucleo, stato e date. Per la descrizione indica solo se è presente. Per l’appuntamento riporta giorno, ora e modalità. | **Zero** nomi, cognomi, email, telefoni e codici fiscali degli utenti. Nessun totale di ore o costo degli operatori, anche con **3 o più schede**. |

## Approccio di verifica

Vengono costruite le pratiche con le API del sito, viene poi collegato un assistente per ruolo e viene chiamato ogni strumento.

| Dato da proteggere | Dove sta in PICUS | Esito atteso nelle risposte |
| --- | --- | --- |
| Titolo e testo delle comunicazioni. | Comunicazione inviata dal Banco, con marcatori nei due campi. | Assenti in elenco, dettaglio, invii e riepilogo. La pagina di PICUS resta raggiungibile. |
| Nome, cognome, email, telefono e codice fiscale dell’operatore. | Account e profilo dell’operatore, anagrafica della scheda. | L’operatore è «Operatore» seguito da sei cifre esadecimali. Lo stesso operatore letto da due account diversi ha due pseudonimi diversi. |
| Email dell’account, referente e sede della OPT. | Account e profilo della OPT. | Della OPT esce solo il nome dell’organizzazione. |
| Descrizione della richiesta. | Richiesta. | `descrizionePresente` dice solo se c’è. |
| Luogo, referente e telefono dell’accordo, luogo e preferenze della proposta. | Accordo e proposte di appuntamento. | Sono visibili solo giorno, ora e modalità. |
| Motivo dell’annullamento. | Esito della richiesta. | Sono visibili stato ed esito. |
| Descrizione, luogo, referente e preferenze della pratica su cui l’assistente prepara un’azione. | Richiesta, accordo e proposte di appuntamento. | Assenti anche nella richiesta di conferma nella chat (`input_required`). Restano misura, comune, persona o nucleo, giorno e ora. |
| Luogo di nascita, inquadramento, ore e costo dell’operatore. | Scheda trimestrale. | Assenti anche confrontando più letture. Restano i numeri dell’attività. |
