# Pianificazione e lavoro su GitHub

Il gruppo ha completato **124 delle 125 issue pianificate all’inizio delle quattro iterazioni**. Il **199/199** della quarta review indica invece le issue chiuse nella milestone dello Sprint 4. La milestone comprende il lavoro aggiunto durante lo sprint e le issue ritirate.

## Le quattro iterazioni

| Iterazione e periodo del 2026 | Completate sul piano iniziale | Aggiunte | PR con review sul totale integrato |
| --- | ---: | ---: | ---: |
| S1 · 15 ottobre – 4 novembre | 10/10 | 0 | 16/17 |
| S2 · 5–18 novembre | 6/6 | 22 | 31/36 |
| S3 · 19 novembre – 2 dicembre | 59/59 | 1 | 52/57 |
| S4 · 4–16 dicembre | 49/50 | 152 | 195/203 |
| **Totale** | **124/125** | **175** | **294/313** |

Abbiamo ricostruito le issue dal [Project di GR01](https://github.com/orgs/Pinguini-alla-Fragola/projects/2), dalle [milestone](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/milestones?state=all) e dalla cronologia delle assegnazioni del 16 dicembre alle 15:06, ora italiana. Per le PR il prospetto include il [merge della #438](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/438) delle 16:17.

## Come si arriva alle 199 chiusure

Delle 50 issue del piano iniziale dello Sprint 4, 49 sono state completate. Il 9 dicembre il gruppo ha [ritirato la #264](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/264#issuecomment-7553314461). Durante lo sprint sono entrate altre 152 issue. Di queste, 146 sono state completate e sei ritirate in seguito alla [decisione sui dati degli operatori](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/361#issuecomment-7553315860).

| Perimetro dello Sprint 4 | Completate | Ritirate | Chiuse |
| --- | ---: | ---: | ---: |
| Piano iniziale | 49 | 1 | 50 |
| Aggiunte | 146 | 6 | 152 |
| **Iterazione del Project** | **195** | **7** | **202** |
| **[Milestone dello Sprint 4](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/milestone/4?closed=1)** | **192** | **7** | **199** |

La differenza è di tre issue completate. [#532](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/532), [#550](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/550) e [#581](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/581) appartengono all’iterazione e sono prive di milestone. La [#732](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/732) rimane fuori dallo sprint.

## Come leggiamo le review

Una PR conta una volta se, prima del merge, almeno un altro membro del gruppo ha inviato una review formale con commenti, un’approvazione o una richiesta di modifiche. Una review successivamente revocata documenta comunque il lavoro svolto. Sono esclusi i bot, le autorevisioni, i commenti nella conversazione e le sole richieste di review.

Le slide riportano **193/200** per lo Sprint 4 alla rilevazione della mattina. In seguito sono confluite la [#688](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/688), con il solo intervento dell’autore, la [#734](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/734) e la [#438](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/438#pullrequestreview-6320507202), entrambe con review di un altro componente. Il totale dello sprint passa così a **195/203** e quello del progetto a **294/313**.

## Criteri di ricostruzione del piano

Ogni storia e ogni attività tecnica hanno un identificativo distinto. Il piano comprende le issue concordate al planning, anche quando il gruppo le ha registrate più tardi. Gli ingressi successivi contano una volta per issue e iterazione. Per lo Sprint 4 le date di inizio sono state uniformate per il [burndown](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/087c7a70512a317f2e7e6ff9578592922b244df7/scripts/burndown.py). Perciò abbiamo verificato la cronologia degli ingressi nel Project.

- **S1.** Il gruppo ha registrato le dieci attività da [S1-01](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/2) a [S1-10](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/11) nella stessa sessione di pianificazione.
- **S2.** Le sei storie figurano nella [proposta di MVP](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/7756c06f7b4e1a0e72ae4e6832832267d3d0009d/docs/requirements/proposta-mvp.md). La [#68](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/68) documenta l’accorpamento della #53 nella #52.
- **S3.** Il piano comprende 15 storie e 44 attività. La [#200](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/200), assegnata alla milestone il 22 novembre, conta tra le aggiunte.
- **S4.** Le aggiunte includono sette epiche inserite nell’iterazione il 16 dicembre e cinque registrazioni retroattive di issue già chiuse. La data di ingresso misura quando l’issue è entrata nello sprint.

## Una correzione tracciabile

Durante il [collaudo delle passkey](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/318) una richiesta senza credenziale valida restituiva HTTP 400. Il [bug #666](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/666) ha portato alla [correzione #691](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/691). Il server risponde ora con HTTP 401 generico e lascia l’utente fuori dalla sessione autenticata.

Il [test di regressione](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/05dc2f7b73c3cdd106234e02d61247ced1507c59/src/test/java/it/unina/picus/utenze/web/PasskeyAccessoPostgresTest.java#L334-L339) copre sei varianti della richiesta. La [CI](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49382268929) documenta la verifica automatica. Il [verbale sulle passkey](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/087c7a70512a317f2e7e6ff9578592922b244df7/docs/altro/collaudo-passkey.md) descrive la prova con dispositivi fisici.
