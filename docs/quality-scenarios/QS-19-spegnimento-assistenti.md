# QS-19 Il Banco spegne gli assistenti AI di un ruolo

**Attributo di qualità** · Disponibilità

**Priorità proposta** · P2

**Motivazione.** Il Banco deve poter fermare gli assistenti di un ruolo in qualsiasi momento, per esempio dopo un uso scorretto, senza fermare il sito né gli assistenti degli altri ruoli.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| Un utente del Banco con le Impostazioni sbloccate. | Il Banco spegne «Assistenti AI» per gli operatori. | Sono collegati assistenti di tutti e tre i ruoli e stanno chiamando `/mcp`. | Gli interruttori del Banco e i controlli di ogni chiamata a `/mcp`. | Gli assistenti degli operatori ricevono un errore chiaro; quelli di OPT e Banco e il sito continuano. I collegamenti restano e ripartono se il Banco riaccende. | **Entro 5 secondi** zero chiamate riuscite degli assistenti degli operatori; **zero errori** nelle pagine del sito e nelle chiamate degli altri ruoli. |

## Approccio di verifica

| Caso | Esito atteso |
| --- | --- |
| Assistente di un ruolo spento che chiama uno strumento. | `403` con `assistenti_spenti`. |
| Lo stesso assistente che chiede un rinnovo. | `access_denied`, collegamento ancora aperto. |
| Il Banco riaccende il ruolo. | Lo stesso token torna a funzionare. |
| Codice di autorizzazione scambiato dopo lo spegnimento. | `access_denied`, nessun collegamento. |

Le chiamate leggono gli interruttori da una copia che dura al più 2 secondi. I casi sono in `CollegamentoAssistentiPostgresTest`; la misura sui 5 secondi con assistenti di tutti i ruoli si prova sulla demo.
