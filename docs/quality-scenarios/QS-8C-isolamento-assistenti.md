# QS-8C Isolamento degli assistenti AI tra account

**Attributo di qualità** · Sicurezza

**Priorità proposta** · P1

**Motivazione.** Il collegamento vale solo per chi lo ha autorizzato. PICUS deve impedire l’accesso alle pratiche estranee e bloccare l’uso delle credenziali precedenti dopo un cambio di password o una revoca.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| L’assistente AI collegato all’account della **OPT A**. | L’assistente chiede una pratica della **OPT B**, poi usa un token destinato a un’altra risorsa. Infine ripete la chiamata dopo il cambio di password o la revoca dell’account. | PICUS è operativo. Il Banco ha abilitato le OPT e ammesso l’assistente. | Il server di autorizzazione, i filtri di `/mcp` e gli strumenti dell’assistente. | PICUS rifiuta le tre chiamate. Al cambio di password o alla revoca chiude il collegamento. | **Zero dati** della OPT B. `401` per il token di un’altra risorsa e **già alla prima chiamata** successiva al cambio di password o alla revoca. |

## Approccio di verifica

Usare account, client e richieste sintetici. Collegare l’assistente con il flusso completo (consenso nel browser, PKCE, scambio del codice) e verificare che `chi_sono` risponda prima di ogni caso.

| Caso | Esito atteso |
| --- | --- |
| Chiamata a `/mcp` senza token o con un token non firmato da PICUS. | `401` con l’indirizzo dei metadati della risorsa in `WWW-Authenticate`. |
| Lo stesso token, dopo che la OPT A ha cambiato password. | `401` e collegamento chiuso. |
| Lo stesso token, dopo che la OPT A ha scollegato l’assistente o il Banco l’ha scollegato. | `401`. |
| Collegamento da un client il cui host non è tra gli assistenti ammessi. | PICUS non emette il codice e avvisa il Banco. Compare un solo tentativo in sospeso per dominio e account. |
| Documento del client il cui nome punta a un indirizzo pubblico al controllo e poi a uno interno. | PICUS si collega solo all’indirizzo verificato. Nessuna richiesta verso la rete interna. |
| Il Banco scollega l’assistente della OPT A da Logs › «Assistenti collegati». | Il collegamento si chiude. Il registro ha `ASSISTENTE_SCOLLEGATO_DAL_BANCO`. Una OPT o un operatore che chiama la stessa API riceve `403`. |
| Riuso del token di rinnovo immediatamente precedente. | `invalid_grant` e collegamento chiuso. |
| Riuso di un token di rinnovo più vecchio. | `invalid_grant`. Il token corrente resta utilizzabile. PICUS conserva solo le impronte del token corrente e di quello immediatamente precedente. |
| La pagina del consenso aperta da un altro account con lo stesso `state`. | «Collegamento non valido», nessun codice emesso. |
| Una pagina web di un altro sito chiama `/mcp` con un token valido. | `403`. |
| `dettaglio_richiesta` su una richiesta della OPT B. | Lo stesso errore di una richiesta inesistente, zero dati. |

`CollegamentoAssistentiPostgresTest` verifica il collegamento e la validità dei token. `StrumentiLetturaPostgresTest` verifica l’isolamento delle pratiche.
