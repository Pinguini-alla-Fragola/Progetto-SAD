# ADR-022: Gli assistenti AI si collegano a PICUS con un server MCP interno

- **Stato** Proposta
- **Data di registrazione** 2026-12-13, aggiornata il 2026-12-15
- **Riferimenti** [ADR-001](ADR-001-monolite-modulare-mvc.md) · [ADR-008](ADR-008-chiusura-sessioni-revoca-password.md) · [ADR-013](ADR-013-resta-connesso-sul-dispositivo.md) · [ADR-014](ADR-014-rendicontazione-servizio-separato.md) · [QS-03](../quality-scenarios/QS-03-performance.md) · [QS-15](../quality-scenarios/QS-15-privacy-assistenti.md) · [QS-16](../quality-scenarios/QS-16-azioni-assistenti.md) · [QS-17](../quality-scenarios/QS-17-isolamento-assistenti.md) · [QS-18](../quality-scenarios/QS-18-carico-assistenti.md) · [QS-19](../quality-scenarios/QS-19-spegnimento-assistenti.md) · [QS-20](../quality-scenarios/QS-20-registro-assistenti.md) · specifica MCP 2026-07-28

## Problema

Banco, OPT e operatori usano assistenti AI e vogliono chiedere loro lo stato
del proprio lavoro senza copiare dati dall’app. Serve un modo standard per
collegarli che rispetti i permessi per ruolo e titolarità, non faccia uscire
dati personali verso i fornitori dei modelli e non rallenti la coda del Banco
(QS-03). La specifica MCP chiede OAuth 2.1 per i server remoti, vieta di
inoltrare il token del client e raccomanda che una persona possa negare ogni
chiamata.

## Decisione

PICUS espone l’endpoint MCP `/mcp` nello stesso processo dell’applicazione, in
un nuovo modulo `agenti`. Il modulo usa gli altri moduli solo dai loro package
`api` (`utenze.api.AccessiAssistentiApi`, `registro.api.AnnotazioniApi` e
l’API delle notifiche del modulo `comunicazioni`) e ArchUnit lo controlla.

- **Server di autorizzazione.** PICUS è anche il server OAuth 2.1, con quello
  compreso in Spring Security 7.1. Il consenso si dà con la sessione di PICUS,
  quindi accesso, passkey e «Resta connesso» restano quelli di oggi. I client
  sono solo pubblici, con PKCE S256 e consenso esplicito a ogni collegamento.
  Si riconoscono dal documento pubblicato al loro `client_id` (Client ID
  Metadata Document); niente registrazione dinamica. Il documento vale solo se
  il suo host è tra gli assistenti ammessi dal Banco e acceso.
  Per un assistente che non pubblica un documento e non sa registrarsi da
  solo, ma accetta un `client_id` scritto a mano (Muse di Meta), PICUS
  custodisce il documento in `agenti/documenti-custoditi/*.json`, con lo
  stesso formato e gli stessi controlli: il `client_id` sta sul dominio
  dell’assistente, gli indirizzi di ritorno sono solo i suoi e il Banco deve
  comunque ammetterne il dominio. Il documento custodito non si legge dalla
  rete; un file non valido ferma l’avvio. Solo un documento custodito può
  dichiarare `origini_completamento`, le origini HTTPS a cui l’assistente
  rimanda il browser dopo il ritorno (per Muse `https://muse.ai`): la pagina
  di consenso le aggiunge a `form-action`, che Chrome applica a tutta la
  catena di redirect.
  Ogni IP ha 180 richieste OAuth al minuto e quattro simultanee. Per i
  documenti si condividono le letture in corso, fino a 16 indirizzi insieme.
  Due cache LRU da 200 voci distinguono documenti validi (10 minuti) ed
  errori (2 minuti). Il download risolve il nome una sola volta, verifica che
  tutti gli indirizzi siano pubblici (niente indirizzi locali, NAT64 e IPv4
  compatibili) e si collega proprio all’indirizzo verificato, con TLS che
  controlla il nome dell’host e lo invia con SNI. Una seconda risoluzione del
  nome non c’è, quindi il DNS rebinding non porta la richiesta verso la rete
  interna.
