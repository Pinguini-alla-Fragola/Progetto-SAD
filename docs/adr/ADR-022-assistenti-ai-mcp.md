# ADR-022 · Collegare gli assistenti AI a PICUS tramite MCP

- **Stato** Proposta
- **Data di registrazione** 2026-12-13, aggiornata il 2026-12-15
- **Riferimenti** [ADR-001](ADR-001-monolite-modulare-mvc.md) · [ADR-008](ADR-008-chiusura-sessioni-revoca-password.md) · [ADR-013](ADR-013-resta-connesso-sul-dispositivo.md) · [ADR-014](ADR-014-rendicontazione-servizio-separato.md) · specifica MCP 2026-07-28

## Decisione

Il modulo **Agenti** espone `/mcp` nella webapp. Un assistente collegato può
leggere una selezione dei dati accessibili al titolare dell’account. Per
modificare una pratica prepara un’azione che la persona deve confermare.
L’unica operazione immediata è segnare le notifiche come lette.

Il Banco decide quali assistenti ammettere e per quali ruoli. Ogni persona
sceglie se collegare un assistente e quali permessi concedergli. PICUS
controlla questi permessi a ogni chiamata e registra l’esito.

Per esempio, un operatore può chiedere quali richieste di disponibilità
aspettano una risposta. L’assistente mostra i dati essenziali, poi prepara
la risposta scelta. Finché l’operatore non conferma, il contatto rimane
in attesa.

## Perché il server è nella webapp

Banco, OPT e operatori vogliono consultare il proprio lavoro senza copiare
informazioni dall’app nella chat. Il Model Context Protocol (MCP) offre agli
assistenti un’interfaccia comune. Il server interno riusa l’accesso a PICUS,
i controlli sulle singole pratiche e le transazioni dei moduli.

`agenti` comunica con gli altri moduli attraverso i loro package `api`.
Per esempio, usa `utenze.api.AccessiAssistentiApi` per l’identità,
`registro.api.AnnotazioniApi` per le annotazioni e l’API di Comunicazioni
per le notifiche. ArchUnit verifica questo confine.

La scelta evita un ulteriore servizio da distribuire. In compenso, gli
assistenti condividono le risorse della coda del Banco. Per questo PICUS
limita le chiamate e misura i tempi di risposta durante il picco trimestrale.

## Chi autorizza il collegamento

1. **Il Banco abilita il ruolo e l’assistente** nelle Impostazioni protette.
   All’avvio iniziale tutti i ruoli sono disattivati e l’elenco dei client
   ammessi è vuoto. Il Banco inserisce un dominio a mano oppure valuta i
   tentativi di collegamento in «Da decidere», con «Ammetti» e «Ignora».
2. **La persona accede a PICUS** con la sessione consueta, anche tramite
   passkey o «Resta connesso». Per ogni collegamento approva esplicitamente
   `picus.lettura` e può aggiungere `picus.azioni`. Se serve un permesso
   mancante, il client riceve `403 insufficient_scope` e può chiedere
   un nuovo consenso.
3. **PICUS mantiene un solo collegamento aperto per account e `client_id`**.
   Un nuovo consenso sostituisce il precedente, anche quando aggiunge un
   permesso. Dopo «Collega» il browser apre la pagina del client, che può
   trovarsi sul computer della persona, per esempio su `127.0.0.1`.

La pagina `/assistenti` rimanda alla scheda «Assistenti AI» del profilo
per OPT e operatori e delle Impostazioni per il Banco.

| Operazione del Banco | Effetto |
| --- | --- |
| Disattivare un ruolo o un assistente | Le nuove chiamate e le conferme si fermano entro 2 secondi. I collegamenti restano aperti e possono riprendere alla riattivazione finché il rinnovo è valido. |
| Scollegare un account da un assistente | Il collegamento si chiude. Per accedere di nuovo serve un nuovo consenso. L’operazione è disponibile in Logs › Assistenti collegati, con filtri per ruolo, assistente o testo e conteggi per ruolo e assistente. |
| Scegliere «Sempre in PICUS» | Tutte le azioni che richiedono conferma passano da PICUS, anche quando la chat supporta la conferma. |

