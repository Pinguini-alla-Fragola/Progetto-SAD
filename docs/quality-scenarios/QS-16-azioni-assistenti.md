# QS-16 Un’azione preparata da un assistente AI parte solo con la conferma in PICUS

**Attributo di qualità** · Sicurezza

**Priorità proposta** · P1

**Motivazione.** Un modello può sbagliare, fraintendere o ricevere istruzioni nascoste in un testo che legge. Per questo l’assistente non cambia nulla da solo: prepara l’azione e la persona la controlla e la fa partire nella sua sessione di PICUS, con i dati letti in quel momento. I testi liberi che possono contenere dati personali, come il luogo e le preferenze di una proposta di appuntamento, li scrive la persona in PICUS e non tornano all’assistente.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| L’assistente AI collegato con il permesso `picus.azioni` a un account del Banco, di una OPT o di un operatore. | L’assistente chiama uno strumento di azione: presa in carico, promemoria di lettura, risposta a una richiesta di disponibilità, conferma di lettura, notifiche lette, assenso o proposta di appuntamento. | PICUS è in normale operatività; gli assistenti del ruolo sono accesi. | Gli strumenti di azione del modulo `agenti`, la pagina `/assistenti/azioni/{id}` e la tabella `agenti_azioni`. | Lo strumento controlla che l’azione sia possibile, la salva in attesa e restituisce il link della pagina di conferma. La pagina mostra cosa farà l’azione; con «Conferma» PICUS la esegue con le API del modulo e con l’identità della sessione; con «Annulla» la chiude. `esito_azione` dice all’assistente com’è andata. | **Zero** azioni eseguite senza la conferma della persona; ogni azione si conferma **una sola volta**, entro **10 minuti**, solo dall’account e dal ruolo per cui è stata preparata, con l’assistente ancora collegato e il ruolo acceso; al massimo **20** azioni in attesa per account; **zero** luoghi e preferenze nelle risposte all’assistente; ogni conferma e ogni annullamento resta nel registro con il suo esito. |

## Approccio di verifica

`AzioniAssistentiPostgresTest` collega un assistente per ruolo, prepara ogni azione con lo strumento e la conferma o la annulla dalla pagina, con il token CSRF del modulo, come il browser.

| Caso | Esito atteso |
| --- | --- |
| Azione preparata e non ancora confermata. | La pratica non cambia; `esito_azione` dice `DA_CONFERMARE` e la pagina «Assistenti AI» la elenca. |
| Conferma riuscita, poi una seconda conferma. | La prima esegue l’azione e risponde 303; la seconda risponde 409. Il registro ha `ASSISTENTE_AZIONE_CONFERMATA` riuscita e poi in conflitto. |
| Strumento di azione con il solo permesso di lettura. | 403 con `insufficient_scope`, nessuna azione salvata. |
| Scrittura di `ESEGUITA` rifiutata dal database dopo la presa in carico. | La richiesta resta `CREATA`, l’azione risulta `NON_RIUSCITA` e una seconda conferma risponde 409. |
| Due preparazioni concorrenti per un account con 19 azioni in attesa. | Una sola occupa il ventesimo posto. L’altra segnala il limite, senza effetti sulla pratica. |
| Pagina o conferma da un altro account, esito chiesto da un altro collegamento. | 404 per la pagina e per la conferma; errore per il modello. |
| Azione scaduta, assistente scollegato, ruolo spento dal Banco. | La pagina lo dice, la conferma risponde 409, l’annullamento resta possibile. |
| Il Banco spegne il ruolo in una transazione separata dopo la lettura iniziale e prima di `avvia`. | La conferma risponde 409, l’azione resta `IN_ATTESA` e la richiesta resta `CREATA`. |
| Proposta di appuntamento senza luogo. | 400 con l’errore sul campo e i valori scritti ancora nel modulo; l’azione resta da confermare. |
| Secondo promemoria entro 24 ore. | L’azione non riesce e l’esito lo spiega. |
| Conferma senza token CSRF; ventunesima azione in attesa. | 403; lo strumento rifiuta la preparazione. |

Le risposte dell’assistente non contengono i valori «canarino» del luogo e delle preferenze scritti nella pagina di conferma. `ConfermaAzioniTest` controlla che i rifiuti dei moduli tornino come frasi fisse, senza il messaggio dell’eccezione.
