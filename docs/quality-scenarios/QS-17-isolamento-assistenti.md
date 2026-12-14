# QS-17 Un assistente AI resta nel perimetro del suo account

**Attributo di qualità** · Sicurezza

**Priorità proposta** · P1

**Motivazione.** Un assistente collegato lavora per un solo account: non deve vedere i dati di un’altra organizzazione, né continuare a lavorare con un token che non vale più.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| L’assistente AI collegato all’account della **OPT A**. | L’assistente chiede il dettaglio di una richiesta della **OPT B**; poi chiama `/mcp` con un token emesso per un’altra risorsa; poi con un token emesso prima che l’account cambiasse password o fosse revocato. | PICUS è in normale operatività; gli assistenti delle OPT sono accesi e il client è tra gli assistenti ammessi e accesi dal Banco. | Il server di autorizzazione, la catena di sicurezza di `/mcp` e gli strumenti dell’assistente. | PICUS rifiuta tutte e tre le chiamate e, nel terzo caso, chiude il collegamento. | **Zero dati** della OPT B restituiti; `401` per il token di un’altra risorsa; `401` **già alla prima chiamata** dopo il cambio di password o la revoca. |

## Approccio di verifica

Usare account, client e richieste sintetici. Collegare l’assistente con il flusso completo (consenso nel browser, PKCE, scambio del codice) e verificare che `chi_sono` risponda prima di ogni caso.

| Caso | Esito atteso |
| --- | --- |
| Chiamata a `/mcp` senza token o con un token non firmato da PICUS. | `401` con l’indirizzo dei metadati della risorsa in `WWW-Authenticate`. |
| Lo stesso token, dopo che la OPT A ha cambiato password. | `401` e collegamento chiuso. |
| Lo stesso token, dopo che la OPT A ha scollegato l’assistente o il Banco l’ha scollegato. | `401`. |
| Collegamento da un client il cui host non è tra gli assistenti ammessi. | Nessun codice emesso; la pagina dice «Questo assistente non è ancora ammesso: abbiamo avvisato il Banco.» e il Banco trova un solo tentativo in sospeso per host e account. |
| Documento del client il cui nome punta a un indirizzo pubblico al controllo e poi a uno interno. | PICUS si collega solo all’indirizzo verificato; nessuna richiesta verso la rete interna. |
| Il Banco scollega il collegamento della OPT A da Logs › «Assistenti collegati». | Il collegamento si chiude; il registro ha `ASSISTENTE_SCOLLEGATO_DAL_BANCO`. Una OPT o un operatore che chiama la stessa API riceve `403`. |
| Un token di rinnovo già sostituito usato di nuovo. | `invalid_grant` e collegamento chiuso. |
| La pagina del consenso aperta da un altro account con lo stesso `state`. | «Collegamento non valido», nessun codice emesso. |
| Una pagina web di un altro sito chiama `/mcp` con un token valido. | `403`. |
| `dettaglio_richiesta` su una richiesta della OPT B. | Lo stesso errore di una richiesta inesistente, zero dati. |

I casi del collegamento sono in `CollegamentoAssistentiPostgresTest`, l’ultimo in `StrumentiLetturaPostgresTest`.
