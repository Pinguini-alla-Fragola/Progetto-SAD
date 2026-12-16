# QS-8B Conferma delle azioni preparate dagli assistenti AI

**Attributo di qualità** · Sicurezza

**Priorità proposta** · P1

**Motivazione.** Un assistente può fraintendere una richiesta. Per questo la persona controlla e conferma l’azione prima che PICUS la esegua. L’unica eccezione è segnare le notifiche come lette. Luogo e preferenze di un appuntamento si completano nel sito.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| Un assistente AI con il permesso `picus.azioni`. | L’assistente prepara un’azione consentita al ruolo del Banco, della OPT o dell’operatore. | PICUS è operativo. Il ruolo e l’assistente sono abilitati. Si provano client con e senza `elicitation.form` ed entrambe le modalità di conferma del Banco. | Gli strumenti di azione, la chat, la notifica «Da confermare», la pagina `/assistenti/azioni/{id}` e la tabella `agenti_azioni`. | PICUS verifica i permessi e chiede conferma in chat o nel sito. Le proposte di appuntamento si confermano sempre nel sito. Un rifiuto annulla l’azione. `esito_azione` restituisce l’esito. | Per le azioni soggette a conferma, **zero esecuzioni senza il consenso del titolare**. Conferma valida **una sola volta**, entro **10 minuti dalla preparazione**, con lo stesso account, ruolo e collegamento attivi. **Zero** esecuzioni con stato alterato, riusato o riferito ad altri argomenti. Al massimo **20 azioni in attesa** per account. Luogo e preferenze restano in PICUS. Ogni conferma o annullamento lascia un esito nel registro. |

## Approccio di verifica

`AzioniAssistentiPostgresTest` collega un assistente per ruolo e prova presa in carico, promemoria, risposta a una richiesta di disponibilità, conferma di lettura, gestione delle notifiche, assenso e proposta di appuntamento. Per le conferme e gli annullamenti dal sito usa il token CSRF della sessione.

| Caso | Esito atteso |
| --- | --- |
| `segna_notifiche_lette`. | Le notifiche risultano lette subito, nessuna azione in attesa e una voce `ASSISTENTE_STRUMENTO` nel registro. |
| Client con `elicitation.form`, protocollo 2026-07-28, Banco su «Nella chat». | Lo strumento risponde `input_required` con il riepilogo scritto da PICUS e un `requestState`. Nessuna notifica. La nuova chiamata con la risposta «Conferma» esegue l’azione. Il registro ha `ASSISTENTE_AZIONE_CONFERMATA`. |
| Lo stesso `requestState` usato una seconda volta, alterato, da un altro account o con argomenti diversi. | Nessuna esecuzione. L’azione resta com’era. |
| Rifiuto nella chat. | L’azione risulta annullata. Il registro ha `ASSISTENTE_AZIONE_ANNULLATA`. |
| Client senza la capacità, protocollo 2025-11-25 o Banco su «Sempre in PICUS». | Notifica `AZIONE_ASSISTENTE` nella categoria «Da confermare», con «Conferma» e «Annulla». L’azione compare anche nella scheda «Assistenti AI». |
| `proponi_appuntamento` con un client che permette la conferma in chat. | La notifica ha «Completa e conferma» e apre la pagina di conferma. |
| Azione in attesa della conferma della persona. | La pratica non cambia. `esito_azione` dice `DA_CONFERMARE`. |
| Conferma riuscita dalla notifica, poi una seconda conferma. | La prima esegue l’azione, aggiorna la notifica e la segna come letta. La seconda risponde 409. Il registro ha `ASSISTENTE_AZIONE_CONFERMATA` riuscita e poi in conflitto. |
| Conferma riuscita dalla pagina, poi una seconda conferma. | La prima risponde 303, la seconda 409. |
| Notifica di un’azione scaduta. | La notifica dice «Scaduta: non è partita» e non conta tra le non lette. |
| Avviso push dell’azione sul telefono. | Solo il testo generico «Il tuo assistente ha preparato un’azione: controllala e confermala in PICUS.», senza dati della pratica. |
| Strumento di azione con il solo permesso di lettura. | 403 con `insufficient_scope`, nessuna azione salvata. |
| Scrittura di `ESEGUITA` rifiutata dal database dopo la presa in carico. | La richiesta resta `CREATA`, l’azione risulta `NON_RIUSCITA` e una seconda conferma risponde 409. |
| Due preparazioni concorrenti per un account con 19 azioni in attesa. | Una sola occupa il ventesimo posto. L’altra segnala il limite, senza effetti sulla pratica. |
| Pagina o conferma da un altro account, esito chiesto da un altro collegamento. | 404 per la pagina e per la conferma. L’assistente riceve un errore. |
| Azione scaduta, assistente scollegato o disattivato, ruolo disattivato dal Banco. | La pagina indica il motivo del blocco. La conferma risponde 409. Si può annullare un’azione ancora in attesa. |
| Il Banco spegne il ruolo in una transazione separata dopo la lettura iniziale e prima di `avvia`. | La conferma risponde 409, l’azione resta `IN_ATTESA` e la richiesta resta `CREATA`. |
| Proposta di appuntamento in presenza senza luogo. | 400 con l’errore sul campo e i valori scritti ancora nel modulo. L’azione resta da confermare. |
| Secondo promemoria entro 24 ore. | L’azione non riesce e l’esito lo spiega. |
| Conferma dal sito senza token CSRF. | PICUS risponde 403. |
| Ventunesima azione in attesa. | Lo strumento rifiuta la preparazione. |

Le risposte inviate all’assistente escludono i marcatori sintetici del luogo e delle preferenze scritti nella pagina di conferma. `ConfermaAzioniTest` controlla che i rifiuti dei moduli tornino come frasi fisse, senza il messaggio dell’eccezione.