- **Assistenti ammessi.** La tabella `agenti_client_ammessi` ha per ogni
  assistente host, nome e stato acceso o spento; l’elenco parte vuoto. Il
  codice non contiene nomi di prodotti: l’elenco si riempie quando il Banco
  ammette un tentativo, con il nome preso dal documento del client, oppure
  quando scrive il sito a mano. Un collegamento da un `client_id` con host
  non ammesso salva un tentativo in `agenti_tentativi`: account, ruolo, host,
  nome se il documento si legge, ora. Per host e account resta una sola riga
  in sospeso. La persona vede «Questo assistente non è ancora ammesso: abbiamo
  avvisato il Banco.»; il Banco lo trova in «Da decidere» con «Ammetti» e
  «Ignora».
- **Token.** Il token di accesso è un JWT ES256 di 10 minuti con audience
  `/mcp`. La chiave di firma è salvata in `agenti_chiavi`, cifrata con
  AES-256-GCM con la chiave d’ambiente `PICUS_AGENTI_CHIAVE_FIRMA` (almeno 32
  byte): un riavvio non chiede più ai client un rinnovo. In sviluppo e in demo
  la variabile può restare vuota: la chiave vive solo nel processo, come
  prima, e il log lo segnala. In esercizio è obbligatoria e il controllo di
  esercizio (`scripts/doctor.py`) ne verifica la presenza, come per la chiave
  degli pseudonimi. Se la chiave d’ambiente cambia, la chiave salvata non si
  decifra più e ne nasce una nuova: i token di accesso in corso non valgono
  più, i collegamenti restano. Il token di rinnovo è opaco, dura 30 giorni come
  «Resta connesso» e cambia a ogni uso. V90 conserva le impronte SHA-256 del
  token corrente e di quello immediatamente precedente. Solo il corrente
  consente il rinnovo. Il riuso del precedente chiude il collegamento. Un token
  più vecchio viene rifiutato senza revoca, perché la sua impronta non è più disponibile.
- **Ambiti.** `picus.lettura` serve sempre; `picus.azioni` è facoltativo nel
  consenso. Uno strumento di azione chiamato senza `picus.azioni` riceve
  `403 insufficient_scope`, così il client lo chiede all’utente (step-up).
- **Un collegamento per assistente.** Ogni account ha al più un collegamento
  aperto per `client_id`. Un nuovo consenso dello stesso assistente, per
  esempio lo step-up che aggiunge `picus.azioni`, chiude i precedenti nella
  stessa transazione. Due consensi contemporanei si mettono in fila con un
  blocco consultivo per account e client, così il secondo chiude il primo.
  V96 chiude i doppioni già salvati e aggiunge un indice univoco parziale
  sui collegamenti non revocati: se un inserimento lo viola, lo scambio del
  codice risponde `invalid_grant` e il client ricomincia. La scheda
  «Assistenti AI» mostra così una riga per assistente, con i permessi
  dell’ultimo consenso. La pagina che il browser mostra dopo «Collega» è del
  client (spesso un server locale su `127.0.0.1`), non di PICUS.
- **Controlli a ogni chiamata.** `/mcp` ha una catena di filtri propria: solo
  `Authorization: Bearer`, niente cookie né CSRF, `Origin` di PICUS o assente.
  Dopo la firma, ogni chiamata controlla che il collegamento sia aperto,
  l’assistente ancora ammesso e acceso, l’account attivo con le stesse
  credenziali e lo stesso ruolo del consenso, gli assistenti del ruolo accesi.
  Ogni account ha al più 60 chiamate al minuto e 4 insieme. In tutto PICUS
  esegue al più 20 chiamate di strumento insieme, qualunque sia l’account.
  Oltre questi limiti risponde `429` con `Retry-After`.
- **Protocollo.** L’SDK Java di MCP 2.2 serve la versione 2026-07-28 senza
  stato e, per i client che non la conoscono ancora, la 2025-11-25 senza
  sessione, sullo stesso `/mcp`. In `ServerMcp` un solo adattatore comune ai
  due trasporti definisce strumenti, argomenti ed esiti. Il gestore HTTP di
  Spring MVC passa all’SDK gli header necessari al protocollo e alla verifica
  dell’origine. L’identità è quella già verificata dal filtro. Le intestazioni
  di autorizzazione e i cookie restano fuori dalla vista del trasporto.
