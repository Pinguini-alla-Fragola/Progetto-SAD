# Test e copertura di PICUS

Il 16 dicembre la [CI del merge della #438](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49830765484) ha superato **5.473 verifiche Java** della webapp. Le **5.478 verifiche** indicate nelle slide corrispondono alla [CI della #733](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922). La #733 è stata chiusa senza merge. I due report descrivono versioni diverse.

## Verifiche della webapp Java

| Categoria | Merge della #438 · `087c7a7` | PR #733 · `af531d1` |
| --- | ---: | ---: |
| Test unitari superati | 2.592 | 2.592 |
| Test di integrazione superati | 2.862 | 2.867 |
| Controlli ArchUnit superati | 19 | 19 |
| **Totale superati su eseguiti** | **5.473/5.473** | **5.478/5.478** |
| Casi condizionali saltati | 6 | 6 |

La differenza di cinque verifiche riguarda l’integrazione. Quattro casi aggiuntivi controllano l’accesso alle richieste e uno i dati del referente. La verifica del messaggio restituito all’assistente rafforza un caso esistente.

Abbiamo contato una volta ciascuna invocazione nei rapporti XML di Surefire, compresi i casi parametrizzati. I controlli ArchUnit verificano i vincoli tra moduli. I sei casi saltati richiedono il [servizio reale di oscuramento](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/test/java/it/unina/picus/richieste/interno/integrazioni/RiconoscimentoRizzoPiiContrattoTest.java) per cinque prove e l’immagine del [servizio di Rendicontazione](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/test/java/it/unina/picus/parita/ParitaServizioTest.java) per una.

| Esecuzione | Parte 1 | Parte 2 | Parte 3 | Saltate sul totale delle invocazioni |
| --- | ---: | ---: | ---: | ---: |
| Merge della #438 | [1.827](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49830765484/job/153537982856) | [1.702](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49830765484/job/153537982747) | [1.944](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49830765484/job/153537983011) | 6 su 5.479 |
| PR #733 | [1.528](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/job/153334304601) | [1.963](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/job/153334304504) | [1.987](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/job/153334304687) | 6 su 5.484 |

Le tre colonne centrali contano le verifiche superate per parte. Per la #733 GitHub ha eseguito il merge di prova `5149baf` del ramo `af531d1` con la base `a6e455d`. I test dei servizi separati e le copie dei report presenti negli archivi di analisi sono esclusi dal totale della webapp.

## Copertura della webapp

Entrambe le esecuzioni superano le [soglie Java del progetto](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/087c7a70512a317f2e7e6ff9578592922b244df7/pom.xml#L340-L366). JaCoCo misura righe e rami Java. Per JavaScript abbiamo contato con LCOV le righe eseguite almeno una volta, identificandole per file e numero di riga.

| Misura | [Merge della #438](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49830765484/job/153541175965) | [PR #733](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/job/153336682313) | Soglia |
| --- | ---: | ---: | ---: |
| Righe Java | 17.347/18.134 · **95,66%** | 17.366/18.156 · **95,65%** | 95% |
| Rami Java | 6.217/7.354 · **84,54%** | 6.229/7.366 · **84,56%** | 83% |
| Righe JavaScript | 25.401/26.871 · **94,53%** | 25.382/26.852 · **94,53%** | Nessuna soglia definita |

I conteggi derivano dagli archivi delle rispettive esecuzioni. Abbiamo verificato le impronte SHA-256 prima di leggere i report. Gli archivi di GitHub Actions hanno una durata limitata.

## Prove distinte dalla suite Java

**Due percorsi via API.** Sul [clone pulito di `87a3a48`](avvio-clone-pulito.md) abbiamo seguito la stessa richiesta dai diversi ruoli fino alla conferma dell’appuntamento. In una seconda prova la OPT ha letto il rifiuto definitivo dopo due dinieghi. Entrambi i percorsi sono riusciti.

**Verifiche mirate della #733.** Sul [commit della correzione](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/af531d126ce364dd7e85202e4d657174d3a9d6ba) sono riusciti 701 test Java in 18 classi e 21 test JavaScript sulla disponibilità. Parte di questi controlli coincide con quelli della CI. Le schede [QS-01A](qs-01a.md), [QS-01E](qs-01e.md) e [QS-01H](qs-01h.md) indicano cosa cambia rispetto alle prove iniziali. Il controllo sintattico dello script k6 non misura le prestazioni sotto carico.

**Servizi separati.** Nella [build della #733](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/job/153336682313) sono riusciti 284 test Java di Stato e 213 di Rendicontazione. Stato ha un ulteriore caso Java saltato. La [suite JavaScript](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772366065/job/153334100811) riporta 1.582 casi superati e sei casi di Stato ancora da completare.

## Verifiche residue

La [#734](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/734) ha risolto il [problema di visibilità dell’ora nel calendario](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/731). La [#732](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/732) raccoglie verifiche manuali supplementari su installazioni, telefoni, accessibilità e configurazione del servizio. È fuori dallo Sprint 4. Per valutare una versione destinata alla consegna restano da considerare i tre [scenari di sicurezza](scenari-qualita.md) corretti soltanto nella #733.
