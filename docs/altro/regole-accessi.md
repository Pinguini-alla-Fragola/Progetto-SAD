# Regole comuni per account e credenziali

Versione 0.4 del **16 dicembre 2026**. Specifica di supporto alle storie di accesso, gestione e riattivazione degli account. Le soglie confermate dal committente sono registrate in [Q-16](open-questions.md#q-16-credenziali-e-link).

## Account e permessi

Ogni OPT usa un account organizzativo e una email, anche quando eroga tramite un professionista esterno. Gli account personali di ruolo Operatore spettano agli interni del Banco e agli esterni pagati dal Banco. La tipologia organizzativa è distinta dalla qualifica professionale e il server accetta soltanto queste due tipologie. La creazione manuale OPT #44 è indipendente da CSV #24. Il coordinamento Banco usa un account distinto. [Matrice dei permessi](regole-funzionali.md).

Gli stati ammessi per l’utenza sono In attesa di attivazione, Attivo e Revocato. La revoca riguarda il singolo account organizzativo OPT (#26) o personale del Banco (#30) e invalida sessioni e link ancora validi. Se l’erogatore revocato ha pratiche assegnate In programmazione o Confermate, PICUS le annulla e conserva lo storico. Le modalità di conservazione e riattivazione sono descritte sotto. [Decisione Q-18](open-questions.md#q-18-subentro-nelle-pratiche-dopo-revoca) · [Conservazione e riattivazione](#referente-email-di-accesso-e-riattivazione)

Ogni account sceglie dal menu dell'account (#379, #380) il tema dell'interfaccia, Pinguini alla Fragola (predefinito) o Banco Alimentare della Campania, e il suo aspetto, Chiaro (predefinito), Scuro o Automatico. `GET` e `PUT /api/account/tema` leggono e cambiano insieme tema e aspetto dell'account della sessione e rifiutano un codice fuori elenco senza salvare nulla; gli elenchi vivono solo in `TemaInterfaccia` e `AspettoInterfaccia`. Le pagine arrivano già con tema e aspetto scelti, quelle prima dell'accesso restano Pinguini alla Fragola chiaro.

## Referente, email di accesso e riattivazione

| Operazione | Regola |
| --- | --- |
| Referente dell'OPT (#402) | L'OPT legge e cambia nome, cognome e telefono del referente dal proprio profilo (`GET` e `PUT /api/opt/profilo`), sempre e solo per l'organizzazione della sessione. Nome e cognome vanno indicati insieme; con tutti i campi vuoti il referente si toglie. Nome e cognome al massimo 80 caratteri, solo lettere, spazi, apostrofi, punti e trattini; spazi ripuliti. Account, email di accesso e richieste restano gli stessi. Il Banco vede il referente nell'elenco Account, nella scheda e nella rubrica |
| Email di accesso di un'OPT (#406) | Solo il Banco (`PUT /api/opt/{id}/email`), per un'OPT attiva o in attesa; un'OPT revocata va prima riattivata. L'indirizzo deve essere libero, anche fra gli account revocati (409 sul campo `email`). Il cambio avviene sotto il lock dell'account e chiude i link di attivazione e di recupero emessi prima; un link chiesto in parallelo con il vecchio indirizzo non parte. Un'OPT attiva entra con il nuovo indirizzo e la stessa password, sessioni e passkey restano valide; un'OPT in attesa riceve subito un nuovo link al nuovo indirizzo |
| Riattivazione (#410) | Solo il Banco (`POST /api/opt/{id}/riattiva` e `/api/operatori/{id}/riattiva`), per un account revocato del ruolo indicato, sulla stessa utenza e con la stessa email. Torna attivo se aveva già scelto una password, altrimenti in attesa con un nuovo link di attivazione. Sessioni, link e passkey annullati dalla revoca restano annullati: si entra con un nuovo accesso. Una seconda riattivazione dello stesso account risponde 409 |
| Conservazione dopo la revoca (#42) | La revoca registra la data. Entro 5 anni (`picus.utenze.conservazione-dopo-revoca`, `P5Y`) l'OPT riattivata ritrova il profilo; dopo, sede, foto e referente si svuotano alla riattivazione e non tornano più. I dati restano conservati fino alla scadenza esclusa, con la stessa regola per la scheda del Banco, la rubrica, la foto, la riattivazione e la ricerca. `UtenzeApi.datiScadutiFinoA` dà, per ogni account con dati scaduti, l'istante fino a cui escluderli: quello della ricerca per un revocato oltre il termine, quello della riattivazione, per sempre, per chi è tornato dopo |

## Credenziali e link

| Aspetto | Regola o soglia da validare |
| --- | --- |
| Password | Almeno 12 caratteri; stessa policy per attivazione e recupero |
| Attivazione | Link email monouso valido 72 ore; l’utente sceglie la password |
| Reinvio attivazione | Solo account in attesa; nuovo link invalida il precedente |
| Reinvio richiesto dall’utente | Con la propria email, senza sessione; stessi limiti delle richieste di recupero |
| Recupero | Solo account attivo, link monouso di 15 minuti |
| Password cambiata | Nuova password valida, precedente non più utilizzabile |
| Tentativi ripetuti | Dopo cinque fallimenti in cinque minuti si attendono 60 secondi |
| Richieste di recupero | Con la propria email, senza sessione; per ogni email, al massimo 3 richieste in 5 minuti e 10 nelle 24 ore dalla stessa origine (indirizzo IPv4 o rete IPv6 /64) e 100 nelle 24 ore da tutte; i limiti di 24 ore sono in comune con il reinvio dell’attivazione; soglie da validare; un nuovo link invalida il precedente |
| Cambio password dal link | Stessa regola della password iniziale; il link si consuma insieme al cambio e chiude gli altri link aperti dell’account. Password da correggere: nessun cambio e link ancora valido. Link scaduto o già usato: nessun cambio e invito a una nuova richiesta |
| Messaggi pubblici | Stesso riscontro per email esistente o non abilitata, senza rivelare l’account |
| Logout | Sessione terminata sul server; successivo riuso della sessione negato |

Gli account in attesa usano il reinvio dell'attivazione. I link scaduti, consumati o associati a un account revocato vengono respinti. La durata massima della sessione è configurata a otto ore. [Configurazione applicativa](../../src/main/resources/application.yml)

## Passkey

Un account attivo può accedere anche con una passkey (WebAuthn), senza email né password. Il login con email e password e il recupero della password restano invariati (#259, #316).

| Aspetto | Regola |
| --- | --- |
| Registrazione | Da sessione aperta, ripetendo la password dell’account a ogni richiesta, con qualunque metodo sia stata aperta la sessione. Una cerimonia annullata o fallita non aggiunge nulla. Se tra le opzioni e la conferma le credenziali cambiano (recupero o cambio della password), la conferma risponde 400 e non salva la passkey: si riparte dalle opzioni |
| Numero | Al massimo 10 passkey per account |
| Sfida | Valida 5 minuti e monouso, anche se la verifica fallisce. Una sola per tipo di cerimonia (registrazione o accesso) in ogni sessione: avviarne una seconda dello stesso tipo sostituisce la sfida della prima, la cui conferma fallisce e consuma anche la nuova sfida. Il client annulla la cerimonia in corso prima di avviarne un’altra |
| Origine e contesto | Nel browser PICUS accetta la propria origine HTTPS e consente HTTP solo su localhost. Rifiuta le richieste da frame di un’altra origine (400 in registrazione, 401 in accesso). Per l’[app Android](app-desktop-e-mobile.md) accetta anche le origini `android:apk-key-hash:…` dei certificati configurati in `PICUS_APP_ANDROID_IMPRONTE`. |
| Dimensione della richiesta | Il corpo delle richieste passkey non supera 32 KB, controllati in lettura; oltre il limite la risposta è 413 |
| Accesso | Apre la sessione con il ruolo dell’account. Passkey non valida, sfida scaduta o account revocato: stesso 401 generico, nessuna sessione e nessuna indicazione sullo stato dell’account |
| Rimozione | Stessa conferma con la password. Le altre sessioni dell’account si chiudono, comprese quelle aperte con la passkey tolta; resta aperta quella di chi l’ha rimossa. Se le credenziali sono cambiate dopo l’apertura di quella sessione (password, recupero, un’altra rimozione), la passkey non viene rimossa, la risposta è 401 e anche quella sessione si chiude |
| Password di conferma errata | Errore di validazione (400) sul campo password; 429 oltre 10 password errate in 5 minuti per account; gli altri esiti, riusciti o no, non contano |
| Revoca dell’account | Le passkey dell’account vengono eliminate, come sessioni e link |
| Recupero della password | Alla conferma della nuova password si eliminano tutte le passkey dell’account (confermato dal PO). Prima della conferma il modulo di recupero avvisa sempre l’utente: «Confermando la nuova password, tutte le passkey del tuo account verranno eliminate. Per accedere di nuovo con una passkey, dovrai registrarne una nuova» |
| Cambio della password da una sessione aperta | Il PO ha confermato che le passkey dovranno restare valide. Il flusso disponibile oggi per sostituire la password è il recupero tramite link descritto sopra. |
| Dati conservati | Solo identificativo e chiave pubblica della credenziale, contatore delle firme, nome scelto, date e flag di backup della credenziale (BE e BS, vuoti per le credenziali registrate prima che si conservassero); un identificativo casuale per account. Nessuna chiave privata, dato biometrico o risposta completa del dispositivo, né nei log |

## Dati e import CSV

Campi della OPT: codice struttura, nome, comune ed email; il codice fiscale non si chiede. Per l’operatore sono nome/cognome, email, telefono facoltativo, codice fiscale (16 lettere o cifre, senza verifica del carattere di controllo), tipologia (interno del Banco o esterno pagato dal Banco), misure e territorio. Elenco completo e obbligatorietà restano da validare.

L’importazione accetta CSV in UTF-8 con BOM facoltativo e campi separati da virgola o punto e virgola. Le intestazioni obbligatorie sono `codice_struttura`, `nome_opt`, `comune` ed `email`. Prima di confermare l’importazione, il Banco vede l’esito previsto di ogni riga. [Lettore CSV](../../src/main/java/it/unina/picus/utenze/interno/applicazione/LettoreCsvOpt.java)

- File illeggibile o colonna mancante: nessuna riga importata.
- Righe invalide scartate, valide importate; report con riga e motivo. Tutte le righe coinvolte in duplicati interni scartate.
- Nuova OPT valida: account in attesa e link di attivazione.
- OPT esistente non revocata: aggiornare soltanto nome/comune, conservando password, stato ed email. Email differente segnalata per gestione manuale.
- OPT assente dal file: nessuna revoca. OPT revocata: nessuna riattivazione e segnalazione nel report.

Il Banco può scaricare il modello dalla schermata di importazione o creare una singola OPT manualmente. PICUS salva gli inviti insieme agli account importati e li spedisce in seguito. [Manuale del Banco](../../src/main/resources/templates/aiuto/manuale-banco.html) · [ADR-009](../adr/ADR-009-inviti-dopo-importazione-opt.md)

## Verifiche per incremento

Server: identità, ruolo, titolarità e assegnazione attendibili; nessun permesso ricavato da campi alterati dal client. Convenzione tecnica: 401 senza autenticazione valida, 403 con autenticazione e permesso mancante; interfaccia con messaggi comprensibili. Le operazioni pubbliche di login, recupero e reinvio seguono le rispettive regole. Prove con dati e account sintetici, senza identificativi di assistiti.
