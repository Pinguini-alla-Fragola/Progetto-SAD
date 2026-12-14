# ADR-022: Gli assistenti AI si collegano a PICUS con un server MCP interno

- **Stato** Proposta
- **Data di registrazione** 2026-12-13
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
`api` (`utenze.api.AccessiAssistentiApi`, `registro.api.AnnotazioniApi`) e
ArchUnit lo controlla.

- **Server di autorizzazione.** PICUS è anche il server OAuth 2.1, con quello
  compreso in Spring Security 7.1. Il consenso si dà con la sessione di PICUS,
  quindi accesso, passkey e «Resta connesso» restano quelli di oggi. I client
  sono solo pubblici, con PKCE S256 e consenso esplicito a ogni collegamento.
  Si riconoscono dal documento pubblicato al loro `client_id` (Client ID
  Metadata Document); niente registrazione dinamica. Il documento vale solo se
  il suo host è tra i domini ammessi dal Banco, e l’elenco parte vuoto.
  Ogni IP ha 180 richieste OAuth al minuto e quattro simultanee. Per i
  documenti si condividono le letture in corso, fino a 16 indirizzi insieme.
  Due cache LRU da 200 voci distinguono documenti validi (10 minuti) ed
  errori (2 minuti). Il controllo DNS preliminare esclude gli indirizzi
  locali, NAT64 e IPv4 compatibili. Il client HTTPS può risolvere nuovamente
  il nome in connessione. Rimane quindi il rischio di DNS rebinding, da
  contenere ammettendo solo domini fidati e limitando in rete le destinazioni
  raggiungibili dal servizio.
- **Token.** Il token di accesso è un JWT ES256 di 10 minuti con audience
  `/mcp`, firmato con una chiave che vive solo nel processo: un riavvio chiede
  ai client un rinnovo. Il token di rinnovo è opaco, dura 30 giorni come
  «Resta connesso» e cambia a ogni uso. V90 conserva le impronte SHA-256 del
  token corrente e di quello immediatamente precedente. Solo il corrente
  consente il rinnovo. Il riuso del precedente chiude il collegamento. Un token
  più vecchio viene rifiutato senza revoca, perché la sua impronta non è più disponibile.
- **Ambiti.** `picus.lettura` serve sempre; `picus.azioni` è facoltativo nel
  consenso. Uno strumento di azione chiamato senza `picus.azioni` riceve
  `403 insufficient_scope`, così il client lo chiede all’utente (step-up).
- **Controlli a ogni chiamata.** `/mcp` ha una catena di filtri propria: solo
  `Authorization: Bearer`, niente cookie né CSRF, `Origin` di PICUS o assente.
  Dopo la firma, ogni chiamata controlla che il collegamento sia aperto, il
  dominio del client ancora ammesso, l’account attivo con le stesse
  credenziali e lo stesso ruolo del consenso, gli assistenti del ruolo accesi.
  Ogni account ha al più 60 chiamate al minuto e 4 insieme, poi `429` con
  `Retry-After`.
- **Protocollo.** L’SDK Java di MCP 2.2 serve la versione 2026-07-28 senza
  stato e, per i client che non la conoscono ancora, la 2025-11-25 senza
  sessione, sullo stesso `/mcp`. Gli strumenti sono gli stessi. Il gestore HTTP di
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
  Impostazioni protette; nascono tutti spenti. Uno spegnimento vale entro 2
  secondi e non chiude i collegamenti.
- **Registro.** Ogni collegamento e ogni chiamata di strumento lasciano una
  voce con strumento ed esito, mai argomenti o risultati.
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
  «Operatore» più sei cifre esadecimali, un HMAC dell’account con la chiave
  `PICUS_AGENTI_CHIAVE_PSEUDONIMI`. L’assistente omette ore e costo degli
  operatori anche con tre o più schede. Il Banco può riaprire le rettifiche
  e la differenza tra due totali può rivelare i dati di una singola scheda.
  I totali restano consultabili dal Banco in PICUS. Il monitoraggio si legge
  dal modulo locale o, con la rendicontazione separata (ADR-014), dalle API
  del servizio con lo stesso risultato. Leggere una comunicazione
  dall’assistente non ne conferma la ricezione.
- **Scritture.** Uno strumento di azione prepara una proposta che la persona
  conferma in PICUS entro 10 minuti; l’assistente non cambia nulla da solo.
  Lo strumento controlla con le letture dell’account che l’azione sia
  possibile, la salva in `agenti_azioni` con i soli identificativi e codici
  che servono e restituisce il link di `/assistenti/azioni/{id}`. La pagina,
  nella sessione di PICUS e con il token CSRF, mostra cosa farà l’azione con i
  dati letti in quel momento; «Conferma» la passa a in corso con un solo
  comando condizionato (account, ruolo, in attesa, non scaduta, collegamento
  attivo). La riserva, l’effetto e il suo esito condividono la stessa
  transazione. Una risposta dopo il ritiro conferma insieme l’avviso di
  risposta tardiva e il rifiuto, lasciando invariato il contatto. In caso
  di errore il rollback ripristina lo stato in attesa. Una seconda transazione
  registra il fallimento solo se l’azione è ancora in attesa. Anche se questa
  scrittura fallisce, l’azione resta disponibile fino alla scadenza.
  «Annulla» chiude un’azione in attesa. Il ruolo spento dal Banco ferma anche le conferme.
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
  del modulo delle richieste; non tornano all’assistente. Conferme e
  annullamenti passano dal filtro del registro come
  `ASSISTENTE_AZIONE_CONFERMATA` e `ASSISTENTE_AZIONE_ANNULLATA`.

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

## Conseguenze

- Nessun container e nessun sistema di identità in più. Spenti, gli assistenti
  lasciano PICUS com’è oggi, senza migrazioni da annullare.
- La privacy si controlla in un solo posto, le proiezioni del modulo `agenti`.
- Il carico degli assistenti sta nello stesso processo della coda del Banco:
  servono i limiti e la prova QS-18.
- Il server di autorizzazione aggiunge endpoint pubblici (`/oauth2/**`,
  `/.well-known/**`) da coprire con test e con un’analisi di sicurezza.
- Le autorizzazioni in attesa di consenso vivono in memoria per 10 minuti:
  PICUS resta a una sola istanza, come per i limitatori e i flussi SSE.
- Tabelle nuove (`agenti_ruoli`, `agenti_client_ammessi`,
  `agenti_collegamenti`, `agenti_azioni`), una voce nel menu dell’account, una
  pagina di conferma delle azioni, una scheda nelle Impostazioni del Banco;
  l’informativa sulla privacy va aggiornata.
