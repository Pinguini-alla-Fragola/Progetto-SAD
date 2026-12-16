# QS-01H Isolamento degli assistenti AI tra account

**Attributo di qualità** · Sicurezza

**Priorità proposta** · P1

**Motivazione.** Il collegamento vale solo per chi lo ha autorizzato. PICUS deve impedire l’accesso alle pratiche estranee e bloccare l’uso delle credenziali precedenti dopo un cambio di password o una revoca.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| L’assistente AI collegato all’account della **OPT A**. | L’assistente chiede una pratica della **OPT B**, poi usa un token destinato a un’altra risorsa. Infine ripete la chiamata dopo il cambio di password o la revoca dell’account. | PICUS è operativo. Il Banco ha abilitato le OPT e ammesso l’assistente. | Il server di autorizzazione, i filtri di `/mcp` e gli strumenti dell’assistente. | PICUS rifiuta le tre chiamate. Al cambio di password o alla revoca chiude il collegamento. | **Zero dati** della OPT B. `401` per il token di un’altra risorsa e **già alla prima chiamata** successiva al cambio di password o alla revoca. |

## Approccio di verifica

Utilizzare due OPT con account e richieste di prova distinti. Collegare un assistente alla OPT A e verificare che possa accedere soltanto alle pratiche della propria organizzazione.

| Caso | Esito atteso |
| --- | --- |
| L’assistente della OPT A consulta una richiesta della OPT B. | PICUS non mostra alcun dato e risponde come se la richiesta non esistesse. |
| L’assistente tenta di accedere senza un’autorizzazione valida. | PICUS nega l’accesso. |
| La OPT A cambia password o il suo account viene revocato. | PICUS chiude il collegamento e blocca il primo tentativo di accesso successivo. |
| La OPT A o il Banco scollega l’assistente. | L’assistente perde immediatamente l’accesso. |
| Un assistente non autorizzato tenta di collegarsi. | PICUS impedisce il collegamento e avvisa il Banco. |
| Un altro account tenta di completare il collegamento avviato dalla OPT A. | PICUS rifiuta il collegamento. |
