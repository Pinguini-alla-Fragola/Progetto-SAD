# QS-15 Un assistente AI non riceve dati personali

**Attributo di qualità** · Privacy

**Priorità proposta** · P1

**Motivazione.** Le risposte degli strumenti arrivano al fornitore del modello che l’utente ha scelto, fuori dal controllo del Banco. Nessun dato degli assistiti e nessun dato personale degli utenti deve finirci: l’assistente lavora su stati, date, numeri, misure, comuni e nomi delle organizzazioni.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| L’assistente AI collegato a un account del Banco, di una OPT o di un operatore. | L’assistente chiama tutti gli strumenti di lettura del ruolo, su pratiche che hanno descrizione, appuntamento con luogo e referente, proposte con luogo e preferenze, annullamento con motivo, comunicazioni e schede del trimestre. | PICUS è in normale operatività; gli assistenti del ruolo sono accesi. Anagrafiche, profili, descrizioni e appuntamenti contengono valori «canarino» riconoscibili. | Gli strumenti di lettura del modulo `agenti` e le loro proiezioni. | Le risposte riportano le richieste con misura, comune, persona o nucleo, stato e date; gli operatori come pseudonimo («Operatore 7F3A2C»), stabile per l’account che legge e diverso tra account diversi; dell’appuntamento solo giorno, ora e modalità; della descrizione solo se c’è. | **Zero** valori canarino nelle risposte, con il controllo positivo che le pagine di PICUS li mostrano; **zero** nomi, cognomi, email, telefoni e codici fiscali degli utenti; nessun totale di ore e costo modificabile tramite invii o rettifiche, anche con **3** o più schede. |

## Approccio di verifica

`StrumentiLetturaPostgresTest` costruisce le pratiche con le API del sito (invio, presa in carico, richiesta di disponibilità, risposta, assegnazione, proposta, conferma dell’accordo, annullamento), invia una comunicazione e le schede del trimestre, poi collega un assistente per ruolo e chiama ogni strumento.

| Dato con il canarino | Dove sta in PICUS | Esito atteso nelle risposte |
| --- | --- | --- |
| Titolo e testo delle comunicazioni. | Comunicazione inviata dal Banco, con canarini nei due campi. | Assenti in elenco, dettaglio, invii e riepilogo. La pagina di PICUS resta raggiungibile. |
| Nome, cognome, email, telefono e codice fiscale dell’operatore. | Account e profilo dell’operatore, anagrafica della scheda. | Assenti: l’operatore è «Operatore» seguito da sei cifre esadecimali. Lo stesso operatore letto da due account diversi ha due pseudonimi diversi. |
| Email dell’account, referente e sede della OPT. | Account e profilo della OPT. | Assenti: della OPT esce solo il nome dell’organizzazione. |
| Descrizione della richiesta. | Richiesta. | Assente: `descrizionePresente` dice solo se c’è. |
| Luogo, referente e telefono dell’accordo; luogo e preferenze della proposta. | Accordo e proposte di appuntamento. | Assenti: giorno, ora e modalità. |
| Motivo dell’annullamento. | Esito della richiesta. | Assente: stato ed esito. |
| Descrizione, luogo, referente e preferenze della pratica su cui l’assistente prepara un’azione. | Richiesta, accordo e proposte di appuntamento. | Assenti anche nella richiesta di conferma nella chat (`input_required`): restano misura, comune, persona o nucleo, giorno e ora. |
| Luogo di nascita, inquadramento, ore e costo dell’operatore. | Scheda trimestrale. | Assenti anche confrontando più letture. Restano i numeri dell’attività. |

`StrumentoQuadroTrimestreTest` confronta il quadro con tre schede, dopo un quarto invio e dopo una rettifica. Cambia il conteggio degli invii, mentre ore e costo restano esclusi perché il Banco può riaprire le rettifiche anche sui trimestri passati.

Lo stesso test verifica che leggere una comunicazione dall’assistente non ne conferma la ricezione e che una richiesta di un’altra OPT torna come errore senza dati.
