# Test e copertura per la review del 17 dicembre

**GR01 · 16 dicembre 2026 · [Java CI della PR #733](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922) · [Versione di riferimento per i percorsi API](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/tree/87a3a481fa452ff97599b0fa0d29822a19039b58)**

La [CI della PR #733](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922) ha superato **5.478 verifiche Java su 5.478 eseguite** nella webapp. Sei casi condizionali sono stati saltati. La PR integra nel collaudo le correzioni di QS-01A, QS-02B e QS-8C. Su 87a3a48 i due percorsi end-to-end via API hanno confermato sia l’accordo sia il rifiuto definitivo. Tra le issue aperte al momento del consuntivo del 16 dicembre non risultano difetti che impediscano i percorsi essenziali del primo MVP.

## D50–52 · Risultati

| Categoria | Superati | Eseguiti | Falliti | Errori | Saltati |
| --- | ---: | ---: | ---: | ---: | ---: |
| D50 · Unitari webapp Java | 2592 | 2592 | 0 | 0 | 0 |
| D51 · Integrazione webapp Java | 2867 | 2867 | 0 | 0 | 6 |
| Controlli di architettura ArchUnit | 19 | 19 | 0 | 0 | 0 |
| **Totale webapp Java** | **5478** | **5478** | **0** | **0** | **6** |
| D52 · Percorsi end-to-end via API, separati dalla CI Java | 2 | 2 | 0 | 0 | 0 |

La CI usa Java 25 su Ubuntu. I test unitari esercitano il singolo componente in isolamento, anche con dipendenze simulate. Ne sono esempi le [fasce settimanali](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/test/java/it/unina/picus/catalogo/api/FasciaSettimanaleTest.java) e gli [pseudonimi degli assistenti](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/test/java/it/unina/picus/agenti/interno/applicazione/strumenti/PseudonimiTest.java). Le integrazioni riguardano il comportamento tra componenti, i servizi reali, i contratti fra moduli e i test con [Spring, MockMvc e PostgreSQL 17 in Docker](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/test/java/it/unina/picus/shared/IntegrazionePostgresql.java). I controlli strutturali sui moduli sono riportati separatamente.

Nel [verbale di avvio e collaudo](avvio-clone-pulito.md), ogni percorso conta una volta, indipendentemente dal numero di chiamate. Il primo verifica la coerenza dell’accordo tra Banco, OPT ed erogatore. Il secondo verifica il rifiuto definitivo dopo entrambi i dinieghi, anche nel dettaglio HTML della OPT. Il collaudo è automatico via API con Docker Compose e dati sintetici. Le prove con persone su smartphone hanno un [protocollo dedicato](protocollo-usabilita.md).

### Riconciliazione dei report

Nel primo tentativo della [Java CI del 16 dicembre](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/attempts/1) i 417 XML Surefire delle tre parti contengono 5484 invocazioni. Ogni caso parametrizzato conta una volta per invocazione. Abbiamo verificato l’univocità di classe sorgente, gruppo e nome del caso, l’assenza di ritentativi e la corrispondenza delle impronte SHA-256 degli archivi con i metadati GitHub. I duplicati nel pacchetto di analisi Sonar sono esclusi.

Per la PR #733 GitHub ha eseguito la CI sul merge di prova `5149baf` del ramo `af531d1` con la base `a6e455d`. Rispetto alla [precedente esecuzione su 87a3a48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49755375215), i sette casi in più sono quattro in `ContattiDisponibilitaAccessiTest`, uno in `RichiesteControllerTest` e due in `PagineAiutoTest`. Questi ultimi riguardano le pagine di aiuto presenti nella base della PR. Il confronto dei messaggi per QS-8C rafforza un caso esistente. I sei casi saltati sono rimasti gli stessi.

| Log Maven | XML Surefire | Invocazioni | Saltate | Eseguite e superate |
| --- | --- | ---: | ---: | ---: |
| [Parte 1](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/job/153334304601) | [Archivio 1](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/artifacts/16984713825) | 1528 | 0 | 1528 |
| [Parte 2](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/job/153334304504) | [Archivio 2](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/artifacts/16984059397) | 1968 | 5 | 1963 |
| [Parte 3](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/job/153334304687) | [Archivio 3](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/artifacts/16986876514) | 1988 | 1 | 1987 |
| **Totale** | **417 XML** | **5484** | **6** | **5478** |

In sette XML il contatore di intestazione della suite è inferiore al numero degli elementi `testcase`. La somma delle intestazioni sarebbe 5467. Il conteggio usa i singoli elementi `testcase`, che permettono di classificare anche le 17 invocazioni escluse dai totali di intestazione.

### Suite separate della PR #733

I [log della build](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/job/153336682313) riportano 284 casi superati su 284 eseguiti per Stato e 213 su 213 per Rendicontazione. In Stato è stato saltato un altro caso nella [suite sulla risposta pubblica dei servizi](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/af531d126ce364dd7e85202e4d657174d3a9d6ba/servizio-stato/src/test/java/it/unina/picus/stato/web/StatoServiziUs295Test.java). La [CI JavaScript](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772366065/job/153334100811) riporta 1582 casi superati, zero falliti e [sei TODO del servizio Stato](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/af531d126ce364dd7e85202e4d657174d3a9d6ba/servizio-stato/src/test/js/stato-servizi-us295.test.mjs#L294-L470). Questi esiti sono separati dai rapporti D50 e D51 della webapp Java.

## D53 · Copertura della PR #733

La [build del 16 dicembre](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/job/153336682313) ha unito i dati delle tre parti della suite Java con JaCoCo. La webapp supera entrambe le [soglie del progetto Maven principale](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/af531d126ce364dd7e85202e4d657174d3a9d6ba/pom.xml#L340-L366). Abbiamo ricalcolato le percentuali dai contatori complessivi del [report JaCoCo](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/artifacts/16985832325) e verificato i totali sulle singole righe dei sorgenti. Ogni percentuale è il rapporto tra elementi coperti e totali, arrotondato a due decimali.

| Ambito | Coperti | Totale | Percentuale | Soglia | Esito |
| --- | ---: | ---: | ---: | ---: | --- |
| Webapp Java · Righe | 17366 | 18156 | 95,65% | 95% | Superata |
| Webapp Java · Rami | 6229 | 7366 | 84,56% | 83% | Superata |

I report dei due servizi e delle righe JavaScript hanno perimetri distinti. Le soglie della webapp Java si applicano solo al progetto principale. Per JavaScript il [workflow](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/af531d126ce364dd7e85202e4d657174d3a9d6ba/.github/workflows/ci.yml#L332-L358) esclude le librerie esterne. Non è prevista una soglia percentuale per JavaScript. Abbiamo contato una sola volta ogni coppia di file e numero di riga, considerandola coperta se almeno un record LCOV riporta un’esecuzione. Il report comprende 142 file della webapp e 3 del servizio Stato.

| Componente e strumento | Righe coperte | Rami coperti |
| --- | --- | --- |
| [Stato · JaCoCo](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/artifacts/16985737339) | 728/841 (86,56%) | 408/570 (71,58%) |
| [Rendicontazione · JaCoCo](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/artifacts/16985388169) | 2352/2551 (92,20%) | 746/988 (75,51%) |
| [Webapp JavaScript · LCOV](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/artifacts/16985832325) | 25382/26852 (94,53%) | Non rilevati in questo prospetto |
| [Stato JavaScript · LCOV](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49772365922/artifacts/16985832325) | 731/736 (99,32%) | Non rilevati in questo prospetto |

GitHub conserva questi tre archivi per un giorno. Abbiamo verificato le impronte SHA-256 prima del conteggio. Le tabelle conservano i valori anche dopo la scadenza degli allegati.

## D54–55 · Difetti e verifiche residue

**Alle 10:11 del 16 dicembre, ora italiana, risultano aperti zero difetti bloccanti.** Il [bug #731](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/731) ha impatto medio. A 320 × 700 e 360 × 740 px, quando arrivano le fasce orarie, i comandi del calendario possono coprire l’ora raggiunta con le frecce. La bozza resta invariata. Dopo la correzione occorre verificare la visibilità del focus in entrambi i temi.

I sei casi di integrazione esclusi dal denominatore della webapp sono i seguenti.

- I [cinque casi con il servizio di oscuramento reale](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/test/java/it/unina/picus/richieste/interno/integrazioni/RiconoscimentoRizzoPiiContrattoTest.java) richiedono un indirizzo di prova assente nella run.
- Il [confronto con il servizio separato di rendicontazione](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/test/java/it/unina/picus/parita/ParitaServizioTest.java) richiede l’immagine di prova. La [PR #710](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/710) documenta anche una verifica locale separata che non rientra nei totali della CI di main.

Il [test del registro](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/87a3a481fa452ff97599b0fa0d29822a19039b58/src/test/java/it/unina/picus/registro/interno/dominio/VoceRegistroTest.java) precedentemente associato alla [#676](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/676) è incluso fra i casi eseguiti. La relativa classe conta 60 invocazioni superate.

### Verifiche sulla correzione degli scenari prioritari

Sul [commit af531d1 della PR #733](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/af531d126ce364dd7e85202e4d657174d3a9d6ba) la selezione locale Maven con Java 25 ha superato **701 test su 701 in 18 classi**, senza errori o casi saltati. I test su PostgreSQL hanno usato Testcontainers. I [test JavaScript della disponibilità](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/af531d126ce364dd7e85202e4d657174d3a9d6ba/src/test/js/disponibilita.test.mjs) hanno superato 21 casi su 21 con Node. Lo script k6 aggiornato ha superato il controllo sintattico. Non è stata eseguita una prova di carico.

- [QS-01A](qs-01a.md) e [QS-02B](qs-02b.md) sono stati ripetuti anche via HTTP su un’installazione Docker isolata della correzione.
- [QS-8C](qs-17.md) è passato da 56/57 a 57/57 nel collaudo aggiuntivo. La ripetizione mirata sui quattro controlli principali ha dato 4/4.
- I tre risultati di [usabilità su smartphone](qs-04.md) provengono dalla campagna del gruppo con ruoli simulati.

La selezione da 701 casi e le prove aggiuntive si sovrappongono alla suite di progetto. Sono escluse dal totale della CI. I valori di copertura provengono dalla stessa CI della PR #733. I due percorsi via API si riferiscono a 87a3a48.

Per ripetere la selezione Java con il Maven Wrapper, dalla radice di af531d1 eseguire il comando seguente con Docker attivo.

```powershell
.\mvnw.cmd clean test '-Dtest=ContattiDisponibilitaAccessiTest,ServizioInvioRichiesteTest,RichiesteControllerTest,ConfermaAccordoORifiutoIntegrazioneTest,ConteggioPersoneNucleoIntegrazioneTest,AnnullamentoRichiestaIntegrazioneTest,ConsultazioneInBloccoTest,CoordinamentoRichiesteControllerTest,RispostaDisponibilitaIntegrazioneTest,StrumentiAssistentiTest,StrumentiLetturaPostgresTest,CollegamentoAssistentiPostgresTest,Architettura*Test,AnnullamentoAccessiTest,AnnullamentoDettaglioVistaTest,AzioniAssistentiPostgresTest,StrumentoQuadroTrimestreTest'
```


La [#732](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/732) raccoglie nel backlog le verifiche manuali sul deploy di riferimento, sui client installati, sul dialogo di annullamento, con lettore di schermo e su telefoni fisici. È fuori dallo Sprint 4. Il suo stato non aumenta il numero di difetti bloccanti.
