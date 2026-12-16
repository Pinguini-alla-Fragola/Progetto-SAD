# QS-8F Tracciabilità delle operazioni degli assistenti AI

**Attributo di qualità** · Tracciabilità

**Priorità proposta** · P2

**Motivazione.** Il Banco deve poter ricostruire quali operazioni sono state richieste e con quale esito. Gli argomenti e le risposte degli strumenti restano fuori dal registro.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| Un assistente AI, il titolare del collegamento e il Banco. | L’assistente si collega e invoca strumenti con esiti diversi. La persona conferma o annulla in chat o nel sito. Il Banco scollega l’assistente. | PICUS è operativo. | Il registro delle operazioni. | PICUS annota collegamento, chiamate anche di lettura, conferme, annullamenti e disconnessioni disposte dal Banco. La voce riporta istante, account, ruolo, IP se disponibile, operazione, esito e riferimento pertinente. | **100%** delle operazioni previste registrate. **Zero** argomenti, risultati o testi nel registro. |

## Approccio di verifica

Confrontare le operazioni eseguite con le voci visibili al Banco nel registro, anche tramite Logs › Assistenti collegati › Operazioni. Per ogni chiamata controllare nome dello strumento ed esito. Per ogni conferma o annullamento controllare il riferimento all’azione.

| Caso | Esito atteso |
| --- | --- |
| Primo scambio di token dopo il consenso. | Voce `ASSISTENTE_COLLEGATO` riuscita. |
| Chiamata riuscita di `chi_sono`, con la versione nuova e con quella precedente del protocollo. | Due voci `ASSISTENTE_STRUMENTO` riuscite, con risorsa `chi_sono`. |
| Argomento non previsto, permesso mancante, errore inatteso. | Voci con esito non valido, negato, errore. |
| `segna_notifiche_lette`, eseguita senza conferma. | Voce `ASSISTENTE_STRUMENTO` con risorsa `segna_notifiche_lette`. |
| Azione confermata o rifiutata nella chat. | Voce `ASSISTENTE_AZIONE_CONFERMATA` o `ASSISTENTE_AZIONE_ANNULLATA`. |
| Azione confermata o annullata dalla notifica «Da confermare» o dalla pagina. | Le stesse voci, con chi ha confermato. |
| Il Banco scollega l’assistente di un account. | Voce `ASSISTENTE_SCOLLEGATO_DAL_BANCO`, con l’account del Banco che ha scollegato. |

I casi sono in `CollegamentoAssistentiPostgresTest`, `StrumentiAssistentiTest` e `AzioniAssistentiPostgresTest`.
