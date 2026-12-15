# Risultati dei test e rischi residui

Scheda per le domande 50–55. La [Java CI n. 49642416832](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49642416832) sul commit [bfc6814](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/bfc68143f8f83b60ca103ffdc65c38766078c390) ha completato con successo le tre parti della suite e il [controllo aggregato](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49642416832/job/152895814767). È un riferimento riproducibile per individuare gli artefatti. Fissare prima del conteggio lo SHA consegnato, il tentativo CI, la data limite e i componenti inclusi. Se cambia la revisione, aggiornare i collegamenti. Le tabelle vuote servono a registrare le misure effettive.

## Classificazione e conteggi · Domande 50–52

| Domanda | Che cosa contare | Esempio verificabile e limite |
| --- | --- | --- |
| 50 · Unitari | Regole o componenti esercitati in isolamento, con eventuali sostituti delle dipendenze. | [FasciaSettimanaleTest](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/src/test/java/it/unina/picus/catalogo/api/FasciaSettimanaleTest.java) ha il tag `unit`. Verificare anche i casi privi di tag, come [PseudonimiTest](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/src/test/java/it/unina/picus/agenti/interno/applicazione/strumenti/PseudonimiTest.java). |
| 51 · Integrazione | Interazioni tra moduli, API, persistenza o servizi reali. | [RichiesteControllerTest](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/src/test/java/it/unina/picus/richieste/web/RichiesteControllerTest.java) usa [Spring, MockMvc e PostgreSQL 17 in Docker](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/src/test/java/it/unina/picus/shared/IntegrazionePostgresql.java). L’esecuzione di una richiesta HTTP simulata nel processo rientra nell’integrazione. |
| 52 · End-to-end | Scenari completi dal punto di ingresso dell’utente all’effetto osservabile sul sistema avviato. Specificare se manuali o automatici e se eseguiti da browser, app o API. | Conservare per ogni percorso ruolo, prerequisiti, risultato atteso e osservato, ambiente e verbale. La [PR #697](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/697) riporta uno smoke test isolato in lettura. Non estenderne l’esito ai flussi con scritture, al browser o al picco trimestrale. |

Classificare per prova effettiva. Un tag `task-*` indica il collegamento al backlog. Le prove strutturali o di altro tipo possono essere registrate a parte. Assegnare ogni invocazione a una sola categoria. Per i casi parametrizzati contare le invocazioni registrate dal report, evitando di dedurre il totale dal numero di metodi Java. Per l’end-to-end contare una volta il percorso completo, senza sommare i singoli clic o le richieste di rete.

**Eseguiti = superati + falliti per asserzione + errori di esecuzione.** Gli ignorati e i disabilitati restano separati. Un’assenza di prove documentate lascia il dato da verificare. Scrivere «non eseguiti» quando si è accertato che quella categoria non è stata eseguita. Un job verde può comprendere test saltati.

| Domanda | Perimetro, SHA e data | Superati | Eseguiti | Falliti | Errori | Saltati | Link al report o alla CI |
| --- | --- | ---: | ---: | ---: | ---: | ---: | --- |
| 50 · Unitari | | | | | | | |
| 51 · Integrazione | | | | | | | |
| 52 · End-to-end | | | | | | | |

### Come ottenere un conteggio verificabile

1. Dal [workflow Java](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/.github/workflows/ci.yml) individuare una singola esecuzione completa sullo SHA scelto. Conservare il riepilogo del job finale e scaricare gli archivi Surefire delle [parte 1](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49642416832/artifacts/16926234785), [parte 2](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49642416832/artifacts/16928103845) e [parte 3](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49642416832/artifacts/16927663466), oltre a [copertura-java](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49642416832/artifacts/16928129562). Il workflow conserva i report delle parti per 30 giorni. Archiviare un riepilogo privo di dati sensibili prima della scadenza.
2. Estrarre ogni parte in una propria cartella. Escludere copie degli stessi XML contenute in `build-sonar`. Verificare corrispondenza tra parti attese, classi del piano di suddivisione e report disponibili. Controllare le eventuali ripetizioni dei job. Un’esecuzione interrotta può produrre XML parziali.
3. Classificare le classi e i singoli casi misti con riferimento ai sorgenti della revisione. Riconciliare la somma di tutte le categorie, compresi «altro» e i casi ancora da classificare, con il riepilogo aggregato. Conservare separatamente eventuali report di [JavaScript](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49642416981), [Python](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49642416814), servizio di stato, rendicontazione e collaudi manuali. Aggiungerli una sola volta se rientrano nel perimetro dichiarato.
4. Per il verbale finale riportare il link alla CI e un riepilogo stabile con criteri, conteggi, prove escluse e motivo. Evitare di pubblicare XML integrali con log, proprietà di sistema o dati di sessione.

### Verifica locale

La riconciliazione dei report della webapp parte dai metadati della run. Le impronte SHA-256 degli archivi Surefire e JaCoCo sono state confrontate con quelle pubblicate da GitHub. I nomi usati nei report, inclusi i gruppi annidati e i nomi descrittivi, sono stati associati alle classi sorgenti. I controlli delle dipendenze tra package restano separati dalle prove funzionali. I test che contattano il servizio reale di oscuramento sono di integrazione. Le classificazioni vanno ricontrollate se cambia la suite.

Il [verbale di avvio e coordinamento](avvio-clone-pulito.md) distingue lo stato dei servizi dal percorso end-to-end con le API. Le prove con persone sullo smartphone richiedono il [protocollo dedicato](protocollo-usabilita.md).

## Copertura · Domanda 53

Il [profilo Maven coverage](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/pom.xml#L315-L366) fissa due soglie sul progetto Java principale. Il [workflow](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/.github/workflows/ci.yml#L300-L332) unisce le misure delle tre parti prima di applicare il controllo. Leggere i contatori diretti `LINE` e `BRANCH` alla radice di `copertura-java/jacoco.xml`. La percentuale è `100 × coperti / (coperti + mancanti)`. Confrontare il rapporto prima di arrotondare. Evitare di sommare anche i contatori dei package o di mediare le percentuali delle tre parti.

| Tipo e perimetro | Valore misurato | Soglia configurata | Esito sulla revisione scelta | Report |
| --- | ---: | ---: | --- | --- |
| JaCoCo · righe Java, progetto Maven principale | | 95% | | |
| JaCoCo · rami Java, progetto Maven principale | | 83% | | |

Il controllo aggregato su `bfc6814` ha avuto esito positivo. Le percentuali storiche commentate nel POM descrivono una misurazione precedente al refactoring. Per la consegna usare i valori letti dal report relativo allo SHA scelto. Se il modulo accetta una sola metrica, dichiarare esplicitamente la copertura delle righe Java e riportare i rami nel documento di supporto. Perimetri diversi, come LCOV JavaScript e altri servizi, richiedono dati separati. Usare «non misurato» per una metrica effettivamente non rilevata e «non definita» per una soglia assente. Un artefatto scaduto può richiedere il recupero del report o una nuova misura.

### Copertura JavaScript della webapp e di Stato

La [misurazione Node](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/.github/workflows/ci.yml#L332-L358) produce un report LCOV per i sorgenti della webapp e del servizio Stato, escludendo le librerie `vendor`. Il job controlla la presenza dei sorgenti e non fissa una percentuale minima di righe per componente. L’esito dei test è disponibile nella [CI JavaScript](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49642416981).

Per la revisione `bfc6814` il file `lcov.info` è stato recuperato dall’artefatto temporaneo `build-sonar` della [run Java](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49642416832), verificandone l’impronta. Alcuni sorgenti ricorrono in più record. Per il consuntivo una riga strumentata si identifica tramite percorso e numero e risulta coperta se è stata eseguita almeno una volta. Calcolare separatamente le percentuali per webapp e Stato. Questo perimetro comprende solo i file misurati da Node.

## Difetti bloccanti · Domanda 54

Alla data limite riesaminare le [issue aperte](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues?q=is%3Aissue%20is%3Aopen), comprese quelle prive di etichetta, e i fallimenti dei report. Concordare con il PO quali difetti impediscono di completare un flusso MVP o di consegnare la versione. Contare ogni difetto confermato ancora aperto una sola volta. Documentare un eventuale valore zero con data e ricerca utilizzata.

Il [difetto #676](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/676) riguarda la validazione degli indirizzi IP nel registro. La scheda indica impatto *Low*. [Il caso di regressione è disabilitato](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/src/test/java/it/unina/picus/registro/interno/dominio/VoceRegistroTest.java#L125-L132) alla revisione esaminata. Annotarlo fra i rischi residui e ricontrollarne lo stato. La sola apertura del ticket non giustifica classificarlo come bloccante.

| Data del controllo | Difetti bloccanti ancora aperti | Issue e motivazione dell’impatto sul flusso MVP |
| --- | ---: | --- |
| | | |

## Flussi da verificare e rischi · Domanda 55

Selezionare le sole voci pertinenti al perimetro MVP confermato e aggiornare lo stato sui report finali. Le issue sotto indicano dove cercare le prove. Il loro stato amministrativo da solo non dimostra l’esito.

| Flusso | Rischio da verificare | Riscontri da allegare |
| --- | --- | --- |
| Accesso e revoca | Sessione persistente ancora valida dopo revoca o scadenza. | [#535](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/535) e [QS-01C](scenari-qualita.md), prima operazione dopo la revoca. |
| Avvisi e aggiornamenti | Doppia navigazione, perdita di aggiornamenti o dati obsoleti al rientro. | [#442](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/442), [#683](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/683) e [#686](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/686), prove con più sessioni e telefoni reali. |
| Accordi e carico degli erogatori | Fasce orarie o precedenze incoerenti dopo cambi di stato. | [#659](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/659) e [#665](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/665), controproposta, accordo manuale e ricalcolo tra sessioni. |
| Anagrafica OPT e comunicazioni | Esportazione difforme dai dati aggiornati o resa diversa tra anteprima e lettura. | [#672](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/672) e [#584](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/584), confronto prima e dopo e prova sui destinatari. |
| Annullamento e oscuramento | Dati personali visibili quando il servizio di oscuramento non risponde. | [#553](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/553) e [test subordinato all’ambiente](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/bfc68143f8f83b60ca103ffdc65c38766078c390/src/test/java/it/unina/picus/richieste/interno/integrazioni/RiconoscimentoRizzoPiiContrattoTest.java#L21). Controllare nei report se sia stato eseguito. |
| Assistenti AI | Dati fuori ruolo, conferme duplicate e impatto del carico sul Banco. | [#607](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/607), [#611](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/611) e [prove di qualità](scenari-qualita.md). |
| Usabilità | Percorso eseguibile tecnicamente ma non completato in autonomia nei tempi. | [Schede per i tre percorsi su smartphone](protocollo-usabilita.md) con risultati dei partecipanti. |

Per ogni lacuna effettiva usare una riga del verbale seguente. Distinguere *fallito*, *errore di esecuzione*, *saltato*, *non eseguito* e *prova incompleta*. Aggiungere un link al caso, al verbale o all’issue.

| Flusso MVP o test | Stato e motivo | Impatto per l’utente | Prova o issue | Verifica residua |
| --- | --- | --- | --- | --- |
| | | | | |
