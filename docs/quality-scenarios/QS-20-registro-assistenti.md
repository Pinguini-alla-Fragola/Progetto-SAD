# QS-20 Ogni chiamata di un assistente AI resta nel registro

**Attributo di qualità** · Tracciabilità

**Priorità proposta** · P2

**Motivazione.** Il Banco deve poter ricostruire cosa hanno fatto gli assistenti collegati, senza che il registro diventi un archivio di dati.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| Un assistente AI collegato a un account. | L’assistente si collega e chiama degli strumenti, con esiti diversi: riuscita, argomenti sbagliati, permesso mancante, errore inatteso. | PICUS è in normale operatività. | Il registro delle operazioni. | Una voce per il collegamento e una per ogni chiamata di strumento, con istante, account, ruolo, indirizzo IP, strumento ed esito. Il Banco le legge dal registro come le altre operazioni. | **100%** delle chiamate registrate; **zero** argomenti, risultati o testi nel registro. |

## Approccio di verifica

| Caso | Esito atteso |
| --- | --- |
| Primo scambio di token dopo il consenso. | Voce `ASSISTENTE_COLLEGATO` riuscita. |
| Chiamata riuscita di `chi_sono`, con la versione nuova e con quella precedente del protocollo. | Due voci `ASSISTENTE_STRUMENTO` riuscite, con risorsa `chi_sono`. |
| Argomento non previsto, permesso mancante, errore inatteso. | Voci con esito non valido, negato, errore. |

I casi sono in `CollegamentoAssistentiPostgresTest` e `StrumentiAssistentiTest`; quando arrivano le azioni da confermare, la voce della conferma indica anche chi ha confermato.