PICUS conserva la modalità di conferma in `agenti_impostazioni`.
Il valore predefinito è `CHAT`, l’altro è `PICUS`. Le modifiche alle
impostazioni richiedono la revisione corrente. Un salvataggio su una
versione superata produce un conflitto.

## Quali informazioni riceve l’assistente

Ogni strumento interroga le API con l’identità dell’account collegato.
Il modulo Agenti seleziona i campi da restituire al fornitore esterno.
I nomi, le descrizioni e gli argomenti degli strumenti sono definiti nel
codice. In caso di rifiuto, il client riceve una frase prestabilita che
omette i dettagli interni dell’errore.

| Dati | Cosa vede l’assistente |
| --- | --- |
| Richieste | Misura, comune, persona o nucleo, stato e date. Per la descrizione vede soltanto se è presente. I dati degli assistiti restano in PICUS. |
| Appuntamenti | Giorno, ora e modalità. Luogo, recapiti e preferenze restano in PICUS. |
| Organizzazioni e operatori | Nome della OPT e pseudonimo dell’operatore, per esempio «Operatore 7F3A2C». PICUS calcola le sei cifre esadecimali con un HMAC che dipende dall’operatore e dall’account che legge. Lo pseudonimo cambia tra account. |
| Comunicazioni | Informazioni sull’invio, senza titolo o testo libero, anche nel dettaglio e nel riepilogo del Banco. Per le conferme e i promemoria la chat mostra la data di invio. La pagina autenticata mostra anche il titolo. La consultazione in chat lascia invariata la conferma di ricezione. |
| Rendicontazione | Conteggi di attività. Ore e costi restano in PICUS anche con tre o più schede, perché il confronto tra totali prima e dopo una rettifica può rivelare dati individuali. Il modulo locale e il servizio separato applicano la stessa selezione. |

### Strumenti di lettura per ruolo

| Destinatari | Strumenti |
| --- | --- |
| Tutti | `chi_sono`, `notifiche`, `catalogo`, `dettaglio_richiesta` |
| Banco | `riepilogo_banco`, `coda_richieste`, `archivio_esiti`, `comunicazioni_inviate`, `quadro_trimestre`, `invii_mancanti` |
| OPT | `mie_richieste`, `mia_offerta` |
| OPT e operatori | `richieste_disponibilita`, `proposte_appuntamento`, `calendario`, `comunicazioni_ricevute`, `scheda_trimestre` |

## Come si conferma un’azione

L’assistente indica identificativi, scelte e date. PICUS ricontrolla i
permessi, verifica che l’azione sia possibile e salva solo i parametri
necessari in `agenti_azioni`. La persona ha **10 minuti** per confermare
oppure annullare. L’assistente può consultare lo stato con `esito_azione`,
che riporta anche l’esito in una frase prestabilita quando disponibile.

| Strumento | Ruolo | Quando si esegue |
| --- | --- | --- |
| `segna_notifiche_lette` | Tutti | Subito, con una voce nel registro. |
| `prendi_in_carico`, `promemoria_lettura` | Banco | Dopo conferma in chat o in PICUS. |
| `rispondi_disponibilita`, `conferma_lettura` | OPT e operatori | Dopo conferma in chat o in PICUS. |
| `dai_assenso` | Tutti, secondo la pratica | Dopo conferma in chat o in PICUS. |
| `proponi_appuntamento` | Tutti, secondo la pratica | Sempre in PICUS. La persona completa la proposta e la conferma. |

### Nella chat