- **Diagnostica dei trasporti.** Nell’SDK 2.2.1 il trasporto moderno scrive
  a livello DEBUG e il server può riportare l’ID della richiesta a livello WARN.
  Il precedente può riportare i metadati del client a livello INFO e dettagli
  delle eccezioni di lettura a livello ERROR. In PICUS il logger
  `io.modelcontextprotocol` è spento a tutti i livelli. Per entrambi i percorsi
  `ServerMcp` registra una riga con il trasporto (`moderno` o `precedente`) e lo
  stato HTTP, oppure un errore di trasporto con testo fisso. Non riporta
  identificativi, intestazioni, corpo o messaggi del client. Il registro
  applicativo degli strumenti resta separato.
- **Interruttori.** Il Banco accende gli assistenti per ruolo dalle
  Impostazioni protette; nascono tutti spenti. Nella stessa scheda accende o
  spegne ogni assistente ammesso. Uno spegnimento, per ruolo o per assistente,
  vale entro 2 secondi, il tempo della copia delle impostazioni, e non chiude
  i collegamenti. L’impostazione «Dove si confermano le azioni» vale `CHAT`
  (predefinita) o `PICUS` e sta in `agenti_impostazioni`, con la revisione
  come le altre: chi salva una versione superata riceve un conflitto.
- **Assistenti collegati.** Il Banco vede in Logs › «Assistenti collegati»
  tutti i collegamenti aperti, con filtri per ruolo, assistente e testo e i
  conteggi per ruolo e per assistente. Può scollegare quello di qualsiasi
  account; la revoca lascia nel registro `ASSISTENTE_SCOLLEGATO_DAL_BANCO`.
  La persona può ricollegarlo se il ruolo e l’assistente restano ammessi.
- **Registro.** Ogni collegamento e ogni chiamata di strumento lasciano una
  voce con strumento ed esito, mai argomenti o risultati. Lo stesso vale per
  conferme, annullamenti e scollegamenti decisi dal Banco.
- **Privacy.** Gli strumenti restituiscono proiezioni ridotte: niente dati
  degli assistiti e niente dati personali degli utenti, con pseudonimi per gli
  operatori (QS-15). Titolo e testo delle comunicazioni sono campi liberi.
  Restano in PICUS anche nel dettaglio, negli invii e nel riepilogo del Banco.
  Per conferme di lettura e promemoria il riepilogo dell’assistente indica
  la data di invio. La pagina autenticata mostra anche il titolo.
  In esercizio la chiave degli pseudonimi deve essere stabile e di almeno
  32 byte UTF-8. Il controllo di esercizio ne verifica la presenza.
- **Strumenti di lettura.** Nome, descrizione e argomenti sono scritti nel
  codice; ogni strumento chiama le API degli altri moduli con l’identità
  dell’account, quindi vede quello che l’account vede nel sito. I rifiuti dei
  moduli tornano al modello come frasi fisse, mai con il messaggio
  dell’eccezione.

  | Ruolo | Strumenti |
  | --- | --- |
  | Tutti | `chi_sono`, `notifiche`, `catalogo`, `dettaglio_richiesta` |
  | Banco | `riepilogo_banco`, `coda_richieste`, `archivio_esiti`, `comunicazioni_inviate`, `quadro_trimestre`, `invii_mancanti` |
  | OPT | `mie_richieste`, `mia_offerta` |
  | OPT e operatori | `richieste_disponibilita`, `proposte_appuntamento`, `calendario`, `comunicazioni_ricevute`, `scheda_trimestre` |

  Le richieste escono con misura, comune, persona o nucleo, stato e date;
  dell’appuntamento solo giorno, ora e modalità; della descrizione solo se
  c’è. Le OPT escono con il nome dell’organizzazione, gli operatori come
  «Operatore» più sei cifre esadecimali, un HMAC dell’operatore e dell’account
  che legge con la chiave `PICUS_AGENTI_CHIAVE_PSEUDONIMI`. Lo stesso
  operatore ha quindi pseudonimi diversi per account diversi, e due assistenti
  di account diversi non possono unire le loro letture. L’assistente omette ore e costo degli
  operatori anche con tre o più schede. Il Banco può riaprire le rettifiche
  e la differenza tra due totali può rivelare i dati di una singola scheda.
  I totali restano consultabili dal Banco in PICUS. Il monitoraggio si legge
  dal modulo locale o, con la rendicontazione separata (ADR-014), dalle API
  del servizio con lo stesso risultato. Leggere una comunicazione
  dall’assistente non ne conferma la ricezione.
