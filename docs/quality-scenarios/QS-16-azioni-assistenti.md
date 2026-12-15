# QS-16 Un’azione preparata da un assistente AI parte solo con la conferma della persona

**Attributo di qualità** · Sicurezza

**Priorità proposta** · P1

**Motivazione.** Un modello può sbagliare, fraintendere o ricevere istruzioni nascoste in un testo che legge. Per questo l’assistente non cambia nulla da solo, tranne segnare come lette le notifiche: prepara l’azione e la persona la fa partire. La conferma la chiede PICUS, nella chat dell’assistente quando il client lo permette e il Banco non ha scelto «Sempre in PICUS», altrimenti nel centro notifiche di PICUS. I testi liberi che possono contenere dati personali, come il luogo e le preferenze di una proposta di appuntamento, li scrive la persona in PICUS e non passano dall’assistente.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| L’assistente AI collegato con il permesso `picus.azioni` a un account del Banco, di una OPT o di un operatore. | L’assistente chiama uno strumento di azione: presa in carico, promemoria di lettura, risposta a una richiesta di disponibilità, conferma di lettura, notifiche lette, assenso o proposta di appuntamento. | PICUS è in normale operatività; gli assistenti del ruolo e l’assistente sono accesi. Il client dichiara o no la capacità `elicitation.form`; il Banco ha scelto la conferma nella chat o «Sempre in PICUS». | Gli strumenti di azione del modulo `agenti`, la conferma in chat (`input_required` e `requestState`), la notifica «Da confermare», la pagina `/assistenti/azioni/{id}` e la tabella `agenti_azioni`. | `segna_notifiche_lette` si esegue subito. Per le altre azioni lo strumento controlla che l’azione sia possibile e la salva in attesa. Poi chiede la conferma nella chat, oppure crea la notifica «Da confermare»; `proponi_appuntamento` si conferma sempre in PICUS. Con «Conferma» PICUS esegue l’azione con le API del modulo e con l’identità dell’account; con «Annulla», o con un rifiuto in chat, la chiude. `esito_azione` dice all’assistente com’è andata. | **Zero** azioni eseguite senza la conferma della persona, tranne le notifiche lette; ogni azione si conferma **una sola volta**, entro **10 minuti**, solo dall’account e dal ruolo per cui è stata preparata, con l’assistente ancora collegato e acceso e il ruolo acceso; **zero** esecuzioni da un `requestState` riusato, alterato o di argomenti diversi; al massimo **20** azioni in attesa per account; **zero** luoghi e preferenze nelle risposte all’assistente; ogni conferma e ogni annullamento resta nel registro con il suo esito. |

## Approccio di verifica

`AzioniAssistentiPostgresTest` collega un assistente per ruolo, prepara ogni azione con lo strumento e la conferma o la annulla dalla chat, dalla notifica o dalla pagina, con il token CSRF del modulo, come il browser.

| Caso | Esito atteso |
| --- | --- |
| `segna_notifiche_lette`. | Le notifiche risultano lette subito, nessuna azione in attesa e una voce `ASSISTENTE_STRUMENTO` nel registro. |
| Client con `elicitation.form`, protocollo 2026-07-28, Banco su «Nella chat». | Lo strumento risponde `input_required` con il riepilogo scritto da PICUS e un `requestState`; nessuna notifica. La nuova chiamata con la risposta «Conferma» esegue l’azione; il registro ha `ASSISTENTE_AZIONE_CONFERMATA`. |
| Lo stesso `requestState` usato una seconda volta, alterato, da un altro account o con argomenti diversi. | Nessuna esecuzione; l’azione resta com’era. |
| Rifiuto nella chat. | L’azione risulta annullata; il registro ha `ASSISTENTE_AZIONE_ANNULLATA`. |
| Client senza la capacità, protocollo 2025-11-25 o Banco su «Sempre in PICUS». | Notifica `AZIONE_ASSISTENTE` nella categoria «Da confermare», con «Conferma» e «Annulla»; l’azione compare anche nella scheda «Assistenti AI». |
| `proponi_appuntamento` con un client che permette la conferma in chat. | Nessuna richiesta in chat: la notifica ha «Completa e conferma» e apre la pagina di conferma. |
| Azione preparata e non ancora confermata. | La pratica non cambia; `esito_azione` dice `DA_CONFERMARE`. |
| Conferma riuscita dalla notifica, poi una seconda conferma. | La prima esegue l’azione, aggiorna la notifica e la segna come letta; la seconda risponde 409. Il registro ha `ASSISTENTE_AZIONE_CONFERMATA` riuscita e poi in conflitto. |
| Conferma riuscita dalla pagina, poi una seconda conferma. | La prima risponde 303, la seconda 409. |
| Notifica di un’azione scaduta. | La notifica dice «Scaduta: non è partita» e non conta tra le non lette. |
| Avviso push dell’azione sul telefono. | Solo il testo generico «Un assistente ha preparato un’azione: confermala in PICUS», senza dati della pratica. |
| Strumento di azione con il solo permesso di lettura. | 403 con `insufficient_scope`, nessuna azione salvata. |
| Scrittura di `ESEGUITA` rifiutata dal database dopo la presa in carico. | La richiesta resta `CREATA`, l’azione risulta `NON_RIUSCITA` e una seconda conferma risponde 409. |
| Due preparazioni concorrenti per un account con 19 azioni in attesa. | Una sola occupa il ventesimo posto. L’altra segnala il limite, senza effetti sulla pratica. |
| Pagina o conferma da un altro account, esito chiesto da un altro collegamento. | 404 per la pagina e per la conferma; errore per il modello. |
| Azione scaduta, assistente scollegato o spento, ruolo spento dal Banco. | La pagina lo dice, la conferma risponde 409, l’annullamento resta possibile. |
| Il Banco spegne il ruolo in una transazione separata dopo la lettura iniziale e prima di `avvia`. | La conferma risponde 409, l’azione resta `IN_ATTESA` e la richiesta resta `CREATA`. |
| Proposta di appuntamento senza luogo. | 400 con l’errore sul campo e i valori scritti ancora nel modulo; l’azione resta da confermare. |
| Secondo promemoria entro 24 ore. | L’azione non riesce e l’esito lo spiega. |
| Conferma senza token CSRF; ventunesima azione in attesa. | 403; lo strumento rifiuta la preparazione. |

Le risposte dell’assistente non contengono i valori «canarino» del luogo e delle preferenze scritti nella pagina di conferma. `ConfermaAzioniTest` controlla che i rifiuti dei moduli tornino come frasi fisse, senza il messaggio dell’eccezione.
