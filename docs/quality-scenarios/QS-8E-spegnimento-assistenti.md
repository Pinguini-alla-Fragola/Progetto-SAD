# QS-8E Disattivazione degli assistenti AI per ruolo o per client

**Attributo di qualità** · Disponibilità

**Priorità proposta** · P2

**Motivazione.** Il Banco deve poter interrompere le chiamate di un ruolo o di uno specifico assistente lasciando disponibili il sito e gli altri collegamenti.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| Un utente del Banco con le Impostazioni sbloccate. | Il Banco disattiva gli assistenti per gli operatori. Poi disattiva un singolo client in «Assistenti ammessi». | Diversi assistenti dei tre ruoli stanno chiamando `/mcp`. | Le impostazioni del Banco e i controlli su ogni chiamata. | PICUS respinge le chiamate disabilitate e mantiene aperti i collegamenti. Gli altri assistenti e il sito restano operativi. | **Entro 5 secondi** le chiamate disabilitate devono registrare **zero successi**. **Zero errori** nel sito e negli altri assistenti. |

## Approccio di verifica

| Caso | Esito atteso |
| --- | --- |
| Assistente di un ruolo spento che chiama uno strumento. | `403` con `assistenti_spenti`. |
| Lo stesso assistente che chiede un rinnovo. | `access_denied`, collegamento ancora aperto. |
| Il Banco riaccende il ruolo. | Lo stesso token torna a funzionare se è ancora valido. |
| Assistente spento in «Assistenti ammessi» che chiama uno strumento o chiede un rinnovo. | Rifiuto come per un assistente non ammesso, collegamento ancora aperto. |
| Nuovo collegamento dall’assistente spento. | Nessun codice emesso. |
| Il Banco riaccende l’assistente. | Lo stesso collegamento riprende se il token di rinnovo è ancora valido. |
| Conferma di un’azione preparata dall’assistente spento. | PICUS risponde `409`. L’annullamento resta possibile. |
| Codice di autorizzazione scambiato dopo lo spegnimento. | `access_denied`, nessun collegamento. |

Le chiamate leggono gli interruttori dei ruoli e degli assistenti da una copia che dura al più 2 secondi. I casi sono in `CollegamentoAssistentiPostgresTest`. La misura sui 5 secondi con assistenti di tutti i ruoli si prova sulla demo.