- **Scritture.** Uno strumento di azione prepara una proposta; l’assistente
  non cambia nulla da solo, tranne segnare come lette le notifiche.
  Lo strumento controlla con le letture dell’account che l’azione sia
  possibile e la salva in `agenti_azioni` con i soli identificativi e codici
  che servono. L’azione scade dopo 10 minuti. Ci sono tre livelli di conferma.

  | Strumento | Conferma |
  | --- | --- |
  | `segna_notifiche_lette` | Nessuna: si esegue subito e lascia la voce nel registro. |
  | `rispondi_disponibilita`, `prendi_in_carico`, `conferma_lettura`, `dai_assenso`, `promemoria_lettura` | Nella chat, se il client la permette e il Banco non ha scelto «Sempre in PICUS»; altrimenti in PICUS. |
  | `proponi_appuntamento` | Sempre in PICUS. |

  **Conferma nella chat.** Vale solo con il protocollo 2026-07-28 e se il
  client dichiara la capacità `elicitation.form`. Lo strumento risponde
  `input_required` con una richiesta di conferma in modalità form, scritta da
  PICUS con gli stessi dati che l’assistente può già leggere, e con un
  `requestState`. Il client richiama lo strumento con la risposta della
  persona e lo stesso `requestState` (pattern MRTR). Il `requestState` è
  sigillato dal server con un HMAC, con una chiave che vive nel processo, ed
  è legato all’account. Contiene l’id dell’azione, il collegamento, la
  scadenza dell’azione e il digest SHA-256 del nome dello strumento e degli
  argomenti. Una risposta riusata, di un altro account o per argomenti
  diversi non esegue nulla. Se la persona rifiuta, l’azione si annulla. Dopo
  un riavvio le risposte ancora in sospeso non valgono più e l’azione scade
  da sola.

  **Conferma in PICUS.** Il modulo `agenti` crea, tramite l’API delle
  notifiche, una notifica di tipo `AZIONE_ASSISTENTE` nella categoria «Da
  confermare». Contiene l’id dell’azione, il tipo, il riepilogo preparato da
  PICUS, il nome dell’assistente e la scadenza, con «Conferma» e «Annulla».
  Per `proponi_appuntamento` il pulsante è «Completa e conferma» e apre la
  pagina `/assistenti/azioni/{id}`. Le stesse azioni compaiono in «Da
  confermare» nella scheda «Assistenti AI». Alla conferma, all’annullamento o
  all’esito la notifica si aggiorna e conta come letta; scaduta, non conta tra
  le non lette. Sul telefono l’avviso push ha solo un testo generico: «Un
  assistente ha preparato un’azione: confermala in PICUS». Il protocollo
  2025-11-25 usa sempre la conferma in PICUS.

  Conferma e annullamento, dalla notifica, dalla scheda o dalla pagina,
  passano dalla sessione di PICUS con il token CSRF. La pagina mostra cosa
  farà l’azione con i dati letti in quel momento. In ogni percorso, anche in
  chat, la conferma passa l’azione da `IN_ATTESA` a `IN_CORSO` con un solo
  comando condizionato (account, ruolo, in attesa, non scaduta, collegamento
  attivo), quindi si esegue una volta sola. La riserva, l’effetto e il suo esito condividono la stessa
  transazione. Una risposta dopo il ritiro conferma insieme l’avviso di
  risposta tardiva e il rifiuto, lasciando invariato il contatto. In caso
  di errore il rollback ripristina lo stato in attesa. Una seconda transazione
  registra il fallimento solo se l’azione è ancora in attesa. Anche se questa
  scrittura fallisce, l’azione resta disponibile fino alla scadenza.
  «Annulla» chiude un’azione in attesa. Il ruolo o l’assistente spento dal
  Banco ferma anche le conferme.
  PICUS restituisce all’assistente una frase prestabilita tramite `esito_azione`.
  Un blocco transazionale per account serializza il conteggio e l’inserimento
  per rispettare il limite di 20 azioni in attesa. Il conteggio esclude le
  azioni scadute e i collegamenti revocati. Le azioni si cancellano dopo 30 giorni.

  | Ruolo | Strumenti di azione |
  | --- | --- |
  | Tutti | `segna_notifiche_lette`, `dai_assenso`, `proponi_appuntamento`, `esito_azione` |
  | Banco | `prendi_in_carico`, `promemoria_lettura` |
  | OPT e operatori | `rispondi_disponibilita`, `conferma_lettura` |

  L’assistente indica solo identificativi, scelte e date. Luogo e preferenze
  di una proposta, testi liberi che possono contenere dati personali, li
  scrive la persona nella pagina di conferma, con le regole e l’oscuramento
  del modulo delle richieste; non passano dall’assistente e non tornano a
  lui. Conferme e annullamenti, in chat e in PICUS, passano dal registro come
  `ASSISTENTE_AZIONE_CONFERMATA` e `ASSISTENTE_AZIONE_ANNULLATA`.
