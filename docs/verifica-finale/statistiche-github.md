# PICUS GR01 · Consuntivo GitHub

Il gruppo ha completato **124 delle 125 issue dei piani iniziali**. Delle 310 pull request integrate, **292** hanno ricevuto almeno una review di un altro componente prima del merge. La rilevazione del 16 dicembre 2026, dalle 10:12 alle 10:13 ora italiana, comprende 392 issue e 310 PR integrate. Il ramo principale puntava a [`87a3a48`](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/87a3a481fa452ff97599b0fa0d29822a19039b58) per l’intera lettura.

## Risposte 56–59

| Iterazione | Periodo 2026, estremi inclusi | Completate del piano iniziale | Issue aggiunte | PR con review sul totale integrato |
| --- | --- | ---: | ---: | ---: |
| S1 · Preparazione | 15 ottobre – 4 novembre | 10/10 | 0 | 16/17 |
| S2 · Costruzione 1 | 5 – 18 novembre | 6/6 | 22 | 31/36 |
| S3 · Costruzione 2 | 19 novembre – 2 dicembre | 59/59 | 1 | 52/57 |
| S4 · Costruzione 3 e finalizzazione | 4 – 16 dicembre | 49/50 | 152 | 193/200 |
| **Quattro iterazioni** | **Fino alla rilevazione** | **124/125** | **175** | **292/310** |

Per la domanda 56 ogni issue pianificata conta una sola volta nel progetto. Per la 58 contiamo gli ingressi dopo il planning, una volta per issue e iterazione. Le domande 57 e 59 hanno lo stesso risultato. Tutte le PR integrate nel progetto rientrano nelle quattro finestre, senza merge il 3 dicembre, giorno tra S3 e S4.

### Sprint 4 · Scheda della review

La [#264](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/264#issuecomment-7553314461) è entrata nel piano il 4 dicembre. Il 9 dicembre il gruppo ha ritirato la proposta di pubblicare le fasce di disponibilità delle OPT. Rimane tra le 50 pianificate. GitHub la indica come *not planned*, quindi le completate sono 49.

Delle 152 aggiunte, 146 risultano completate e sei ritirate (#361–365 e #367). La [decisione sui dati dell’operatore](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/361#issuecomment-7553315860) spiega il ridimensionamento del lavoro. Il totale di S4 è quindi di 202 issue, 195 completate e sette ritirate. Le 152 aggiunte comprendono cinque registrazioni retroattive (#274, #276, #278, #280 e #282) inserite il 6 dicembre, già chiuse il 2. Il conteggio descrive gli ingressi nel backlog dello sprint.

Alla rilevazione le uniche issue aperte nel repository erano il [bug del calendario #731](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/731) e le [verifiche manuali #732](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/732). Entrambe sono prive di iterazione e milestone. La #732 resta nel backlog fuori S4 per decisione del PO.

## Come abbiamo ricostruito il piano

Abbiamo confrontato il [Project del gruppo](https://github.com/orgs/Pinguini-alla-Fragola/projects/2), comprese le voci archiviate, con le [milestone](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/milestones?state=all) e la cronologia delle assegnazioni. Una storia e un suo task sono issue distinte. Contiamo solo gli ID del repository, escludendo bozze e PR. Il [criterio di progetto](../../.github/SETUP.md) comprende il primo giorno di planning. Le evidenze del piano iniziale prevalgono sulla data di registrazione. Nello Sprint 4 le date di inizio sono state uniformate per il [burndown](../../scripts/burndown.py), quindi usiamo le date effettive di ingresso nell’iterazione.

- **S1.** Ricostruiamo il piano dai dieci task consecutivi [S1-01](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/2) – [S1-10](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/11), creati in sequenza il 16 ottobre dalle 00:01 alle 00:17 e assegnati subito alla milestone. Il gruppo ha registrato il campo *Iteration* il 18 ottobre. Le Epic e le storie prodotte con le attività #5–7 e #10 sono confluite nel backlog di prodotto.
- **S2.** Le sei storie #25, #28 per il percorso MVP, #48, #49, #51 e #52 figurano nella [proposta del 4 novembre](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/7756c06f7b4e1a0e72ae4e6832832267d3d0009d/docs/requirements/proposta-mvp.md), nella [prima review](../reviews/review-iterazione-1.pptx) alla tavola 06/08 e nella [seconda review](../reviews/review-iterazione-2.pptx) alla slide 3. La registrazione del 7 novembre formalizza questo piano. La [PR #68](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/68) documenta l’accorpamento della #53 nella #52 prima dell’inizio di S2.
- **S3.** Il piano comprende 15 storie e 44 task registrati il 19 novembre. Il [task #200](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/200), figlio della #24, risulta nella milestone dal 22 novembre. La [PR #250](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/250) documenta la sua integrazione. Lo contiamo tra le aggiunte anche se manca il campo *Iteration*.
- **S4.** Abbiamo escluso le storie spostate su S2 e S3 prima del 4 dicembre. Le Epic #18, #19, #20, #22 e #23 erano nella milestone generale dal 4 novembre. Il gruppo le ha inserite nell’iterazione il 16 dicembre insieme alle Epic #293 e #599. Tutte e sette contano tra le aggiunte. Anche #532, #550 e #581 sono entrate nell’iterazione il 16 dicembre, senza milestone.

Le 300 issue attribuite alle iterazioni si riconciliano con le 392 del repository. Restano 91 issue senza assegnazione a uno sprint e la #53 accorpata.

## Criterio di review

Per ogni [PR integrata](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pulls?q=is%3Apr+is%3Amerged) consideriamo il momento del merge in ora italiana, qualunque sia il ramo di destinazione. Il numeratore richiede una review formale inviata da almeno un altro [membro del gruppo](../../README.md) entro quel momento. Contano approvazioni, richieste di modifica e review inviate con commenti. Una review successivamente revocata documenta comunque il lavoro svolto, come nelle PR #68, #86 e #389. Escludiamo le autorevisioni, i bot come revisori, gli utenti esterni, le richieste di review, le bozze, i semplici commenti nella conversazione e le review successive al merge. Più review sulla stessa PR valgono una sola volta.

## 60 · Esempio verificabile, accesso con passkey

Durante il [collaudo #318](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/318) è emerso il [difetto #666](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/666). Una richiesta JSON priva di un oggetto credenziale valido restituiva HTTP 400. La [PR #691](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/691) ha ripristinato HTTP 401 generico senza sessione autenticata.

Il [test di regressione su PostgreSQL](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/05dc2f7b73c3cdd106234e02d61247ced1507c59/src/test/java/it/unina/picus/utenze/web/PasskeyAccessoPostgresTest.java#L334-L339) copre sei varianti della richiesta. La [CI](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49382268929) e il [verbale di collaudo](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/docs/collaudo-passkey.md), aggiornato con la [PR #673](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/673), documentano la verifica. Il test automatico controlla il codice HTTP. La prova fisica riguarda il flusso di accesso.
