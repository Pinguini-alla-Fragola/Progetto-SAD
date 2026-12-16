# QS-01D Esclusione dei dati identificativi degli assistiti dalle richieste

**Attributo di qualità** · Sicurezza

**Priorità proposta** · P1

**Motivazione.** Per richiedere una misura al Banco non è necessario conoscere l’identità degli assistiti. La descrizione facoltativa deve riguardare esclusivamente il bisogno da soddisfare.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| Un referente OPT autenticato. | Il referente tenta di inviare una richiesta aggiungendo campi contenenti dati identificativi dell’assistito. | PICUS è in normale operatività. | La funzione di invio delle richieste. | PICUS rifiuta l’invio senza conservare i dati identificativi ricevuti. | **Zero richieste** create con campi identificativi aggiuntivi e **zero dati identificativi** conservati a seguito del tentativo. |

## Approccio di verifica

Utilizzare dati di prova e confrontare il comportamento di PICUS in presenza e in assenza di campi identificativi aggiuntivi.

| Caso | Esito atteso |
| --- | --- |
| La OPT compila il modulo di richiesta. | Il modulo non richiede dati identificativi e invita a ometterli nella descrizione. |
| La OPT invia una richiesta con i soli dati previsti. | PICUS registra correttamente la richiesta. |
| La OPT aggiunge una descrizione generica del bisogno. | PICUS accetta la richiesta. |
| La OPT aggiunge un campo contenente il nome o il codice fiscale dell’assistito. | PICUS rifiuta la richiesta e non conserva il dato ricevuto. |