La conferma in chat richiede MCP 2026-07-28, un client che dichiari
`elicitation.form` e il consenso del Banco a usare questa modalità.
PICUS genera un riepilogo con gli stessi dati disponibili all’assistente e
risponde `input_required`. Il client richiama lo strumento con la risposta
della persona e lo stesso `requestState`, secondo il modello MRTR.
Il rifiuto annulla l’azione.

Un HMAC lega `requestState` all’account. Lo stato contiene l’identificativo
dell’azione, il collegamento, la scadenza e l’impronta SHA-256 del nome dello
strumento e degli argomenti. PICUS rifiuta il riuso, il cambio di account o
di collegamento e la modifica degli argomenti. La chiave vive nel processo.
Un riavvio invalida le risposte ancora in sospeso e le azioni scadono.

### In PICUS

Quando la chat non è disponibile o il Banco richiede la conferma nel sito,
PICUS crea una notifica `AZIONE_ASSISTENTE` nella categoria «Da confermare».
Questo percorso vale anche per MCP 2025-11-25. La notifica contiene
identificativo, tipo di azione, riepilogo, assistente e scadenza. La stessa
azione compare nella scheda «Assistenti AI». Sul telefono arriva solo un
avviso generico, senza dettagli della pratica.

La persona sceglie «Conferma» o «Annulla». Per gli appuntamenti,
«Completa e conferma» apre `/assistenti/azioni/{id}` con i dati aggiornati
della pratica. Il luogo, richiesto solo in presenza, e le preferenze
facoltative si inseriscono qui. Restano nel modulo Richieste, che applica
le regole di oscuramento previste per le preferenze.

Le operazioni sul sito richiedono la sessione e il token CSRF. Alla conclusione
PICUS aggiorna la notifica e la segna come letta. Le notifiche scadute sono
escluse dal conteggio delle non lette.

### Una sola esecuzione

PICUS ammette fino a **20 azioni in attesa per account**. Un blocco
transazionale per account protegge insieme il conteggio e l’inserimento.
Il conteggio esclude le azioni scadute e i collegamenti revocati.

La conferma, in chat o nel sito, porta l’azione da `IN_ATTESA` a `IN_CORSO`
con un solo aggiornamento condizionato. PICUS verifica account, ruolo, stato,
scadenza e collegamento attivo. Due conferme simultanee producono al massimo
un’esecuzione.

- La prenotazione dell’azione, la modifica e il salvataggio dell’esito
  avvengono nella stessa transazione. Una risposta a un contatto già ritirato
  salva insieme l’avviso di risposta tardiva e il rifiuto. Il contatto resta invariato.
- Un errore annulla la transazione. Una seconda transazione registra il
  fallimento solo se l’azione è ancora in attesa. Se fallisce anche questa
  scrittura, l’azione resta disponibile fino alla scadenza.
- Una pulizia giornaliera elimina le azioni preparate da più di 30 giorni.
  Il registro delle operazioni segue il proprio periodo di conservazione.

## Dettagli tecnici

### Identità dei client

PICUS usa il server OAuth 2.1 di Spring Security 7.1, con client pubblici
e PKCE S256. Un client si identifica con il documento pubblicato all’indirizzo indicato dal proprio
`client_id` (*Client ID Metadata Document*). Per autorizzare il collegamento
il dominio deve essere ammesso e attivo in `agenti_client_ammessi`.
Per un dominio sconosciuto PICUS registra in `agenti_tentativi` un solo
tentativo in sospeso per account e dominio, con ruolo, ora e nome se leggibile
dal documento. La persona vede che il Banco ha ricevuto la richiesta.

Per i client che accettano un `client_id` inserito a mano ma non pubblicano
il documento, come Muse di Meta, PICUS lo conserva in
`agenti/documenti-custoditi/*.json`. Il file ha lo stesso formato e gli stessi
controlli sul dominio e sugli indirizzi di ritorno. Il server lo legge
localmente e rifiuta l’avvio se il file è invalido. Solo questi file possono
indicare `origini_completamento`, le origini HTTPS raggiunte dopo il ritorno
al client, come `https://muse.ai`. La pagina di consenso le include in
`form-action` perché Chrome controlla l’intera catena di reindirizzamenti.

