# QS-8E Disattivazione degli assistenti AI per ruolo o per singolo assistente

**Attributo di qualità** · Disponibilità

**Priorità proposta** · P2

**Motivazione.** Il Banco deve poter disattivare uno specifico assistente o tutti gli assistenti di un ruolo senza interrompere il funzionamento del sito e degli altri assistenti.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| Un utente del Banco autorizzato a modificare le impostazioni. | Il Banco disattiva gli assistenti di un ruolo oppure un singolo assistente. | PICUS è operativo, con assistenti attivi per il Banco, le OPT e gli operatori. | Le impostazioni del Banco e le funzioni degli assistenti AI. | PICUS blocca le operazioni degli assistenti disattivati, mantenendo disponibili il sito e gli altri assistenti. | Entro **5 secondi**, nessuna operazione degli assistenti disattivati va a buon fine. **Zero errori** nel sito e negli altri assistenti. |

## Approccio di verifica

Collegare più assistenti ai tre ruoli e simulare operazioni contemporanee. Verificare il comportamento di PICUS dopo la disattivazione e la successiva riattivazione.

| Caso | Esito atteso |
| --- | --- |
| Il Banco disattiva gli assistenti di un ruolo. | Solo gli assistenti di quel ruolo vengono bloccati. |
| Il Banco disattiva un singolo assistente. | L’assistente non può effettuare operazioni né avviare nuovi collegamenti. |
| L’utente prova a confermare un’azione preparata da un assistente disattivato. | PICUS impedisce la conferma, ma consente l’annullamento. |
| Il Banco riattiva il ruolo o l’assistente. | Gli assistenti riprendono a funzionare se il collegamento è ancora valido. |
| Gli altri utenti e assistenti continuano a utilizzare PICUS. | Le operazioni procedono senza interruzioni o errori. |
