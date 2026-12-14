# Analisi del trattamento dei dati in PICUS

**Revisione del 14 dicembre 2026** sulla base `dae6ffcd5`.
[Informativa nell’app](../../src/main/resources/templates/aiuto/privacy-policy.html)
· [Cookie e aperture email](cookie-policy.md)
· [Controlli per il rilascio](README.md).

## Perimetro e responsabilità

Il servizio è destinato al **Banco Alimentare Campania**. Via Giovanni Paolo II 33,
Fisciano (SA), e `info@campania.bancoalimentare.it` sono recapiti generali
pubblicati nella [lettera del Banco regionale](https://www.bancoalimentare.it/sites/default/files/documents/lettera-direttori-2024.pdf).
La fonte riguarda un’altra iniziativa. Non attesta una nomina privacy, una
specifica casella per PICUS o l’attualità della forma giuridica. Prima del
rilascio verificare i dati dell’ente nel registro vigente e ottenere conferma
scritta dei recapiti per le istanze. Non attribuire al Banco regionale i
recapiti privacy della Fondazione nazionale.

La qualificazione del Banco come titolare del coordinamento e della
rendicontazione è l’ipotesi di progetto. Va verificata in base a chi decide
scopi e mezzi essenziali di ogni trattamento. Anche la prova universitaria
può trattare IP, credenziali, indirizzi di posta e dati dei dispositivi
reali. Identificare e informare sul soggetto che gestisce l’ambiente di test
prima di aprirlo a utenti esterni. Usare dati sintetici per profili, file,
schede e richieste. Mantenere isolati posta e servizi di prova.

| Relazione | Decisione da documentare |
| --- | --- |
| Banco e OPT | Separare il rapporto diretto dell’OPT con gli assistiti dal coordinamento in PICUS. Se decidono autonomamente, definire titolo, perimetro e informazione di ogni comunicazione. Se determinano insieme finalità e mezzi essenziali, stipulare l’accordo dell’art. 26 GDPR e renderne disponibile il contenuto essenziale. |
| Operatori, volontari, personale e assistenza | Verificare chi opera sotto l’autorità del titolare, con istruzioni, accessi e formazione, e chi svolge un incarico professionale autonomo. La voce «Operatore» nell’app non decide il ruolo giuridico. |
| Fornitori e manutentori | Dove agiscono per conto del titolare, atto conforme all’art. 28 con istruzioni, subfornitori, sicurezza, assistenza, audit e restituzione o cancellazione finale. Distinguere le finalità proprie di eventuali titolari autonomi. |
| Amministrazioni e finanziatori | Accertare destinatari, campi effettivi e obblighi del programma prima di comunicare dati. Il portale ministeriale è esterno al flusso di PICUS. |

Riferimenti generali per l’analisi sono il
[GDPR, artt. 4–7, 9, 12–22, 24–39 e 44–49](https://eur-lex.europa.eu/legal-content/IT/TXT/?uri=CELEX%3A32016R0679)
e le [linee guida EDPB 07/2020 sui ruoli](https://www.edpb.europa.eu/documents/guideline/guidelines-072020-on-the-concepts-of-controller-and-processor-in-the-gdpr_en).
Verificare l’obbligo di designare un RPD in base alla natura dell’ente e
alle attività principali, in particolare monitoraggio regolare e sistematico
su larga scala e trattamento su larga scala di categorie particolari.
Se designato, pubblicarne i dati di contatto e comunicarli all’autorità.
[FAQ del Garante sul RPD in ambito privato](https://www.garanteprivacy.it/faq-sul-responsabile-della-protezione-dei-dati-rpd-in-ambito-privato).

## Dati, necessità e ipotesi di liceità

Le basi sotto indicate servono alla valutazione del titolare. Prima di
raccogliere dati reali, selezionare e motivare quella applicabile a ciascuna
operazione, distinguendo il rapporto con la persona dal rapporto con il suo
ente. Indicare le conseguenze del mancato conferimento per singola funzione.
La presa visione di un’informativa non costituisce consenso.

| Processo ed evidenza | Dati e destinatari | Valutazione da completare |
| --- | --- | --- |
| Account, inviti e rubrica · [esercizio](../esercizio-e-privacy.md) | Dati creati dal Banco, anche da CSV, anagrafica, codice fiscale, contatti, ruolo e stato. L’OPT può indicare terzi come referenti. | Art. 6.1.b solo per prestazioni oggettivamente necessarie al contratto con la persona fisica. Per chi rappresenta l’ente valutare l’interesse a coordinare la rete, art. 6.1.f. Limitare codice fiscale e contatti ai ruoli e ai momenti necessari. |
| Autenticazione e registro · [filtro operazioni](../../src/main/java/it/unina/picus/registro/web/FiltroRegistroOperazioni.java) | Impronte password e token, passkey pubbliche, dispositivi, tentativi e IP. Per i comandi tracciati, ruolo e account se noti, esito, tempo e possibile risorsa. Registro consultabile dal Banco. | Interesse a prevenire abusi e ricostruire incidenti, da bilanciare. L’art. 32 richiede misure adeguate e non prescrive sei mesi di log per ogni operazione. Distinguere limitatori temporanei, registro, log tecnici e metadati della posta. |
| Richieste e appuntamenti · [dettaglio per ruolo](../../src/main/java/it/unina/picus/richieste/interno/applicazione/ProiezioniRichiesta.java) e [calendario](../../src/main/java/it/unina/picus/richieste/web/CalendarioAppuntamento.java) | Banco e OPT richiedente accedono nel dettaglio a descrizione, numero dei componenti e motivo di annullamento. All’erogatore servono misura, comune, tipo di destinatario e informazioni successive per l’incontro. Il file calendario può contenere referente, telefono, luogo e link. | Verificare necessità contrattuale o interesse specifico al coordinamento. Ridurre riconoscibilità indiretta, limitare accesso dopo la pratica e avvertire sui calendari sincronizzati. |
| Comunicazioni · [consultazione](../../src/main/java/it/unina/picus/comunicazioni/interno/applicazione/ServizioConsultazioneComunicazioni.java) | Testi, nomi, metadati e contenuto degli allegati, destinatari, promemoria e primo riscontro. Il Banco può vedere account e istante della conferma in app. | Motivare separatamente consegna, prova di ricezione e sollecito. Verificare se serve la conferma automatica, distinguendola dalle metriche facoltative. Limitare il pubblico prima dell’invio e le informazioni nel nome dei file. |
| Rendicontazione · [modello dei conteggi](../../src/main/resources/static/js/scheda-voci.js), [riepiloghi](../../src/main/java/it/unina/picus/monitoraggio/interno/applicazione/RiepilogoTrimestri.java) | Identità, nascita, figure professionali svolte, ore per ciascuna figura, contratto, area e livello, costo orario lordo e conteggi. Versioni, rettifiche, Excel e ZIP. Database interno aggiuntivo se attivo il servizio separato. | Per l’art. 6.1.c identificare la disposizione vincolante per il titolare e i campi imposti. Una convenzione da sola non equivale a legge. Valutare 6.1.b o 6.1.f solo alle rispettive condizioni. Evitare trasmissioni nominative dove bastano totali. |
| Misurazione email · [storico scelte](../../src/main/java/it/unina/picus/utenze/interno/persistenza/ArchivioConsensiJdbc.java) | Preferenza di esclusione per account, tipo, versione e istante separati dai conteggi. Un codice per campagna e tutti i caricamenti validi, anche ripetuti. | Per i dati personali trattati per produrre le statistiche si propone l’interesse legittimo del Banco a valutare l’utilità degli avvisi via email (art. 6.1.f GDPR). Il titolare deve confermare la base dopo aver documentato necessità, alternative e bilanciamento. [Analisi e soglie](cookie-policy.md#aperture-delle-email). |

Per le aperture email, indicare nell’informativa lo scopo, la base e
l’interesse perseguito (art. 13.1.c–d GDPR). Valutare se bastino i dati
di consegna. Per l’uso del pixel verificare separatamente le condizioni
dell’art. 122 del Codice privacy. La statistica complessiva senza consenso
presuppone che sia impedita la misurazione individuale anche incrociando
i log. L’art. 6.1.f non sostituisce un consenso necessario.

Il profilo permette di opporsi alla misurazione per gli invii successivi
senza perdere gli avvisi. Le email già ricevute mantengono il codice
comune fino alla scadenza. Resta possibile rivolgersi al titolare per
esercitare il diritto di opposizione (art. 21 GDPR). Documentare a parte
la base e la durata dello storico delle preferenze prima dell’esercizio.

Per ogni interesse legittimo esplicitare **interesse attuale, necessità e
bilanciamento**. Confrontare misure meno invasive, come accessi più brevi,
avvisi senza dettagli, conferma manuale e rendiconti aggregati. Valutare
aspettative, subordinazione, vulnerabilità, conseguenze di errori e possibilità
di opposizione. Registrare esito e riesame. L’art. 6.1.f non copre le autorità
pubbliche nell’esecuzione dei loro compiti. L’art. 6.1.e richiede un compito
fondato nel diritto dell’Unione o nazionale secondo l’art. 6.3. La finalità
sociale dell’iniziativa da sola non lo dimostra.
[EDPB 1/2024, versione 2.0](https://www.edpb.europa.eu/documents/guideline/guidelines-12024-on-processing-of-personal-data-based-on-article-61f-gdpr_en).

## Flussi da verificare con il Banco

- **Elenco delle OPT.** Il [file CSV](../../src/main/java/it/unina/picus/utenze/interno/applicazione/EsportazioneOptService.java)
  comprende nome, codice struttura, codice del comune ed email. Verificare
  chi può ricevere la copia e quando deve cancellarla, specie se il recapito
  identifica una persona fisica.
- **Assegnazione degli interventi.** A parità di zona e categoria,
  l’[ordine degli erogatori](../../src/main/resources/static/js/carico-erogatori.js)
  tiene conto degli appuntamenti confermati ancora da iniziare. Verificare
  che il Banco mantenga la scelta effettiva e che i conteggi siano esatti.
- **Assistenti collegati.** Prima di abilitare l’[integrazione MCP](../adr/ADR-022-assistenti-ai-mcp.md),
  valutare per ciascun fornitore la finalità, la base giuridica, il ruolo,
  i trasferimenti e l’eventuale riuso delle conversazioni. Anche codici,
  ruolo, comune, date, servizio e dimensione del nucleo possono consentire
  di riconoscere una persona. Verificare permessi e revoca separatamente
  dall’uscita dall’app. La conferma di un’azione scade dopo 10 minuti.
  La [pulizia giornaliera](../../src/main/java/it/unina/picus/agenti/interno/applicazione/PuliziaAzioni.java)
  elimina le proposte più vecchie di 30 giorni. Registro delle operazioni,
  storico dei collegamenti e copie esterne seguono tempi distinti.

## Rischi specifici delle misure di accompagnamento

- **Assistiti e nuclei piccoli.** L’assenza di un account per gli assistiti
  non basta a renderli anonimi. Comune, misura rara, età e appuntamento
  possono identificare indirettamente una persona. Verificare i conteggi
  piccoli anche incrociando periodi e rettifiche. Valutare soppressione o
  raggruppamento dei valori rari nelle uscite e restrizioni sugli export.
  Disabilità e informazioni che rivelano salute od origine etnica, se riferibili
  a persone, richiedono anche una condizione dell’art. 9.2 e le garanzie
  nazionali pertinenti. La cittadinanza, da sola, non equivale all’origine
  etnica. In mancanza di presupposti, impedire il trattamento identificabile.
- **Testo libero e file.** L’[oscuramento](../esercizio-e-privacy.md#oscuramento-dei-dati-personali-nelle-descrizioni)
  è configurabile. Il servizio riceve testo prima dell’oscuramento e può
  commettere errori. Riguarda descrizione, motivo di annullamento e preferenze
  della proposta. Restano fuori allegati, nomi di file e altre comunicazioni.
  Limitare gli accessi, evitare testo nei log e predisporre segnalazione,
  contenimento e correzione di inserimenti impropri. Anche un’impronta usata
  per riconoscere i ritenti va valutata nel suo contesto.
- **Lavoratori.** Valutare l’art. 4 della legge 300/1970 e gli artt. 113–114
  del Codice privacy per chi opera in un rapporto di lavoro. Prima di usare
  registro, riscontri nominativi, conteggi e dati professionali verificare
  scopi, informazioni sulle modalità d’uso e di controllo, eventuale accordo
  sindacale o autorizzazione, effettiva necessità e accessi. Evitare riusi
  per valutare la produttività. Non presumere libero il consenso nel rapporto
  di dipendenza. [Garante, provvedimento del 29 aprile 2026](https://www.garanteprivacy.it/web/guest/home/docweb/-/docweb-display/docweb/10281256).
- **Decisioni.** L’[ordinamento degli erogatori](../../src/main/java/it/unina/picus/richieste/interno/dominio/OrdinamentoErogatori.java)
  considera anche il carico. Il Banco contatta e assegna. Verificare in
  concreto discrezionalità, contestazione degli errori ed effetti degli
  annullamenti automatici dopo revoca. Valutare separatamente eventuale
  profilazione e presupposti dell’art. 22 se una scelta automatizzata diventa
  determinante per la persona.

Documentare lo screening dell’art. 35 prima dell’avvio. Confrontare il caso
con l’[elenco del Garante](https://www.garanteprivacy.it/home/docweb/-/docweb-display/docweb/9058979),
in particolare per monitoraggio dei lavoratori, interessati vulnerabili e
uso sistematico di dati delicati. Verificare dimensioni, frequenza, collegamenti
fra archivi, durata e platea. Svolgere la valutazione d’impatto se dovuta,
coinvolgendo l’eventuale RPD. Se permane un rischio elevato non mitigato,
consultare preventivamente l’autorità ai sensi dell’art. 36.

## Flussi esterni da verificare nell’installazione

| Servizio | Dati in uscita e verifica richiesta |
| --- | --- |
| Hosting, assistenza, proxy e backup | Censire accessi degli amministratori e da remoto, ubicazione, log e repliche. Verificare che gli URL contenenti codici non entrino nei log. Considerare anche le tracce tecniche della demo. |
| Posta e provider del destinatario | Indirizzi, messaggi, metadati, link di attivazione, recupero e avviso. Verificare eventuali analisi aggiuntive, riscrittura dei link, code e conservazione. Il contenuto e gli allegati della comunicazione si leggono nell’app. |
| [Photon](../../src/main/java/it/unina/picus/utenze/interno/localizzazione/GeocodificatorePhoton.java) | Il server invia a Photon il testo digitato per la via, comune, area geografica e identificazione tecnica dell’installazione. L’IP visto è quello del server. Cache in memoria delle ultime 1.000 ricerche positive. Valutare istanza propria, condizioni del gestore e rischio di digitare un domicilio. |
| Servizio di stato e aggiornamenti | La [lettura dello stato](../../src/main/resources/static/js/stato-servizi.js) può contattare un host separato già dal login. Verificare anche la connessione alle [release GitHub](../../app/configurazione.json) sui client installati. Il destinatario può vedere IP e dati di rete. |
| [Avvisi Android](../../src/main/java/it/unina/picus/comunicazioni/interno/integrazioni/PostinoFcm.java) | Se abilitati, il token associato al dispositivo e dati dell’avviso transitano tramite Google Firebase Cloud Messaging, inclusi ID, orario, percorso e possibili dettagli operativi. Preferire messaggi generici. Distinguere permesso del sistema, registrazione del dispositivo, disattivazione degli avvisi e revoca del token. |

Per ogni flusso individuare entità contrattuale, finalità, subfornitori,
accesso da Paesi terzi e trasferimenti successivi. In caso di trasferimento
fuori SEE documentare la copertura della specifica decisione di adeguatezza o
lo strumento dell’art. 46, con valutazione del Paese e misure supplementari
quando necessarie. Le deroghe dell’art. 49 vanno valutate restrittivamente.
Indicare concretamente agli interessati garanzie e modalità per ottenerne
copia. Non dedurre la localizzazione dei dati dal nome del dominio.
[EDPB, raccomandazioni 01/2020](https://www.edpb.europa.eu/documents/recommendation/recommendations-012020-on-measures-that-supplement-transfer-tools-to_en).

## Conservazione e prove di cancellazione

| Archivio | Evidenza e verifica mancante |
| --- | --- |
| Profili, richieste, schede e conteggi | La [decisione #42](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/42) prevede cinque anni dalla revoca. Il codice applica la finestra al [ripristino](../../src/main/java/it/unina/picus/utenze/interno/applicazione/ServizioRiattivazioneUtenze.java) e limita alcune viste. Il riepilogo include account revocati che hanno trasmesso schede. Provare la cancellazione su entrambi i database, con account mai riattivato e con riattivazione tardiva. Definire anche il termine per account inattivi mai revocati. |
| Giustificativi finanziati | Se applicabile, l’[art. 82 del regolamento 2021/1060](https://eur-lex.europa.eu/eli/reg/2021/1060/oj/eng/pdf#page=74) usa cinque anni dal 31 dicembre dell’anno dell’ultimo pagamento dell’autorità di gestione al beneficiario, con specifiche interruzioni e salve le regole sugli aiuti di Stato. Individuare i giustificativi effettivi e l’obbligo del Banco. Evitare di estenderlo indiscriminatamente a tutto il database o di confonderlo con la revoca. |
| Credenziali e dispositivi | Link validi 72 ore e 15 minuti. Una sfida passkey dura 5 minuti. Distinguere validità, invalidazione e rimozione materiale di impronte, identificativi e storico. Una finestra di invio push di un’ora non determina la durata dei dati presso il fornitore. |
| Registro e log | [Pulizia del registro](../../src/main/java/it/unina/picus/registro/interno/applicazione/ConservazioneRegistro.java) giornaliera oltre 6 mesi configurabili. Motivare il termine su incidenti e rischi. Definire scadenze autonome per log tecnici, eventi in attesa di consegna e sistemi di posta. |
| Messaggi, allegati e scelte | Approvare termini legati alla conclusione della finalità, agli obblighi applicabili e alla difesa di diritti specifici. Evitare una scadenza indefinita. Conservare separatamente le preferenze e i conteggi delle aperture. Il codice della campagna scade 168 ore dopo l’ultimo invio riuscito. I totali restano per 12 mesi dalla fine del mese d’invio. |
| Copie e ripristini | La [procedura standard](../esercizio-e-privacy.md#backup-e-ripristino) elimina a ogni esecuzione backup locali oltre 14 giorni, con valore 0 li mantiene. Verificare copie esterne, calendari, esportazioni, cancellazione e riapplicazione delle scadenze dopo un ripristino. |

## Informare, rispondere e gestire gli incidenti

- **Raccolta diretta, art. 13.** Informare al momento della raccolta, anche
  prima del login. Collegare l’informativa ai moduli che raccolgono nuovi
  dati e alle funzioni facoltative. Evidenziare le variazioni prima di nuovi
  usi. Tenere traccia della versione disponibile in ogni periodo.
- **Raccolta indiretta, art. 14.** Account creati dal Banco, elenchi importati,
  referenti di OPT e appuntamenti possono riguardare persone senza accesso.
  Informarle indicando anche fonte e categorie entro un termine ragionevole,
  al più tardi entro un mese e comunque entro il primo contatto o la prima
  comunicazione ad altri, se precedenti. Usare l’invito o il canale del
  referente quando opportuno. Documentare eventuali eccezioni caso per caso.
  [Garante, applicazione dell’art. 14](https://www.garanteprivacy.it/home/docweb/-/docweb-display/docweb/10106904).
- **Istanze.** Predisporre un canale accessibile anche dopo la revoca.
  Verificare l’identità con mezzi proporzionati, cercare anche nelle copie
  pertinenti, tutelare i terzi, informare i destinatari quando dovuto e
  registrare l’esito. Rispondere entro un mese, motivando entro tale termine
  l’eventuale proroga di altri due. In caso di diniego indicare ragioni e
  rimedi. [Garante, esercizio dei diritti](https://www.garanteprivacy.it/web/guest/home/diritti/come-agire-per-tutelare-i-tuoi-dati-personali).
- **Controlli e incidenti.** Aggiornare il registro delle attività di
  trattamento dell’art. 30, distinto dal registro operativo di PICUS.
  Verificare accessi minimi, protezione delle copie, rotazione delle credenziali
  e ripristino. Definire chi riceve una segnalazione di allegato errato,
  dispositivo perso o invio a destinatario sbagliato. Contenere e documentare
  ogni violazione. Il responsabile avverte il titolare senza ingiustificato
  ritardo. Il titolare valuta notifica all’autorità senza ingiustificato
  ritardo e, ove possibile, entro 72 ore dalla conoscenza salvo rischio
  improbabile. Con rischio elevato valuta anche la comunicazione tempestiva
  agli interessati secondo gli artt. 33–34 GDPR.