Per i documenti remoti il server condivide le letture in corso, con un massimo
di 16 indirizzi contemporanei. Due cache LRU da 200 voci ciascuna conservano
i documenti validi per 10 minuti e gli errori per 2 minuti. Il server risolve
il nome una sola volta, accetta solo indirizzi pubblici ed esclude anche NAT64
e indirizzi IPv4 compatibili. Si collega all’indirizzo verificato e usa il nome
del server per SNI e per il controllo TLS.

### Collegamenti e token

PICUS registra i ruoli in `agenti_ruoli` e i collegamenti in
`agenti_collegamenti`. Un blocco consultivo per account e client ordina i
consensi concorrenti. Nella stessa transazione il nuovo consenso chiude i
precedenti. La migrazione V96 ha chiuso i duplicati e aggiunto un indice
univoco parziale sui collegamenti aperti. Se lo scambio del codice viola
il vincolo, il client riceve `invalid_grant` e ripete il collegamento.

| Credenziale | Durata | Gestione |
| --- | --- | --- |
| Token di accesso | 10 minuti | JWT firmato con ES256 e destinato a `/mcp`. PICUS controlla la firma e lo stato del collegamento a ogni richiesta. |
| Token di rinnovo | 30 giorni | Token opaco, sostituito dopo ogni uso. Dalla V90 PICUS conserva le impronte SHA-256 del token corrente e di quello subito precedente. |

Solo il token corrente permette di rinnovare. Riutilizzare quello
immediatamente precedente chiude il collegamento. Un token più vecchio
viene rifiutato senza revoca, perché la sua impronta non è più disponibile.

In esercizio `scripts/doctor.py` controlla due chiavi di almeno 32 byte
ciascuna. `PICUS_AGENTI_CHIAVE_PSEUDONIMI` mantiene stabili gli pseudonimi.
`PICUS_AGENTI_CHIAVE_FIRMA` protegge con AES-256-GCM la chiave di firma
conservata in `agenti_chiavi`. Così un riavvio mantiene validi i token
di accesso. Se cambia la chiave d’ambiente, PICUS genera una nuova chiave
di firma. I token di accesso in corso perdono validità, i collegamenti restano
aperti. In sviluppo e demo la chiave di firma può vivere solo in memoria.
In questo caso il log segnala che un riavvio richiederà il rinnovo dei token.

### Controlli a ogni chiamata

`/mcp` accetta solo `Authorization: Bearer` e un’intestazione `Origin`
assente o corrispondente a PICUS. La catena di filtri dedicata esclude i
cookie di sessione e il controllo CSRF. Verifica che il collegamento sia
aperto, che il ruolo e l’assistente siano abilitati e che l’account sia attivo
con lo stesso ruolo e le stesse credenziali del consenso. Un cambio di
password o una revoca chiude il collegamento alla prima chiamata.

`ServerMcp` usa l’SDK Java MCP 2.2.1 per le versioni 2026-07-28 e 2025-11-25.
Entrambe usano `/mcp` senza sessione e condividono la definizione di strumenti,
argomenti ed esiti. Spring MVC passa all’SDK solo le intestazioni necessarie
al protocollo e alla verifica dell’origine. L’identità viene dal filtro.
Il token del client e i cookie restano esclusi dal trasporto.

| Ambito | Limite al minuto | Chiamate simultanee |
| --- | ---: | ---: |
| OAuth per indirizzo IP | 180 | 4 |
| Strumenti per account | 60 | 4 |
| Strumenti per l’intera webapp | — | 20 |

Al superamento dei limiti PICUS restituisce `429` con `Retry-After`.

### Registro e log tecnici

