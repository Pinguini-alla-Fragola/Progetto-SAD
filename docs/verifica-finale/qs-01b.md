# QS-01B · Annullamento di una pratica assegnata a un collega

In due prove sul [commit 87a3a48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/87a3a481fa452ff97599b0fa0d29822a19039b58) l’operatore esterno ha potuto annullare la propria richiesta. Il server ha respinto il tentativo sulla pratica del collega. Stato, dati e avvisi di quella pratica sono rimasti invariati, come richiede [QS-01B](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/087c7a70512a317f2e7e6ff9578592922b244df7/docs/quality-scenarios/QS-01B-annullamento-richieste.md).

## Prova del 16 dicembre 2026

Il Banco ha confermato due appuntamenti e assegnato R1 all’operatore esterno e R2 a un collega interno. Prima di assegnare R2, aveva interpellato anche una seconda OPT che aveva rifiutato. Dalla stessa sessione dell’esterno abbiamo inviato il comando di annullamento prima per R2 e poi per R1, con lo stesso motivo valido.

| Richiesta | HTTP | Stato e avvisi |
| --- | --- | --- |
| R2 del collega | 403, risposta vuota | Resta *Confermata*. Nessun nuovo avviso. |
| R1 dell’operatore esterno | 200 | Passa ad *Annullata*. Ricevono un avviso il Banco e la OPT richiedente. |

Abbiamo confrontato il dettaglio restituito al Banco e i dati in PostgreSQL prima e dopo il diniego. Per R2 coincidevano la pratica, i contatti e gli avvisi, escluso il solo indicatore di invio asincrono.

## Controlli complementari

| Chi annulla e in quali condizioni | HTTP | Risultato |
| --- | --- | --- |
| OPT solo interpellata per R2 | 403 | R2 resta confermata. |
| Operatore interno dopo la disconnessione | 401 | R2 resta confermata. |
| Operatore interno dopo un nuovo accesso | 200 | Annullamento con avviso al Banco e alla OPT richiedente. |
| OPT assegnataria tramite professionista | 200 | Avviso al Banco e alla OPT richiedente. |
| Banco su richiesta assegnata a una OPT | 200 | Avviso alla OPT richiedente e all’assegnataria. |
| OPT richiedente, pratica *Creata* senza motivo | 200 | Avviso al Banco. |
| OPT richiedente, pratica *In programmazione* con motivo | 200 | Avviso al Banco e all’operatore esterno. |
| OPT richiedente, pratica *Presa in carico* senza motivo | 400 | Stato invariato e nessun avviso. |

## Ambiente e ripetibilità

Abbiamo ripetuto i dieci casi con dati sintetici e volumi nuovi nel [profilo demo](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/docker-compose.demo.yml) con PostgreSQL 17. La prima esecuzione aveva l’oscuramento disattivato, la seconda usava i [controlli di formato della CI](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/test/resources/application.properties#L7-L9). Tutti gli esiti coincidevano. In una prova preliminare con oscuramento obbligatorio e servizio esterno assente, il server aveva restituito 503 sul comando autorizzato.

Nella [CI della stessa versione](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49755375215) i 153 casi della [suite di integrazione](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/test/java/it/unina/picus/richieste/web/AnnullamentoRichiestaIntegrazioneTest.java) sono riusciti. Il conteggio della CI esclude le due prove locali.
