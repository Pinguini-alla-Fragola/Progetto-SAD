# QS-19 Il Banco spegne gli assistenti AI di un ruolo

**Attributo di qualità** · Disponibilità

**Priorità proposta** · P2

**Motivazione.** Il Banco deve poter fermare in qualsiasi momento gli assistenti di un ruolo, oppure un solo assistente per tutti i ruoli, per esempio dopo un uso scorretto, senza fermare il sito né gli altri assistenti.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| Un utente del Banco con le Impostazioni sbloccate. | Il Banco spegne «Assistenti AI» per gli operatori; poi spegne un assistente in «Assistenti ammessi». | Sono collegati assistenti diversi per tutti e tre i ruoli e stanno chiamando `/mcp`. | Gli interruttori del Banco e i controlli di ogni chiamata a `/mcp`. | Gli assistenti degli operatori, poi tutti i collegamenti dell’assistente spento, ricevono un errore; gli altri assistenti e il sito continuano. I collegamenti restano e ripartono se il Banco riaccende. | **Entro 5 secondi** zero chiamate riuscite degli assistenti spenti; **zero errori** nelle pagine del sito e nelle chiamate degli altri assistenti. |

## Approccio di verifica

| Caso | Esito atteso |
| --- | --- |
| Assistente di un ruolo spento che chiama uno strumento. | `403` con `assistenti_spenti`. |
| Lo stesso assistente che chiede un rinnovo. | `access_denied`, collegamento ancora aperto. |
| Il Banco riaccende il ruolo. | Lo stesso token torna a funzionare. |
| Assistente spento in «Assistenti ammessi» che chiama uno strumento o chiede un rinnovo. | Rifiuto come per un assistente non ammesso, collegamento ancora aperto. |
| Nuovo collegamento dall’assistente spento. | Nessun codice emesso. |
| Il Banco riaccende l’assistente. | Lo stesso collegamento torna a funzionare. |
| Conferma di un’azione preparata dall’assistente spento. | `409`; l’annullamento resta possibile. |
| Codice di autorizzazione scambiato dopo lo spegnimento. | `access_denied`, nessun collegamento. |

Le chiamate leggono gli interruttori dei ruoli e degli assistenti da una copia che dura al più 2 secondi. I casi sono in `CollegamentoAssistentiPostgresTest`; la misura sui 5 secondi con assistenti di tutti i ruoli si prova sulla demo.