Il Banco consulta nel registro i collegamenti, le chiamate agli strumenti
**anche in sola lettura**, le conferme, gli annullamenti e gli scollegamenti
decisi dal Banco. Le chiamate riportano il nome dello strumento e l’esito.
Gli argomenti e i risultati restano esclusi. Le conferme e gli annullamenti
usano `ASSISTENTE_AZIONE_CONFERMATA` e `ASSISTENTE_AZIONE_ANNULLATA`.
Lo scollegamento disposto dal Banco usa `ASSISTENTE_SCOLLEGATO_DAL_BANCO`.

Il log tecnico ha un compito diverso. Per evitare che l’SDK registri dati
della richiesta, metadati del client o dettagli delle eccezioni,
`io.modelcontextprotocol` è disattivato a tutti i livelli. `ServerMcp`
scrive il trasporto (`moderno` o `precedente`) e lo stato HTTP, oppure
un messaggio di errore fisso. Omette identificativi, intestazioni, corpo
e messaggi del client.

## Alternative considerate

| Alternativa | Motivo della scelta |
| --- | --- |
| Servizio separato `picus-agenti` | Isolerebbe meglio carico e guasti. Richiede un container e un’API interna che operi per conto degli utenti. Resta un’opzione se il carico compromette la coda del Banco. |
| API del browser con il cookie di sessione | Darebbe all’assistente tutti i permessi del sito e richiederebbe la gestione del CSRF. MCP richiede di tenere separate le credenziali del client. |
| Chiave API per account | Una chiave copiata a mano non gestisce consenso, scadenza e permessi come OAuth. |
| Server MCP locale via `stdio` | Servirebbe un’installazione su ogni computer, con credenziali sul disco e senza copertura dei client web e mobili. |
| Libreria `mcp-security` | Al momento della decisione era in sviluppo. Spring Security copriva già l’autorizzazione. |
| Conferma obbligatoria nel sito | Imporrebbe di cambiare applicazione a ogni risposta. Il Banco può comunque scegliere questa modalità. |
| Registrazione dinamica dei client (RFC 7591) | Richiederebbe un endpoint pubblico, un archivio e controlli dedicati. Il dominio non sarebbe più verificabile dal `client_id`. Per i client noti basta un documento locale. |
| Solo domini inseriti a mano dal Banco | I tentativi in sospeso mostrano anche nome e dominio degli assistenti richiesti dagli utenti. |

## Conseguenze e verifiche

I contatori, i consensi in attesa per 10 minuti e la chiave di `requestState`
vivono in memoria. Come per i flussi SSE, il progetto prevede una sola istanza
della webapp. Una distribuzione su più istanze richiederebbe di riesaminare
questi dati condivisi.

La disattivazione degli assistenti conserva le tabelle e i collegamenti.
Prima dell’uso in esercizio occorre aggiornare l’informativa sulla privacy
e verificare gli endpoint pubblici `/oauth2/**` e `/.well-known/**`.

| Aspetto da verificare | Scenario |
| --- | --- |
| Dati restituiti al fornitore esterno | [QS-8A](../quality-scenarios/QS-8A-privacy-assistenti.md) |
| Conferma ed esecuzione singola | [QS-8B](../quality-scenarios/QS-8B-azioni-assistenti.md) |
| Isolamento tra account e validità del collegamento | [QS-8C](../quality-scenarios/QS-8C-isolamento-assistenti.md) |
| Tempi della coda durante il picco trimestrale | [QS-8D](../quality-scenarios/QS-8D-carico-assistenti.md) e [QS-03](../quality-scenarios/QS-03-performance.md) |
| Disattivazione per ruolo o per assistente | [QS-8E](../quality-scenarios/QS-8E-spegnimento-assistenti.md) |
| Tracciabilità delle operazioni | [QS-8F](../quality-scenarios/QS-8F-registro-assistenti.md) |