- **Pagine.** OPT e operatori gestiscono gli assistenti nella scheda
  «Assistenti AI» del profilo, il Banco in quella delle Impostazioni.
  L’indirizzo `/assistenti` rimanda alla scheda del proprio ruolo.

### Alternative scartate

- **Servizio separato `picus-agenti`.** Isola meglio carico e guasti, ma
  richiede un’API interna che agisce per conto degli utenti e un container in
  più. Resta la strada se QS-18 non regge: il modulo nasce con il confine per
  estrarlo, come la Rendicontazione (ADR-014).
- **API del browser con il cookie di sessione.** La specifica vieta di
  passare le credenziali del client, servirebbe il CSRF e l’assistente avrebbe
  tutti i permessi del sito.
- **Chiave API per account.** È una credenziale lunga che si copia a mano, non
  scade da sola e non ha consenso né ambiti; per HTTP la specifica chiede
  OAuth.
- **Server MCP locale (stdio).** Va installato su ogni computer, non funziona
  con gli assistenti web e mobile e tiene credenziali sul disco.
- **Libreria comunitaria `mcp-security`.** Dichiarata in lavorazione; il
  server di autorizzazione di Spring Security copre lo stesso bisogno.
- **Tutte le azioni confermate solo in PICUS.** È la scelta più semplice da
  controllare, ma costringe a cambiare app per ogni risposta. La conferma in
  chat dà la stessa garanzia, perché la chiede PICUS e il testo lo scrive
  PICUS; il Banco può comunque scegliere «Sempre in PICUS».
- **Registrazione dinamica (RFC 7591) per gli assistenti senza documento.**
  Avrebbe collegato Muse senza un `client_id` scritto a mano, ma apre un
  endpoint pubblico che crea client su richiesta di chiunque: servirebbero una
  tabella, limiti e pulizia, e il dominio del client non sarebbe più
  verificabile dal suo identificativo. Un documento custodito per ogni
  assistente noto costa un file JSON.
- **Domini dei client scritti a mano dal Banco.** Il Banco doveva conoscere
  il dominio esatto di ogni assistente prima che qualcuno provasse a
  collegarlo. I tentativi bloccati gli mostrano invece il sito e il nome
  dell’assistente da ammettere.

## Conseguenze

- Nessun container e nessun sistema di identità in più. Spenti, gli assistenti
  lasciano PICUS com’è oggi, senza migrazioni da annullare.
- La privacy si controlla in un solo posto, le proiezioni del modulo `agenti`.
- Il carico degli assistenti sta nello stesso processo della coda del Banco:
  servono i limiti e la prova QS-18.
- Il server di autorizzazione aggiunge endpoint pubblici (`/oauth2/**`,
  `/.well-known/**`) da coprire con test e con un’analisi di sicurezza.
- Le autorizzazioni in attesa di consenso vivono in memoria per 10 minuti, e
  la chiave che sigilla il `requestState` vive nel processo: PICUS resta a
  una sola istanza, come per i limitatori e i flussi SSE.
- In esercizio serve una variabile d’ambiente in più,
  `PICUS_AGENTI_CHIAVE_FIRMA`.
- Tabelle nuove (`agenti_ruoli`, `agenti_client_ammessi`,
  `agenti_collegamenti`, `agenti_azioni`, `agenti_tentativi`,
  `agenti_impostazioni`, `agenti_chiavi`), un tipo e una categoria di
  notifica, una scheda «Assistenti AI» nel profilo e nelle Impostazioni del
  Banco, una scheda «Assistenti collegati» in Logs, una pagina di conferma
  delle azioni; l’informativa sulla privacy va aggiornata.
