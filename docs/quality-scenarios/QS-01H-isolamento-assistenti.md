# QS-01H Isolamento degli assistenti AI tra account

**Attributo di qualità** · Sicurezza

**Priorità proposta** · P1

**Motivazione.** Un assistente AI deve poter accedere soltanto alle informazioni consentite dall’account che lo ha autorizzato. Il cambio di password o la revoca dell’account devono interromperne l’accesso.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| Un assistente AI collegato alla OPT A. | L’assistente tenta di consultare una richiesta riservata alla OPT B e successivamente prova ad accedere dopo il cambio di password o la revoca dell’account della OPT A. | PICUS è operativo e gli assistenti AI sono abilitati. | La gestione degli accessi degli assistenti AI. | PICUS impedisce la consultazione delle richieste non autorizzate e interrompe il collegamento dopo il cambio di password o la revoca dell’account. | **Zero dati** della OPT B restituiti e **zero accessi riusciti** già dal primo tentativo successivo al cambio di password o alla revoca. |

## Approccio di verifica

Utilizzare due OPT con account e richieste di prova distinti. Collegare un assistente alla OPT A e verificarne i permessi di accesso.

| Caso | Esito atteso |
| --- | --- |
| L’assistente consulta una richiesta della OPT A. | PICUS consente la consultazione. |
| L’assistente consulta una richiesta riservata alla OPT B. | PICUS non mostra alcun dato e risponde come se la richiesta non esistesse. |
| L’assistente tenta di accedere senza un’autorizzazione valida. | PICUS nega l’accesso. |
| La OPT A cambia password o il suo account viene revocato. | L’assistente perde immediatamente l’accesso. |
| La OPT A o il Banco scollega l’assistente. | PICUS impedisce ogni ulteriore accesso tramite quel collegamento. |
| Un altro account tenta di completare il collegamento avviato dalla OPT A. | PICUS rifiuta il collegamento. |
