# QS-03D Aggiornamento del catalogo da parte del Banco

**Attributo di qualità** · Usabilità

**Priorità proposta** · P2

**Motivazione.** Il Banco deve poter aggiornare il catalogo delle misure in autonomia, senza richiedere assistenza tecnica.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| Un utente del Banco autorizzato a gestire il catalogo. | L’utente aggiunge una nuova misura al catalogo. | PICUS è in normale operatività e il catalogo contiene già diverse misure. | La schermata di gestione del catalogo. | PICUS permette all’utente di inserire i dati della misura, segnala eventuali errori e conferma il salvataggio. | Almeno **4 utenti su 5** aggiungono correttamente la misura, **senza aiuto ed entro 2 minuti**, dall’apertura della schermata di gestione del catalogo alla conferma del salvataggio. |

## Approccio di verifica

Coinvolgere cinque utenti del Banco e fornire loro i dati della misura da inserire, senza indicare i passaggi da seguire. Registrare il tempo impiegato, l’esito e le eventuali difficoltà.

| Caso | Esito atteso |
| --- | --- |
| L’utente aggiunge una nuova misura. | Completa correttamente l’operazione entro 2 minuti, senza assistenza. |
| L’utente omette un campo obbligatorio. | PICUS indica chiaramente quale campo completare e conserva i dati già inseriti. |
| L’utente modifica una misura esistente. | Individua la misura, apporta la modifica e riceve conferma del salvataggio. |
