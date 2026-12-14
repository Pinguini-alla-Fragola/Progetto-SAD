# QS-20 Ogni chiamata di un assistente AI resta nel registro

**Attributo di qualità** · Tracciabilità

**Priorità proposta** · P2

**Motivazione.** Il Banco deve poter ricostruire cosa hanno fatto gli assistenti collegati, senza che il registro diventi un archivio di dati.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| Un assistente AI collegato a un account. | L’assistente si collega e chiama degli strumenti, con esiti diversi: riuscita, argomenti sbagliati, permesso mancante, errore inatteso. La persona conferma o annulla le azioni preparate, in chat o in PICUS; il Banco scollega l’assistente. | PICUS è in normale operatività. | Il registro delle operazioni. | Una voce per il collegamento, una per ogni chiamata di strumento, una per ogni conferma o annullamento e una per lo scollegamento deciso dal Banco, con istante, account, ruolo, indirizzo IP, strumento ed esito. Il Banco le legge dal registro come le altre operazioni, anche da «Operazioni» in Logs › «Assistenti collegati». | **100%** delle chiamate, delle conferme, degli annullamenti e degli scollegamenti registrati; **zero** argomenti, risultati o testi nel registro. |

## Approccio di verifica

| Caso | Esito atteso |
| --- | --- |
| Primo scambio di token dopo il consenso. | Voce `ASSISTENTE_COLLEGATO` riuscita. |
| Chiamata riuscita di `chi_sono`, con la versione nuova e con quella precedente del protocollo. | Due voci `ASSISTENTE_STRUMENTO` riuscite, con risorsa `chi_sono`. |
| Argomento non previsto, permesso mancante, errore inatteso. | Voci con esito non valido, negato, errore. |
| `segna_notifiche_lette`, eseguita senza conferma. | Voce `ASSISTENTE_STRUMENTO` con risorsa `segna_notifiche_lette`. |
| Azione confermata o rifiutata nella chat. | Voce `ASSISTENTE_AZIONE_CONFERMATA` o `ASSISTENTE_AZIONE_ANNULLATA`. |
| Azione confermata o annullata dalla notifica «Da confermare» o dalla pagina. | Le stesse voci, con chi ha confermato. |
| Il Banco scollega il collegamento di un account. | Voce `ASSISTENTE_SCOLLEGATO_DAL_BANCO`, con l’account del Banco che ha scollegato. |

I casi sono in `CollegamentoAssistentiPostgresTest`, `StrumentiAssistentiTest` e `AzioniAssistentiPostgresTest`.
