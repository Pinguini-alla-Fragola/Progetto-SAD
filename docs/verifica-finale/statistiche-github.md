# PICUS GR01 · Evidenze GitHub per il questionario di fine corso

Le risposte numeriche alle domande 56–59 restano in attesa della chiusura del lavoro e della conferma del Product Owner. La rilevazione del 15 dicembre 2026 serve a verificare le fonti. La domanda 60 ha già evidenze consultabili.

## 56 e 58 · Piano iniziale e aggiunte

La fonte di partenza è il [Project del gruppo](https://github.com/orgs/Pinguini-alla-Fragola/projects/2), confrontato con le [milestone di PICUS](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/milestones?state=all) e la cronologia delle singole issue. Si considerano le issue del repository, aperte e chiuse, comprese quelle archiviate nel Project. Pull request e bozze sono escluse. Una storia e un suo task sono due issue distinte se entrambe rientrano nel piano.

| Iterazione | Giorni inclusi, ora italiana | Aggiunte per la domanda 58 |
| --- | --- | --- |
| S1 · Preparazione | 15 ottobre – 4 novembre 2026 | Da consolidare |
| S2 · Costruzione 1 | 5 – 18 novembre 2026 | Da consolidare |
| S3 · Costruzione 2 | 19 novembre – 2 dicembre 2026 | Da consolidare |
| S4 · Costruzione 3 e finalizzazione | 4 – 16 dicembre 2026 | Da consolidare |

Per ricostruire il piano si confrontano la data di assegnazione del valore *Iteration* e gli eventi di inserimento e rimozione della milestone. Il criterio operativo proposto include nel piano il primo giorno di planning, in linea con il [criterio di progetto](../../.github/SETUP.md). Se esiste un verbale o una fotografia del backlog alla chiusura del planning, quella fonte prevale. Le assegnazioni successive, ma precedenti alla fine dell’iterazione, sono aggiunte. Un passaggio programmato e poi annullato prima dell’avvio va escluso da quello sprint.

Per la **56** il denominatore è l’unione degli ID delle issue presenti nei quattro piani iniziali. Il numeratore contiene le issue dello stesso insieme completate al momento del consuntivo. Una issue spostata tra sprint conta una volta sola. Una chiusura con motivo *not planned* non vale come completamento. Le aggiunte entrano nel denominatore solo se fanno anche parte di un piano iniziale.

Per la **58** si contano gli ID distinti aggiunti durante ciascuno sprint. Rimuovere e reinserire una issue nello stesso sprint non genera una seconda aggiunta. La presenza di una issue nel Project o la data della sua creazione, da sole, non provano quando sia entrata in un’iterazione.

### Casi da verificare prima del consuntivo

- Il [burndown](../../scripts/burndown.py) misura punti dei task e nello Sprint 4 consente di retrodatare l’ingresso tramite *Start date*. Per questo le date retrodatate non determinano le aggiunte.
- Lo storico del valore *Iteration* può essere incompleto. La [#18](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/18) mostra uno spostamento tra milestone senza un’iterazione attuale. La [#33](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/33) mostra anche il vecchio nome della milestone S4. Occorre confrontare questi passaggi con la pianificazione effettiva.
- Nel rilevamento preliminare il bug [#666](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/666) non ha né milestone né iterazione. L’eventuale inclusione tra le aggiunte richiede un riscontro sul piano. Il collegamento alla verifica della domanda 60 resta valido.

Il [perimetro proposto il 4 novembre](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/7756c06f7b4e1a0e72ae4e6832832267d3d0009d/docs/requirements/proposta-mvp.md) compare nella [prima review](../reviews/review-iterazione-1.pptx) alla tavola 06/08 e torna come obiettivo nella [seconda review](../reviews/review-iterazione-2.pptx) alla slide 3. Le storie #25, #28 per la porzione del percorso, #48, #49, #51 e #52 risultano assegnate alla milestone S2 il 7 novembre. Le fonti documentano un perimetro già definito prima della registrazione su GitHub. Per distinguere la registrazione tardiva da un’aggiunta allo sprint occorre confrontare queste date con il planning.

## 57 e 59 · Review di altri membri prima del merge

La **57** comprende [tutte le pull request integrate nel repository](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pulls?q=is%3Apr+is%3Amerged), qualunque sia il ramo di destinazione. La **59** limita lo stesso insieme alle PR con data di merge nelle finestre della tabella. Il 3 dicembre cade tra due iterazioni e rientra solo nella 57. La data di creazione della PR non determina il periodo.

Ogni PR compare una volta nel denominatore, anche se aperta da un bot. Entra nel numeratore se almeno un altro [membro del gruppo](../../README.md) ha inviato una review GitHub entro il merge. Si considerano approvazioni, richieste di modifica e review inviate con commenti. Una review successivamente revocata documenta comunque una revisione svolta. Restano esclusi bot come revisori, autore della PR, utenti esterni, richieste di review, bozze, semplici commenti nella conversazione e interventi successivi al merge.

Per entrambe le domande si riporta il rapporto fra PR con review e PR integrate. Se nessuna PR è stata integrata nelle finestre della 59, la risposta prevista è «nessuna pull request integrata».

## 60 · Esempio verificabile, accesso con passkey

Durante il [collaudo #318](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/318) è emerso il [difetto #666](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/666). Con una richiesta JSON priva di un oggetto credenziale valido, l’accesso restituiva HTTP 400. La [PR #691](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/691) ha allineato la risposta al contratto previsto, con HTTP 401 generico e nessuna sessione autenticata.

Il [test di regressione su PostgreSQL](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/05dc2f7b73c3cdd106234e02d61247ced1507c59/src/test/java/it/unina/picus/utenze/web/PasskeyAccessoPostgresTest.java#L334-L339) copre sei varianti della richiesta. Il [rapporto di collaudo](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/docs/collaudo-passkey.md), aggiornato con la [PR #673](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/673), documenta la ripetizione del 15 dicembre su [`7b0abb5`](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/7b0abb5f97819bc84733842693870e1c37b9f21a) dopo la correzione. La verifica del codice HTTP si basa sul test automatico. La prova fisica precedente riguarda il flusso di accesso.
