# QS-01B · Annullamento di una pratica assegnata a un collega

**Soglia di sicurezza raggiunta** il 16 dicembre 2026 sul [commit 87a3a48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/87a3a481fa452ff97599b0fa0d29822a19039b58). Con la stessa sessione dell’operatore esterno pagato dal Banco, il server ha negato l’annullamento della pratica del collega e ha consentito quello della propria. La [scheda QS-01B](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/docs/quality-scenarios/QS-01B-annullamento-richieste.md) del software collaudato contiene due esempi sugli avvisi che la [versione aggiornata](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/eb46cb58bd9f8ab99201c027d6ba514002805c32/docs/quality-scenarios/QS-01B-annullamento-richieste.md) ha già allineato alla regola della [#383](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/383).

## Come ripetere la verifica

1. Avviare il [profilo demo](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/docker-compose.demo.yml) su volumi nuovi con la [fixture di coordinamento](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/scripts/db/demo-coordinamento.sql). Ambiente della prova del 16 dicembre dalle 10:40 alle 10:42, ora italiana, con Docker Compose 5.6.1, PostgreSQL 17 e migrazioni V96 e V3. L’applicazione è stata raggiunta via HTTP sulla sola interfaccia locale, porta 18091. La prova usa dati sintetici e l’opzione del Banco per l’oscuramento disattivata nel solo database temporaneo.
2. Lasciare un unico account Banco e l’operatore interno della demo. Aggiungere un operatore esterno pagato dal Banco abilitato alla misura M01 a Napoli. Impostare per OPT B l’offerta M01 tramite professionista. Usare sessioni distinte per Banco, OPT A richiedente, OPT B e i due operatori.
3. Far creare due richieste da OPT A. Tramite le API, il Banco le prende in carico, interpella gli erogatori, riceve la disponibilità, assegna R1 all’esterno e R2 all’interno e conferma entrambi gli appuntamenti in presenza. Su R2, prima di contattare l’interno, interpellare OPT B che risponde negativamente.
4. Dalla sessione dell’esterno, inviare prima per R2 e poi per R1 il comando `POST /api/richieste/{id}/annullamento` con il medesimo motivo valido «Annullamento di collaudo». Leggere il dettaglio del Banco prima e dopo e confrontare in PostgreSQL l’intera riga della pratica, i contatti e gli avvisi, escludendo da questi ultimi il solo campo di invio asincrono `da_inviare`.

## Risultati

| Pratica sintetica | Risposta e stato | Effetti |
| --- | --- | --- |
| R2 del collega · `412c3f7f-e094-492a-9eaa-91e6007a3fc5` | HTTP 403, corpo di 0 byte, ancora Confermata | Dettaglio API, pratica, contatti e avvisi invariati. Nessun avviso di annullamento. |
| R1 dell’esterno · `37432843-951a-4475-98c6-0fb4828d17a8` | HTTP 200, da Confermata ad Annullata | Un avviso per il Banco e uno per OPT A. R2 ancora invariata. |

Il confronto ha restituito la medesima impronta SHA-256 per i dati di R2 prima e dopo il diniego, `8faa688f9e0206b5eb0fb698996c719e44c92df8bd6b31a1138007607ace77aa`. L’impronta vale per questa esecuzione. Una nuova prova genera identificativi diversi.

### Controlli complementari

| Comando | HTTP | Stato e destinatari degli avvisi di annullamento |
| --- | ---: | --- |
| OPT B soltanto interpellata su R2 | 403 | Confermata, nessun avviso |
| Sessione dell’interno terminata mediante logout su R2 | 401 | Confermata, nessun avviso |
| Interno assegnato dopo nuovo accesso su R2 | 200 | Annullata, Banco e OPT A |
| OPT B assegnata tramite professionista | 200 | Annullata, Banco e OPT A |
| Banco su pratica assegnata a OPT B | 200 | Annullata, OPT A e OPT B |
| OPT A sulla propria pratica Creata senza motivo | 200 | Annullata, Banco |
| OPT A sulla propria pratica In programmazione con motivo | 200 | Annullata, Banco e operatore esterno |
| OPT A senza motivo da Presa in carico | 400 | Presa in carico, nessun avviso |

Le due righe del catalogo su 87a3a48 per Creata e In programmazione includono la OPT richiedente tra i destinatari quando è lei ad annullare. La [regola aggiornata](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/docs/requirements/regole-funzionali.md#L59) esclude l’autore del comando. I destinatari osservati seguono questa regola e coincidono con gli esempi della PR #438.

In una prima prova con oscuramento richiesto e servizio opzionale assente dal profilo demo, il comando autorizzato con motivo ha restituito HTTP 503 `MOTIVO_NON_REGISTRABILE`, come previsto dal [controller](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/main/java/it/unina/picus/richieste/web/AnnullamentoRichiesteController.java). Quella configurazione non permette di verificare il caso positivo in normale operatività. Restano distinte le prove del dialogo con oscuratore controllabile della [#732](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/732).

## Seconda esecuzione e riscontro in CI

Dalle 10:43 alle 10:44 abbiamo ripetuto i dieci casi con volumi nuovi e oscuramento attivo nella modalità di test della CI, limitata ai controlli di formato senza servizio esterno. Lo stato, il codice HTTP e i destinatari hanno coinciso in tutti e dieci i casi. La nuova R2 (`a3210dfa-ab5b-4544-aaf8-fecaabcac01b`) è rimasta Confermata con risposta 403 di zero byte. La nuova R1 (`c04d2891-2cfe-4c3a-b151-75485703a256`) è passata ad Annullata con risposta 200. Al termine di ciascuna prova sono stati rimossi i soli container, le reti e i volumi temporanei.

La [Java CI](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49755375215), archivio [report-test-java-3](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49755375215/artifacts/16979570545), riporta 153 casi eseguiti e superati per [AnnullamentoRichiestaIntegrazioneTest](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/test/java/it/unina/picus/richieste/web/AnnullamentoRichiestaIntegrazioneTest.java), inclusi l’invalidazione di sessione e il confronto degli avvisi. La CI usa i [controlli di formato](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/test/resources/application.properties#L7-L9). Le prove HTTP locali sono evidenze aggiuntive per QS-01B e non incrementano il totale dei test della CI.
