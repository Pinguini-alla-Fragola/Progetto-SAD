# QS-17 Un assistente AI resta nel perimetro del suo account

**Attributo di qualità** · Sicurezza

**Priorità proposta** · P1

**Motivazione.** Un assistente collegato lavora per un solo account: non deve vedere i dati di un’altra organizzazione, né continuare a lavorare con un token che non vale più.

## Scenario

| Source | Stimulus | Environment | Artifact | Response | Response measure |
| --- | --- | --- | --- | --- | --- |
| L’assistente AI collegato all’account della **OPT A**. | L’assistente chiede il dettaglio di una richiesta della **OPT B**; poi chiama `/mcp` con un token emesso per un’altra risorsa; poi con un token emesso prima che l’account cambiasse password o fosse revocato. | PICUS è in normale operatività; gli assistenti delle OPT sono accesi e il client è di un dominio ammesso dal Banco. | Il server di autorizzazione, la catena di sicurezza di `/mcp` e gli strumenti dell’assistente. | PICUS rifiuta tutte e tre le chiamate e, nel terzo caso, chiude il collegamento. | **Zero dati** della OPT B restituiti; `401` per il token di un’altra risorsa; `401` **già alla prima chiamata** dopo il cambio di password o la revoca. |

## Approccio di verifica

Usare account, client e richieste sintetici. Collegare l’assistente con il flusso completo (consenso nel browser, PKCE, scambio del codice) e verificare che `chi_sono` risponda prima di ogni caso.

| Caso | Esito atteso |
| --- | --- |
| Chiamata a `/mcp` senza token o con un token non firmato da PICUS. | `401` con l’indirizzo dei metadati della risorsa in `WWW-Authenticate`. |
| Lo stesso token, dopo che la OPT A ha cambiato password. | `401` e collegamento chiuso. |
| Lo stesso token, dopo che la OPT A ha scollegato l’assistente o il Banco ha tolto il dominio del client. | `401`. |
| Un token di rinnovo già sostituito usato di nuovo. | `invalid_grant` e collegamento chiuso. |
| La pagina del consenso aperta da un altro account con lo stesso `state`. | «Collegamento non valido», nessun codice emesso. |
| Una pagina web di un altro sito chiama `/mcp` con un token valido. | `403`. |
| `dettaglio_richiesta` su una richiesta della OPT B. | Lo stesso errore di una richiesta inesistente, zero dati. |

I primi sei casi sono in `CollegamentoAssistentiPostgresTest`, l’ultimo in `StrumentiLetturaPostgresTest`.
