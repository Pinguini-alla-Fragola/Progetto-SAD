# ADR-002 · Un solo stato per la richiesta e il suo appuntamento

- **Stato** Accettata
- **Data** 2026-11-07, aggiornata il 2026-12-10
- **Responsabile** @salvatoredc04
- **Riferimenti** [#76](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/76) · [#29](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/29) · [#48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/48) · [#49](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/49) · [#51](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/51) · [#52](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/52) · [#54](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/54) · [Regole per richiesta e accordo](../requirements/regole-funzionali.md#richiesta-e-accordo) · [Regole per annullare](../requirements/regole-funzionali.md#matrice-di-annullamento)

## Decisione

**La richiesta e l’appuntamento condividono un solo stato.** Se un erogatore rifiuta il
contatto, il Banco può cercarne un altro. Solo il rifiuto definitivo del Banco chiude la pratica
come *Rifiutata*.

| Da | A | Quando |
| --- | --- | --- |
| Avvio | Creata | La OPT invia una richiesta valida. |
| Creata | Presa in carico | Il Banco prende in carico la richiesta. |
| Presa in carico | In programmazione | Il Banco assegna un erogatore che ha dato disponibilità. |
| Presa in carico | Rifiutata | Il Banco ha esaurito le opzioni compatibili e nessun contatto attende risposta. |
| In programmazione | Confermata | Il Banco registra l’accordo completo, con o senza una proposta accettata. |
| In programmazione | Rifiutata | Il Banco chiude la trattativa senza accordo. |
| Creata, Presa in carico, In programmazione, Confermata o Rifiutata | Annullata | Il Banco, la OPT titolare o l’erogatore assegnato annulla la richiesta. Il motivo è facoltativo solo da Creata. |
| In programmazione o Confermata | Annullata | PICUS annulla automaticamente la pratica quando il Banco revoca l’account dell’erogatore assegnato (`annullaPerRevocaErogatore()`). |

```mermaid
stateDiagram-v2
    [*] --> Creata
    Creata --> PresaInCarico: presa in carico
    PresaInCarico --> InProgrammazione: assegnazione
    PresaInCarico --> Rifiutata: rifiuto
    InProgrammazione --> Confermata: conferma dell'accordo
    InProgrammazione --> Rifiutata: rifiuto
    Creata --> Annullata
    PresaInCarico --> Annullata
    InProgrammazione --> Annullata
    Confermata --> Annullata
    Rifiutata --> Annullata
    Annullata --> [*]
```

## Ricerca, accordo e annullamento

- **Ricerca.** Il Banco contatta un erogatore per volta. Finché attende la risposta, non può
  interpellarne un altro né rifiutare la richiesta. Può ritirare il contatto, escludendo
  quell’erogatore per la pratica
  ([Q-19](../requirements/open-questions.md#q-19-erogatore-senza-risposta)). Se la misura lo
  consente, il Banco può interpellare il Centro PICUS a distanza dopo aver esaurito le opzioni
  locali.
- **Accordo.** Il Banco invia la prima proposta. Il Banco e l’erogatore possono rispondere con
  un assenso o una controproposta. Solo la conferma del Banco salva insieme l’appuntamento
  completo e lo stato *Confermata*. In presenza il Banco registra luogo, nome, cognome e
  telefono del referente. Per un incontro a distanza aggiunge il link solo quando conferma.
- **Annullamento manuale.** PICUS conserva i dettagli, chiude la ricerca e avvisa le altre
  parti. Chi annulla non riceve l’avviso. Se annulla il Banco, tutti i suoi account sono
  esclusi. Ripetere l’annullamento lascia la pratica invariata e non genera nuovi avvisi.
- **Revoca dell’erogatore.** PICUS registra il motivo e avvisa le parti. La coda
  `richieste_annullamenti_revoca` permette di completare gli annullamenti anche dopo un riavvio.
  I casi ancora aperti sono in
  [Q-22](../requirements/open-questions.md#q-22-ciclo-di-vita-da-confermare).

## Cosa vede il browser

`GET /api/richieste/{id}/azioni` indica quali comandi sono disponibili e perché gli altri sono
bloccati. Il server legge stato, azioni e contatti nella stessa transazione `REPEATABLE READ`,
così la pagina mostra dati coerenti anche quando un altro utente interviene nello stesso
momento.

| Campo JSON | Significato |
| --- | --- |
| `etichettaStato` | Nome dello stato mostrato all’utente. Per entrambi i percorsi di rifiuto il titolo è «Nessun erogatore disponibile» ([Q-17](../requirements/open-questions.md#q-17-indicazione-del-rifiuto)). |
| `esito` | Vale `true` per una richiesta Confermata, Rifiutata o Annullata, uscita dalla coda del Banco. |
| `tappa` | Ultima fase raggiunta, da 0 (Creata) a 3 (Confermata), oppure `null` se ignota. Una richiesta rifiutata o annullata conserva la fase raggiunta prima della chiusura. |

## Se la pratica cambia mentre è aperta

Per rifiutare, confermare o annullare, il browser può indicare lo stato letto con l’intestazione
`If-Match`, per esempio `If-Match: "IN_PROGRAMMAZIONE"`. La conferma può includere anche la
`revisione` delle proposte. Se un valore inviato è superato, il server respinge il comando con
HTTP 409 e codice `PRATICA_CAMBIATA`.

Il [controllo di If-Match](../../src/main/java/it/unina/picus/richieste/web/StatoVistoHttp.java)
usa il confronto forte (RFC 9110, sezione 13.1.1).

- Se manca l’intestazione o contiene soltanto `*`, il server valuta il comando sulla pratica
  corrente.
- In un elenco, almeno un tag forte deve indicare lo stato corrente. I tag deboli (`W/"…"`) e
  gli stati sconosciuti non valgono.
- Le virgole separano i tag solo fuori dalle virgolette. Un valore malformato, incluso un `*`
  senza virgolette in un elenco, non corrisponde ad alcuno stato.

## Regole di dominio e storico

Il pattern State assegna a ciascuno stato i passaggi e i comandi consentiti
(`StatoPratica.successori()` e `azioniAmmesse()`). Il salvataggio verifica lo stato di partenza
e impedisce che due comandi concorrenti completino la stessa transizione. Una nuova transizione
richiede una regola di dominio e le relative prove.
[PR #331](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/331)

`richieste_transizioni` registra ogni cambio di stato con il suo istante. PICUS salva l’istante
dell’esito anche in `esito_il` sulla richiesta. Contatti e risposte hanno uno storico separato.
