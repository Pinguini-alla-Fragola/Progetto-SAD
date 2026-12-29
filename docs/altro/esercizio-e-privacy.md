# Esercizio e trattamento dei dati

Indicazioni per chi installa PICUS in un ambiente condiviso. Completano
l'[aggiornamento del database](aggiornamento-database.md).

## Primo account Banco

In `.env` configura la posta e `PICUS_APP_BASE_URL` con l’indirizzo pubblico
di PICUS. Imposta `PICUS_BANCO_INIZIALE_EMAIL` con l’indirizzo del Banco e
scegli **Esercizio** nel menu del [launcher](../../README.md#avvio-locale).
Se il database è privo di account Banco, PICUS crea un account in attesa di
attivazione e invia un link valido 72 ore. Apri quel link, scegli la password,
accedi e rimuovi `PICUS_BANCO_INIZIALE_EMAIL` da `.env`.

Se l’invio fallisce, correggi le impostazioni della posta, riavvia PICUS e
chiedi un nuovo link da `/attiva` usando lo stesso indirizzo. Un indirizzo
non valido o già assegnato a un altro ruolo ferma l’avvio. Lo stack demo usa
gli account di prova.

## Backup e ripristino

Il database PostgreSQL è l'unica copia di richieste, account, comunicazioni e
loro allegati, registro delle operazioni e monitoraggio. Il servizio di
Rendicontazione ha un database proprio, `rendicontazione`, nello stesso
PostgreSQL: i due si salvano e si ripristinano insieme. Lo storico del
servizio di stato (90 giorni di barre, incidenti e manutenzioni) sta invece nel
volume `storico-stato` del container `picus-stato`. Lo scenario
[QS-05A](../quality-scenarios/QS-05A-ripristino-da-backup.md) chiede di perdere al
massimo 24 ore di dati e di riprendere il servizio entro 8 ore.

**Backup.** Con lo stack avviato, dalla radice del repository e con lo stesso
`COMPOSE_FILE` usato per l'avvio:

```console
sh scripts/db/backup.sh /percorso/dei/backup
```

Sul VPS demo lo stack si comanda con `/opt/picus-demo/compose`, che lo script
usa al posto di `docker compose` se lo indica `PICUS_COMPOSE`:

```console
PICUS_COMPOSE=/opt/picus-demo/compose sh scripts/db/backup.sh /percorso/dei/backup
```

Lo script ricava il database attivo dalla configurazione effettiva di Compose:
`PICUS_HEALTH_DATABASE` di `picus-db`, che sul VPS demo è il database scelto al
rilascio (`PICUS_VPS_DB_NAME`), altrimenti `picus`. Si ferma se la
configurazione non si legge o se il container avviato usa un database diverso
(`picus` quando il container non ha la variabile). Esegue
`pg_dump --format=custom` dentro il container del database, quindi non legge
password, e controlla con `pg_restore --list` che il dump sia leggibile prima di
tenerlo. Ogni backup è una cartella `backup-AAAAMMGGThhmmssZ/` con il dump di
PICUS (`picus-DATABASE.dump`), quello della Rendicontazione se il cluster ne ha
il database (il nome viene da `RENDICONTAZIONE_DB_URL` di
`picus-rendicontazione`, altrimenti `rendicontazione`), lo storico di
`picus-stato` se è avviato e un `manifest` che elenca i database con nome del
file e impronta SHA-256 del dump, oppure dichiara assente quello della
Rendicontazione. La cartella si prepara accanto con il nome nascosto
`.in-corso-AAAAMMGGThhmmssZ`, creato prima del primo dump e solo se non esiste
già, e si pubblica con un solo rename sullo stesso file system: o compare
intera o non compare. Prima di crearla lo script riserva l'istante con il file
`.riserva-AAAAMMGGThhmmssZ`, creato in modo esclusivo dalla shell (noclobber) e
tolto solo all'uscita, dopo la pubblicazione: non basta `mkdir`, che con i
coreutils in Rust di Ubuntu 26.04 può riuscire per due processi insieme. Così
due backup lanciati nello stesso secondo non lavorano mai insieme: il secondo
si ferma prima di qualsiasi dump e chiede di riprovare. Se un `pg_dump` fallisce lo script esce con
errore e non pubblica nulla. Scrive solo nella sottocartella `picus/` della
cartella indicata,
che lascia com'è anche se è condivisa con altri servizi: `picus/` e i suoi file
sono leggibili solo dall'utente che esegue lo script, il lavoro in corso sta in
una cartella temporanea che sparisce anche se lo script si interrompe, e
`picus/` riceve un `.gitignore` che esclude tutto (`/backup/`, la cartella
predefinita, è comunque escluso dal repository). Cancella i backup di `picus/`
più vecchi di `PICUS_BACKUP_GIORNI` giorni (14 se non è impostata; 0 li
conserva tutti). Per ogni database equivale a:

```console
docker compose exec -T picus-db pg_dump --format=custom --username=picus --dbname=DATABASE > picus-DATABASE.dump
docker compose cp picus-stato:/var/lib/picus-stato storico-stato
```

Per rispettare le 24 ore pianificare il backup almeno una volta al giorno sul
server, con `cron` o un timer di systemd che esegue lo script dalla cartella
del repository. La cartella dei backup va copiata ogni giorno fuori dal server
(un altro host o uno spazio di archiviazione con accesso ristretto): i dump
contengono dati personali e vanno protetti come il database. Il backup va fatto
anche subito prima di ogni aggiornamento di PICUS, in particolare quelli con le
[migrazioni che eliminano dati](aggiornamento-database.md#migrazioni-che-eliminano-dati).

**Ripristino insieme dei due database.** Con webapp e servizio fermi,
`scripts/db/ripristina.sh` sostituisce entrambi i database con i dump dello
stesso backup, fatti a pochi secondi di distanza, ognuno in una sola transazione, e chiede di scrivere
`RIPRISTINA` prima di cambiare qualcosa. Prima di toccare il primo database
controlla la cartella `backup-AAAAMMGGThhmmssZ/`: il manifest deve esserci,
ogni dump elencato deve esistere con la stessa impronta ed essere leggibile da
`pg_restore --list`, e nella cartella non ci deve essere nient'altro, file
nascosti compresi. Se il manifest dichiara assente la Rendicontazione
ripristina solo PICUS. Rifiuta un backup ancora nella cartella nascosta
(in corso, o script interrotto prima della pubblicazione). Gli
oggetti del database della Rendicontazione restano del ruolo `rendicontazione`.

Con la Rendicontazione lo script svuota anche le sue code su RabbitMQ e la
replica degli account, che il servizio ricarica da PICUS dopo il riavvio.
Conviene lasciare avviato `picus-broker`: se una coda non si svuota, i database
restano ripristinati, ma lo script indica i comandi per svuotarla a mano ed
esce con 1. In quel caso non rilanciare il ripristino: avvia solo
`picus-broker`, esegui i comandi indicati e poi riavvia lo stack, altrimenti il
servizio riceverebbe eventi successivi al backup. Se RabbitMQ risponde che una
coda non esiste, non c'è nulla da svuotare. Lo stack si riavvia subito solo se
lo script esce con 0, come fa `&&` qui sotto.

```console
docker compose stop picus-webapp picus-rendicontazione
sh scripts/db/ripristina.sh AAAAMMGGThhmmssZ /percorso/dei/backup && docker compose up -d
```

I backup di prima della Rendicontazione sono dump sciolti
`picus-DATABASE-AAAAMMGGThhmmssZ.dump` in `picus/`, un formato che `backup.sh`
non scrive più. Lo script li ripristina solo se lo si chiede con
`--solo-picus`, e solo se per lo stesso istante non c'è nient'altro (una
cartella di backup, anche interrotta, un dump della Rendicontazione o un
manifest):

```console
sh scripts/db/ripristina.sh --solo-picus AAAAMMGGThhmmssZ /percorso/dei/backup
```

Su un database della Rendicontazione assente lo script si ferma: si crea con
`docker compose exec -T picus-db sh < scripts/db/crea-database-rendicontazione.sh`.

**Ripristino manuale.** Si ripristina su un database vuoto, con la webapp ferma.
`DATABASE` è il database attivo, quello che il backup stampa e mette nel nome
del dump dentro `backup-AAAAMMGGThhmmssZ/` (`picus` nello stack standard; sul VPS demo usare
`/opt/picus-demo/compose` al posto di `docker compose`):

```console
docker compose stop picus-webapp
docker compose exec -T picus-db dropdb --username=picus --force DATABASE
docker compose exec -T picus-db createdb --username=picus DATABASE
docker compose exec -T picus-db pg_restore --username=picus --dbname=DATABASE --no-owner --exit-on-error < backup-AAAAMMGGThhmmssZ/picus-DATABASE.dump
docker compose up -d
```

Se il database non si può ricreare, `pg_restore --clean --if-exists` sostituisce
gli oggetti del dump in quello esistente. Il dump porta con sé la tabella di
Flyway: all'avvio la webapp applica solo le migrazioni successive al backup.
Per lo storico del servizio di stato fermare `picus-stato`, ricopiare la
cartella con `docker compose cp backup-AAAAMMGGThhmmssZ/storico-stato/. picus-stato:/var/lib/picus-stato`
e riavviarlo.

**Prova di ripristino.** Almeno una volta al mese, e dopo ogni cambio della
procedura, ripristinare l'ultimo backup su una copia separata (un altro
progetto Compose, per esempio `docker compose -p picus-prova`) e seguire la
verifica di QS-05A: un referente OPT accede, apre una richiesta recuperata e ne
invia una nuova. Annotare la data del backup e il tempo impiegato.

## Password di PostgreSQL in esercizio

Per cambiare la password sul volume esistente, coordina l’aggiornamento anche
con gli altri client del database, inclusi i processi di backup. Arresta la
webapp e apri `psql` sul container del database:

```console
docker compose stop picus-webapp
docker compose exec picus-db psql -X -U picus -d picus
```

Al prompt esegui `\password picus`, digita due volte la nuova password ed esci
con `\q`. Aggiorna `PICUS_DB_PASSWORD` in `.env` e riavvia con
`docker compose up -d`. Usa gli apici singoli in `.env` se la password contiene
`$`, così Compose legge il valore letterale.

## Localizzazione delle sedi delle OPT

Mentre un'OPT scrive la via della sede nel Profilo, PICUS cerca gli
indirizzi con le [API pubbliche di Photon](https://photon.komoot.io/)
(`photon.komoot.io`), un servizio di ricerca su dati OpenStreetMap gestito da
komoot. La richiesta parte dal server, non dal browser, e contiene solo il
testo scritto, il comune dell'OPT e il riquadro della Campania. Non invia
altri dati dell'organizzazione né l'indirizzo IP di chi scrive. Il modulo
indica la fonte degli indirizzi. Va riportato anche nell'informativa sul
trattamento dei dati.

L'OPT sceglie un indirizzo dall'elenco: si salvano solo indirizzi suggeriti
nella stessa sessione, firmati dal server per 30 minuti, con le coordinate
trovate da Photon. Il salvataggio non interroga più il servizio esterno e un
testo libero non diventa mai una sede.

Photon chiede un uso ragionevole delle API pubbliche: chi esagera viene
rallentato. Il browser cerca solo dopo una pausa nella scrittura e da tre
caratteri in su. `GeocodificatorePhoton` distanzia le richieste di almeno
250 millisecondi per tutta l'applicazione; una ricerca che dovrebbe attendere
più di 2 secondi riceve subito l'errore di servizio non disponibile (503). Le
ultime 1.000 ricerche restano in una cache in memoria. Ogni OPT può chiedere
al massimo 100 ricerche ogni 5 minuti.
L'importazione CSV delle OPT non interroga Photon: se cambia il comune,
cancella la sede e l'OPT la indica di nuovo. In produzione impostare:

- `PICUS_LOCALIZZAZIONE_USER_AGENT` con nome e contatto dell'installazione;
- `PICUS_LOCALIZZAZIONE_URL` solo per usare un'istanza Photon propria.

## Referente delle OPT e conservazione dopo la revoca

Ogni OPT può indicare nome e cognome del proprio referente, la persona che il
Banco contatta (migrazione V57), e con la migrazione V70 anche il suo telefono
(gli orari di apertura della sede e l'email per gli avvisi, aggiunti dalla V70,
sono stati tolti con la V75 e la V76). Il telefono richiede nome e cognome. Il
Banco vede il nome nell'elenco Account e nella rubrica, e tutti i dati nella
scheda dell'account; gli altri moduli non li ricevono. Gli avvisi destinati
all'OPT arrivano sempre all'email di accesso. Va riportato anche
nell'informativa sul trattamento dei dati.

La revoca di un account ne registra la data (migrazione V58; gli account già
revocati prendono la data della migrazione). Per 5 anni l'account si può
riattivare con i dati di prima, fino alla scadenza esclusa (data di revoca
più il periodo, in UTC: una revoca del 29 febbraio scade il 28 febbraio).
Dopo, la riattivazione di un'OPT svuota sede, foto e referente, e l'account
segna per sempre come scaduti i dati legati a lui fino a quel momento
(colonna `dati_scaduti_fino_a`, che nessuna operazione azzera). Il periodo si
cambia con `picus.utenze.conservazione-dopo-revoca` (formato ISO 8601, per
esempio `P5Y`). La cancellazione automatica dei dati scaduti degli altri
moduli segue #42.

## Oscuramento dei dati personali nelle descrizioni

Quando una OPT invia una richiesta con una descrizione, PICUS sostituisce i
dati personali con segnaposto numerati prima di salvarla, finché il Banco non
disattiva l'oscuramento. Per esempio «Serve
a Mario Rossi, tel. 333 1234567» diventa «Serve a [Persona 1], tel.
[Telefono 1]». Lo stesso valore ripetuto riceve lo stesso segnaposto. Il
database, il dettaglio della richiesta e i log contengono solo la versione
con i segnaposto: il testo originale resta in memoria per la durata
dell'invio e non esiste un dizionario per ripristinarlo.

Il Banco attiva o disattiva l'oscuramento dall'impostazione «Privacy dei
dati» (`GET` e `PUT /api/richieste/privacy`). Un'installazione nuova, e una
aggiornata con la migrazione V51, parte con l'oscuramento attivo. Con
l'oscuramento disattivato PICUS salva le descrizioni come le scrive l'OPT e
non interroga il servizio; le richieste già salvate restano come sono. La
modifica vale per ogni descrizione non ancora salvata: se il Banco riattiva
l'oscuramento mentre un invio sta per salvarne una in chiaro, PICUS la oscura
prima di salvarla. Il log di `picus-webapp` riporta l'account che ha fatto la
modifica. Se due account Banco la cambiano insieme, il secondo riceve `409`
e rilegge l'impostazione.

L'impostazione mostra anche se il servizio risponde in quel momento
(`servizioDisponibile`). Con l'oscuramento attivo e il servizio non
disponibile l'OPT non può scrivere una descrizione: il modulo di invio
(`GET /api/richieste/modulo`, `descrizioneCompilabile: false`) mostra il campo
non compilabile per un disservizio, e la richiesta si può inviare senza
descrizione. PICUS chiede lo stato a `GET /health` del servizio, che risponde
`200` solo a modello caricato, e attende al più 2 secondi.

Sono sostituiti nomi e cognomi, vie, email, numeri di telefono, codici
fiscali, partite IVA, numeri di documento, IBAN, carte di pagamento con
scadenza e codice di sicurezza, e targhe. Restano leggibili date, orari, età,
importi, comuni, CAP, numeri civici e organizzazioni, perché descrivono il
bisogno senza identificare una persona.

Il riconoscimento usa il modello [RizzoPII](https://github.com/Rizzo-AI-Academy/rizzo-pii)
(`rizzoaiacademy/rizzo-pii-0.3B`, revisione `v1.5.0`) nel container
`picus-oscuramento`. PICUS affianca al modello i propri controlli sui formati
di codice fiscale, IBAN italiano, email e numero di telefono, che valgono
anche per i valori che il modello non riconosce. Il modello non ha un tipo per
scadenza e codice di sicurezza delle carte, che PICUS riconosce dal contesto:
3 o 4 cifre dopo CVV, CVC o «codice di sicurezza» diventano
«[Codice di sicurezza 1]»; mese e anno, come 12/30, dopo «scadenza», «valida
fino al» o «exp» in una descrizione che parla di una carta, o subito dopo il
numero della carta, diventano «[Scadenza carta 1]». Le date complete restano
leggibili. Il container:

- si costruisce con `oscuramento/Dockerfile` dal sorgente pubblicato, al commit
  fissato in `docker-compose.yml`; la build scarica il modello una sola volta,
  al commit di Hugging Face della revisione `v1.5.0` indicato in
  `MODEL_REVISION`, così un tag spostato a monte non cambia il modello;
- parte dall'immagine `python:3.11-slim` fissata per digest in
  `oscuramento/Dockerfile` e seguita da Dependabot come le altre immagini; la
  build aggiorna i pacchetti di Debian e installa i pacchetti Python alle
  versioni e con gli hash fissati in `oscuramento/requirements.txt` e
  `requirements-torch.txt`, che si rigenerano come spiega
  `requirements.in`. Il processo gira come utente non privilegiato `app` (uid 10001);
- non pubblica porte e sta solo sulla rete interna `oscuramento`, senza
  accesso a internet: la descrizione non lascia l'installazione;
- risponde senza dizionario di ripristino (`PII_MAPPING=0`), e PICUS non lo
  chiede.

Il servizio parte con il profilo Compose `oscuramento`, già attivo nel `.env`
copiato da `.env.example` (`COMPOSE_PROFILES=oscuramento`). La prima build
richiede qualche minuto e circa 3 GB per l'immagine; il container usa al più
2 CPU e 3 GB di memoria e serve circa un minuto e mezzo per caricare il
modello. Il launcher usa il profilo di `.env` anche se scegli Mailpit.
Se passi i profili direttamente a Docker Compose con `--profile`, includi
`--profile oscuramento`. `picus-webapp` non attende il servizio e si avvia
anche senza: finché il modello non è pronto vale quanto detto sopra per il
servizio non disponibile.

Il controllo di salute del container analizza una frase di prova ogni minuto,
così il modello resta in memoria. Su un server piccolo, dopo una pausa o una
build che occupa la memoria, il sistema toglie dalla cache le librerie e i
pesi del modello, e la prima analisi può richiedere 15 secondi invece di
pochi decimi. Il controllo fallisce se la risposta supera 20 secondi, così il
container risulta sano solo quando un invio arriva in tempo: se riduci
`PICUS_OSCURAMENTO_TIMEOUT`, tienila sopra 25 secondi. Ogni controllo compare
nel log di `picus-oscuramento` come una `POST /analyze`.

Con l'oscuramento attivo, se all'invio il servizio non risponde entro
`PICUS_OSCURAMENTO_TIMEOUT` (predefinito 30 secondi), è spento o risponde in
modo non valido, PICUS non crea la richiesta e risponde `503` con codice
`RICHIESTA_NON_REGISTRATA` e un messaggio che invita a riprovare, senza
citare il controllo. Il rifiuto
chiude la chiave di idempotenza: nessun tentativo con la stessa chiave,
nemmeno uno già in corso, può più creare la richiesta, quindi si riprova con
una chiave nuova. Se la chiave appartiene già a una richiesta registrata in un
tentativo precedente, il codice resta `SERVICE_UNAVAILABLE`. Il log di
`picus-webapp` riporta solo la causa del rifiuto («Testo non oscurato,
salvataggio rifiutato: …»), mai il testo. Le richieste senza descrizione non
interrogano il servizio.

Lo stesso oscuramento vale per il motivo con cui il Banco, la OPT titolare o
l'erogatore assegnato annullano una richiesta
(`POST /api/richieste/{id}/annullamento`): il motivo salvato, quello del
dettaglio e quello degli avvisi di annullamento hanno i segnaposto, e il
limite di 500 caratteri vale per il testo scritto. Un annullamento senza
motivo, o ripetuto su una richiesta già annullata, non interroga il servizio.
Se il servizio non risponde la richiesta non si annulla e PICUS risponde `503`
con codice `MOTIVO_NON_REGISTRABILE`; dove il motivo è facoltativo il dialog
propone di annullare senza. Con l'oscuramento disattivato il motivo si salva
come scritto, ma resta rifiutato (`400`) se contiene email, telefoni, codici
fiscali o IBAN. Se il Banco riattiva l'oscuramento mentre un annullamento sta
per salvarne il motivo in chiaro, PICUS lo oscura prima di salvarlo.

Allo stesso modo si oscurano le preferenze organizzative che il Banco o
l'erogatore assegnato scrivono in una proposta di appuntamento
(`POST /api/richieste/{id}/proposte`): le preferenze salvate e quelle della
pagina della richiesta hanno i segnaposto, e il limite di 500 caratteri vale
per il testo scritto (la colonna `preferenze` è `text` dalla V82). Accesso,
stato della trattativa e campi si controllano prima di interrogare il
servizio; una proposta senza preferenze non lo interroga. Se il servizio non
risponde la proposta non si registra e PICUS risponde `503` con codice
`PREFERENZE_NON_REGISTRABILI`; la pagina propone di inviarla senza
preferenze. Con l'oscuramento disattivato le preferenze si salvano come
scritte, ma restano rifiutate (`400`) se contengono email, telefoni, codici
fiscali o IBAN, e una riattivazione durante l'invio le fa oscurare.

Due descrizioni diverse possono dare lo stesso testo oscurato. Per riconoscere
il ritento dello stesso invio PICUS salva, accanto alla richiesta, un'impronta
della descrizione originale: un HMAC-SHA256 di OPT, chiave di idempotenza e
testo, con la chiave `PICUS_OSCURAMENTO_CHIAVE_IMPRONTE` (almeno 32 caratteri,
per esempio da `openssl rand -base64 32`). La salva anche con l'oscuramento
disattivato, così il ritento resta riconosciuto se nel frattempo il Banco
cambia l'impostazione. Le richieste salvate prima della V50 non hanno
impronta: il loro ritento si confronta con la descrizione scritta dall'OPT,
non con quella oscurata. La chiave sta nel `.env`, non nel database: dalle
impronte salvate non si risale al testo. Senza chiave PICUS ne
genera una casuale a ogni avvio e lo segnala nel log; il ritento di un invio
fatto prima del riavvio risulta allora in conflitto (`409`).

Fuori da Docker Compose, senza `PICUS_OSCURAMENTO_URL`, il servizio risulta
non disponibile e l'avvio lo segnala nel log. Solo per lo sviluppo e i test,
`PICUS_OSCURAMENTO_SOLO_FORMATI=true` lascia i soli controlli sui formati,
senza il modello: non è una configurazione per l'esercizio.

Codice e pesi del modello sono rilasciati con licenza MIT. L'immagine
contiene anche PyMuPDF (AGPL-3.0), installato senza modifiche dal pacchetto
pubblicato. PICUS non distribuisce l'immagine: si costruisce sul server che
la esegue.

## Link di attivazione e di recupero della password

Tutte le email di PICUS hanno la stessa impaginazione (`ModelloEmailLink`):
una versione HTML con il logo allegato (`email/picus-logo.png`, Content-ID
`picus-logo`) e regole per il telefono e il tema scuro, e una versione in testo
semplice con le stesse frasi. L'email di attivazione scrive la durata del link
presa da `picus.utenze.attivazione.validita` (72 ore se non è impostata).

I link inviati per email portano il token nel frammento dell'URL
(`/attiva#token=...` e `/recupera#token=...`). Il browser non invia il
frammento al server: il token non compare nei log di accesso del reverse proxy
né nell'header `Referer`. La pagina legge il token, lo toglie dalla barra degli
indirizzi e lo verifica con `POST /api/auth/attiva/verifica` o
`POST /api/auth/recupera/verifica`. Le richieste `GET /attiva` e
`GET /recupera` non ricevono mai il token. Il link di attivazione vale 72 ore,
quello di recupero 15 minuti; entrambi sono monouso. Se la verifica non
riesce per un errore di rete, del server o per il limite di richieste, la
pagina tiene il token solo in memoria e offre "Riprova la verifica": non lo
salva nel browser e non lo rimette nell'indirizzo. Lo scarta quando il server
risponde che il link non è valido.

Con un link di attivazione valido la verifica risponde anche con l'email
dell'account (`{"valido": true, "email": ...}`), che la pagina mostra in sola
lettura sopra la scelta della password: chi ha il link ha ricevuto l'email a
quell'indirizzo. Un link scaduto, già usato o inventato risponde solo
`{"valido": false}`, senza dati dell'account.

## Avvisi dopo un cambio delle credenziali

Quando a un account si aggiunge o si toglie una passkey, quando la password
viene reimpostata con il link di recupero e quando il Banco cambia l'email di
accesso di un account già attivato, il titolare riceve un'email di avviso; per
il cambio di email va al vecchio indirizzo. L'avviso parte dopo il commit e
non porta token né azioni da confermare: il pulsante apre solo la pagina di
accesso. Se l'invio fallisce l'operazione resta valida e il log registra solo
il tipo di avviso e la causa, senza indirizzo.

## Avvisi email delle comunicazioni

Ogni comunicazione del Banco accoda un avviso email per destinatario. La
spedizione parte al commit dell'invio, su un thread a parte; un controllo ogni
60 secondi (`picus.comunicazioni.avvisi-email.intervallo`) riprende i nuovi
tentativi e quanto è rimasto in coda dopo un riavvio. Lo stesso vale per gli
inviti delle OPT importate da CSV
(`picus.utenze.importazione.intervallo-consegna-inviti`).

L'email dice solo se è una comunicazione o un promemoria, quando il Banco l'ha
inviata (ora di Roma) e porta il link `/comunicazioni/{id}`, che chiede
l'accesso e si apre solo a mittente e destinatari: niente nome, titolo, testo,
allegati o token. Dopo l'accesso, con la password o con una passkey, si apre
proprio quella pagina. Il «Promemoria a chi non ha letto» rimette in coda l'avviso
di chi non ha confermato la lettura con il motivo `SOLLECITO` (colonna `motivo`
di `comunicazioni_avvisi_email`): l'email ha un oggetto diverso, con il giorno
dell'invio. Un errore del server di posta si riprova fino a 5 volte con attesa
crescente; poi il Banco vede l'avviso non riuscito e può ripeterlo, con lo
stesso motivo. Senza `spring.mail.host`, e sempre con i profili `dev` e
`test`, la spedizione è simulata. I log riportano solo gli identificativi, mai
gli indirizzi.

## Limiti di frequenza

I limitatori tengono lo stato in memoria, adatto a una sola istanza.

| Richiesta | Chiave | Soglia | Proprietà |
| --- | --- | --- | --- |
| Login | email digitata e indirizzo IP | 5 tentativi falliti in 5 minuti, poi 1 al minuto | - |
| Login, da tutte le origini | email digitata | oltre 50 tentativi falliti in un'ora, attesa da 1 a 30 secondi che raddoppia a ogni tentativo | - |
| Login, recupero e attivazione, in tutto | indirizzo IP | 60 ogni 5 minuti | `picus.utenze.ingressi.max-richieste` |
| Richiesta del link di recupero | email digitata | 3 ogni 5 minuti | - |
| Verifica del link di recupero e scelta della nuova password | indirizzo IP | 30 ogni 5 minuti | `picus.utenze.recupero.link.max-richieste` |
| Richiesta di un nuovo link di attivazione | email digitata | 3 ogni 5 minuti | `picus.utenze.attivazione.reinvio.max-richieste` |
| Sblocco delle impostazioni del Banco, con la password delle impostazioni o con una passkey | account | 5 tentativi falliti in 5 minuti, poi 1 al minuto | - |
| Verifica del link di attivazione | indirizzo IP | 30 ogni 5 minuti | `picus.utenze.attivazione.link.max-richieste` |
| Caricamento della foto dell'OPT | account | 10 ogni 5 minuti | `picus.utenze.foto.max-richieste` |
| Ricerca degli indirizzi della sede dell'OPT | account | 100 ogni 5 minuti | `picus.utenze.indirizzi.max-richieste` |

Il limite per IP usa l'indirizzo del client visto dall'applicazione.

Il limite del login conta in modo esatto i tentativi sulle email che
appartengono a un account, in qualsiasi stato: un contatore con tentativi
nella finestra non si dimentica mai, anche sotto un'ondata di indirizzi
inventati. Le email senza account occupano al massimo 10.000 contatori: a
memoria piena si dimenticano prima quelli scaduti, poi il meno recente, e
un'email nuova è sempre ammessa, così nessuna ondata blocca il login di
tutti. Messaggio e tempi di risposta sono gli stessi per ogni email. Solo
sotto un'ondata di indirizzi inventati il contatore di un'email senza
account può ripartire da zero prima della fine della finestra.

## Reverse proxy

Dietro un reverse proxy impostare `PICUS_FORWARD_HEADERS=native`; con Docker
Compose è già il valore predefinito, perché il compose pubblica la porta solo
su 127.0.0.1 e le richieste arrivano dal proxy locale. Tomcat
ricava l'indirizzo del client da `X-Forwarded-For` e il protocollo da
`X-Forwarded-Proto`: così i limiti per IP distinguono i client e, con HTTPS
sul proxy, l'applicazione invia l'header HSTS. Senza questa impostazione
tutte le richieste risultano dall'indirizzo del proxy e un solo client può
esaurire il limite per tutti.

Tomcat accetta quegli header solo dai proxy fidati, indicati dall'espressione
regolare `server.tomcat.remoteip.internal-proxies` (variabile
`SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES`). Il valore predefinito comprende il
loopback e le reti private, quindi anche la rete di Docker. Se l'applicazione
è raggiungibile da altri host di una rete privata, restringere l'espressione
all'indirizzo del proxy. Il proxy deve sovrascrivere `X-Forwarded-For` o
aggiungere in coda l'indirizzo del client. Senza proxy il valore resta `none`
e un client non può dichiarare un indirizzo diverso dal proprio.

L'applicazione limita il corpo di ogni richiesta che non sia un modulo HTML o
un caricamento multipart, prima di leggerlo come JSON: 16 KB per accesso e link
(`/login`, `/api/auth/`), 32 KB per le passkey (`/api/auth/passkey/`,
`/api/utenze/passkey/` e `/api/impostazioni/sblocco/passkey/`), 256 KB per
tutte le altre richieste. Oltre il limite risponde 413 con il corpo JSON comune
degli errori. Il parser JSON ha comunque limiti propri (8 MB per documento).
Il limite del proxy deve essere almeno 256 KB, così ogni corpo valido arriva
all'applicazione: con nginx, per esempio, il valore predefinito di
`client_max_body_size` (1 MB) basta per queste richieste. Se il proxy ha un
limite più basso e rifiuta per primo, il client riceve comunque 413, ma con un
corpo scelto dal proxy (con nginx una pagina HTML): il client deve basarsi solo
sul codice di stato e mostrare lo stesso messaggio nei due casi.

Una richiesta che arriva a pezzi tiene occupato un thread di Tomcat finché il
corpo non è completo. Conviene che il proxy riceva prima tutto il corpo e
chiuda presto le connessioni ferme: con nginx `proxy_request_buffering on`
(predefinito) e un `client_body_timeout` breve, per esempio 10 secondi; con
Caddy, che di norma inoltra il corpo mentre arriva, `request_buffers` nella
direttiva `reverse_proxy` e `read_body_idle` (predefinito 1 minuto) tra i
`timeouts` del server.

## Aggiornamenti automatici

`GET /api/eventi` apre il flusso SSE degli aggiornamenti
([ADR-011](../adr/ADR-011-aggiornamenti-sse.md)). Il flusso comincia con il
commento `:flusso aperto`, che il browser ignora: con lui partono subito le
intestazioni, dal thread della richiesta. Gli eventi sono:

- `pronto`, appena il flusso è aperto: il browser rilegge quello che mostra;
- `richieste`, `contatti`, `notifiche` e `comunicazioni`, con il dato
  `{"id":"…"}` quando la modifica riguarda una sola risorsa e `{}` quando ne
  riguarda più d’una;
- `utenze` (account, profili e passkey), `catalogo` (misure e offerte delle
  OPT), `monitoraggio` (schede inviate e rettifiche aperte o chiuse),
  `impostazioni` (impostazioni del Banco) e `registro` (registro delle
  operazioni, solo al Banco), con lo stesso dato;
- `battito`, ogni 25 secondi, solo per tenere aperta la connessione;
- `sostituito`, con id `sostituito`, quando un flusso più recente della stessa
  sessione o dello stesso account supera il limite e prende il posto di questo.
  Il flusso poi si chiude e la scheda non lo riapre; una riconnessione con
  `Last-Event-ID: sostituito` riceve 204.

Il proxy deve passare gli eventi appena arrivano. Verificato con Caddy 2.8.4 e
2.11.9 e con nginx 1.30 nelle configurazioni predefinite: un segnale arriva al
browser in meno di 50 ms dall’invio del comando.

- Con Caddy `reverse_proxy` invia subito le risposte `text/event-stream`, anche
  dietro `encode`. Dalla 2.11 però `encode` comprime il flusso evento per
  evento, cosa inutile per messaggi di pochi byte: conviene lasciare
  `/api/eventi` fuori da `encode`.

  ```caddyfile
  @eventi path /api/eventi
  handle @eventi {
      reverse_proxy 127.0.0.1:8080
  }
  handle {
      encode
      reverse_proxy 127.0.0.1:8080
  }
  ```

- Con nginx l’applicazione invia `X-Accel-Buffering: no`, che disattiva il
  buffer della risposta anche con `proxy_buffering on`. `proxy_read_timeout`
  (60 secondi di predefinito) deve restare sopra l’intervallo del battito e
  `gzip_types` non deve comprendere `text/event-stream`.
- Servire PICUS in HTTP/2: in HTTP/1.1 il browser apre al massimo sei
  connessioni per sito, e ogni scheda visibile ne tiene una per il flusso.

Anche la compressione di Tomcat (`server.compression.mime-types`) deve
escludere `text/event-stream`.

Il flusso e le letture con l’header `X-Lettura-Automatica` non rinnovano
l’inattività: la sessione scade dopo 30 minuti senza azioni dell’utente anche
con la scheda aperta, e il battito successivo chiude i suoi flussi. I flussi
si chiudono anche all’uscita, alla revoca, al cambio della password e alla
rimozione di una passkey.

| Proprietà | Valore | Significato |
| --- | --- | --- |
| `picus.aggiornamenti.durata-flusso` | `PT30M` | Durata di un flusso, poi il browser si ricollega |
| `picus.aggiornamenti.battito` | `PT25S` | Intervallo del battito e del controllo delle sessioni scadute |
| `picus.aggiornamenti.massimo-per-sessione` | `5` | Flussi per sessione: oltre, il più vecchio riceve `sostituito` |
| `picus.aggiornamenti.massimo-per-account` | `10` | Flussi per account: oltre, il più vecchio riceve `sostituito` |
| `picus.aggiornamenti.massimo-connessioni` | `1000` | Flussi nel processo: oltre, 503 con `Retry-After: 30` |

## Sessioni dopo il cambio della password

Ogni cambio di password incrementa la versione delle credenziali
dell'account (migrazione V34). Una sessione aperta prima del cambio viene
chiusa alla richiesta successiva, come dopo una revoca. La versione aumenta
anche quando si rimuove una passkey: le altre sessioni dell'account si chiudono,
comprese quelle aperte con la passkey tolta, e resta aperta solo quella di chi
l'ha rimossa, purché le sue credenziali siano ancora le ultime: altrimenti la
rimozione non avviene e risponde 401. Il cambio della password da una sessione
aperta, invece, non elimina le passkey (regola confermata dal PO).

## Resta connesso sul dispositivo

Ogni accesso riuscito, con password o con passkey, tiene connesso il
dispositivo senza un'opzione da scegliere
(#532, [ADR-013](../adr/ADR-013-resta-connesso-sul-dispositivo.md)): il cookie
`PICUS_RESTA_CONNESSO` riapre la sua area senza ripetere l'accesso, fino a
30 giorni dall'ultimo utilizzo (`PICUS_UTENZE_RESTA_CONNESSO_DURATA`, formato
ISO-8601, per esempio `P30D`). Il cookie è `Secure` come quello della sessione
(`PICUS_COOKIE_SECURE`): in esercizio PICUS va servito in HTTPS, anche dietro
il proxy. Nel database (tabella `utenze_accessi_persistenti`, migrazione V80)
c'è una riga per dispositivo con la sola impronta del segreto; le righe
scadute si eliminano una volta al giorno. L'uscita dimentica il dispositivo
e chiude tutte le sessioni aperte da lui, anche nelle altre schede,
la revoca dell'utenza tutti quelli dell'account; un cambio o recupero della
password, la riattivazione o la rimozione di una passkey da un altro
dispositivo li rendono inutilizzabili. Per disconnettere tutti i dispositivi
di un account basta quindi reimpostarne la password.

## Impostazioni del Banco protette

Le impostazioni del Banco (rettifiche, privacy dei dati, registro delle
operazioni e passkey del Banco) si aprono solo dopo una conferma con la
password delle impostazioni, `PICUS_IMPOSTAZIONI_PASSWORD`, obbligatoria in
esercizio. La password non sta nel codice né nel database: all'avvio se ne
tiene solo l'impronta BCrypt. Deve avere almeno 12 caratteri e al più 72 byte
in UTF-8, il limite di BCrypt (una lettera accentata vale 2 byte); una
password fatta solo di spazi, troppo corta o troppo lunga ferma l'avvio.

Senza la variabile, o con la variabile vuota, PICUS non si avvia e il log
spiega cosa impostare. Solo per sviluppo e demo si può spegnere la protezione
in modo esplicito con `PICUS_IMPOSTAZIONI_PROTEZIONE=spenta`: i profili `demo`
e `mailpit` lo fanno già quando la password manca, e l'avvio lo segnala nel
log. Ogni altro valore diverso da `attiva` o `spenta` ferma l'avvio. Con la
password impostata la protezione è sempre attiva.

Ogni modulo dichiara quali dei propri percorsi sono impostazioni del Banco,
nelle sue regole HTTP: un percorso aggiunto lì risponde con il codice
`IMPOSTAZIONI_BLOCCATE` finché le impostazioni non sono sbloccate.

Al posto della password delle impostazioni il Banco può confermare con una
passkey del proprio account, con verifica dell'utente (impronta, volto o PIN
del dispositivo): il dispositivo propone solo le passkey di quell'account e
il server rifiuta le altre. Password e passkey sbagliate contano nello stesso
limite di tentativi. Le passkey del Banco (elenco, aggiunta e rimozione) fanno
parte delle impostazioni protette: la prima si aggiunge dopo uno sblocco con la
password. Per OPT e operatori non cambia nulla.

Lo sblocco vale per una sola apertura delle impostazioni, nella sessione e per
l'account che l'ha fatto. Ogni sblocco riuscito crea una chiave casuale di 32
byte: la pagina la tiene solo in memoria e la manda con ogni richiesta alle
impostazioni nell'intestazione `X-Sblocco-Impostazioni`, che il proxy deve
lasciar passare (nginx lo fa per impostazione). La sessione conserva solo
l'impronta SHA-256 della chiave e cambia identificativo, come all'accesso.
Uscendo dalle impostazioni, o dalla pagina, la pagina dimentica la chiave e
chiede al server di annullarla: al ritorno, dopo un ricaricamento o da un'altra
scheda serve una nuova conferma. Un nuovo sblocco sostituisce la chiave
precedente, quindi aprire le impostazioni in un'altra scheda richiude la prima.
Senza la chiave giusta le API delle impostazioni rispondono 403 con il codice
`IMPOSTAZIONI_BLOCCATE`: la pagina torna alla conferma e conserva le modifiche
non salvate; con la sessione terminata propone di accedere di nuovo. Il modulo
di sblocco resta disattivato finché lo script della pagina non è pronto, così
la password non parte mai senza JavaScript.

## Passkey

L'accesso con passkey (WebAuthn, migrazione V56) richiede HTTPS e
`PICUS_APP_BASE_URL` con il dominio pubblico: identificativo (`rp-id`) e origine
derivano da quell'indirizzo e si possono forzare con
`picus.utenze.passkey.rp-id` e `picus.utenze.passkey.origin`. All'avvio si
controlla l'origine effettiva (derivata o forzata): HTTPS obbligatorio, HTTP
solo su localhost, solo schema, host e porta, senza percorso. L'identificativo
deve essere proprio l'host dell'origine: un dominio superiore non è ammesso,
perché senza la lista dei suffissi pubblici non si distingue un dominio
registrabile da un suffisso come `gov.it`. Cambiare il dominio invalida tutte
le passkey già registrate; in locale vale `http://localhost`.

Nel database restano solo identificativo e chiave pubblica della credenziale,
contatore delle firme, nome scelto, date e un identificativo casuale per account
(user handle, senza dati personali), più i flag di backup della credenziale (BE
e BS, vuoti per quelle registrate prima che si conservassero). Chiavi private,
dati biometrici e risposte complete del dispositivo non vengono salvati né
registrati nei log: i log riportano solo il tipo dell'errore.

Le sfide temporanee stanno nella sessione HTTP, quindi l'architettura vale per
una sola istanza, come i limitatori. Con più istanze serve una sessione
condivisa. Parametri: `picus.utenze.passkey.durata-sfida` (5 minuti),
`massimo-per-account` (10) e `max-conferme` (10 password di conferma errate
ogni 5 minuti per account: gli altri esiti, riusciti o no, non contano); le
richieste di accesso rientrano nel limite per indirizzo
IP. Il corpo delle richieste passkey è limitato a 32 KB (413 oltre il limite).
Le cerimonie partite da un frame di altra origine sono rifiutate. Ogni passkey
nuova ha un nome obbligatorio, che il titolare può cambiare in seguito senza
password (`PUT /api/utenze/passkey/{id}/etichetta`); aggiungerla o eliminarla
richiede ancora la password. Le passkey di
un account si eliminano alla revoca e al recupero della password; il cambio della
password da una sessione aperta non le elimina (regole confermate dal PO).

## App desktop e mobile

Le app di [app/](../../app/README.md) caricano questo sito: non hanno dati propri e seguono
le stesse regole di accesso. Per collegare l'app Android al sito, così che
possa usare le passkey, imposta `PICUS_APP_ANDROID_IMPRONTE` con l'impronta
SHA-256 del certificato che firma l'APK (più impronte separate da virgole; il
pacchetto è `it.unina.picus.app`, modificabile con
`PICUS_APP_ANDROID_PACCHETTO`). PICUS pubblica allora
`/.well-known/assetlinks.json` e accetta le passkey con l'origine
`android:apk-key-hash:...` dell'app, sempre con lo stesso `rp-id` del sito.
Senza la variabile il file è una lista vuota. Il file deve essere raggiungibile
senza accesso né redirect: se davanti a PICUS c'è un proxy con un login, quel
percorso va lasciato passare. Installazione, rilascio e chiave di firma sono in
[App desktop e mobile](app-desktop-e-mobile.md).

## Registro delle operazioni

PICUS annota ogni comando che cambia dati o accessi: login con password o con
passkey e uscita, registrazione e rimozione delle passkey, recupero della
password e attivazione, utenze, richieste, comunicazioni, catalogo,
monitoraggio e impostazioni. Ogni voce riporta codice
dell'operazione, esito, data e ora, account e ruolo, indirizzo IP del client e,
dove serve, l'identificativo della risorsa coinvolta (migrazione V55). Le normali consultazioni dalle pagine di PICUS restano fuori dal registro.

Ogni chiamata a uno [strumento MCP](../adr/ADR-022-assistenti-ai-mcp.md) lascia
invece una voce, anche quando l’assistente si limita a leggere dati.
PICUS annota lo strumento e l’esito, senza salvare argomenti o risultati
nel registro. La voce resta anche se manca il permesso (Negata) o se lo
strumento non esiste o non è del ruolo: in quel caso non riporta il nome
ricevuto. Le chiamate fermate dal limite di frequenza o perché il Banco ha
spento gli assistenti del ruolo non si annotano. Il registro traccia anche i
collegamenti, le conferme, gli annullamenti e gli scollegamenti disposti dal
Banco.

Fuori dal registro, PICUS elimina ogni giorno le azioni preparate dagli
assistenti da più di 30 giorni, i collegamenti revocati o scaduti da più di
30 giorni e i tentativi di collegamento che il Banco ha deciso da più di 30
giorni. I collegamenti aperti e i tentativi ancora da decidere restano.

Il registro non contiene mai dati degli assistiti, descrizioni, testi,
password, token, link monouso né l'email digitata in un login non riuscito:
in quel caso la voce resta senza account. L'indirizzo IP si conserva solo se
ha la forma di un indirizzo; la risorsa solo se è un identificativo valido per
il tipo dichiarato dal comando (UUID, numero o codice di tracciato), altrimenti
la voce resta senza risorsa. L'indirizzo è quello visto da
Tomcat, quindi quello indicato dal proxy fidato con
`PICUS_FORWARD_HEADERS=native` (vedi [Reverse proxy](#reverse-proxy)). Le
richieste fermate dal limite per IP e i comandi tentati senza sessione non si
annotano, tranne quelli pubblici di recupero e attivazione, che hanno già un
limite per IP.

Gli esiti sono Riuscita, Negata (401, 403, 429 e login non riusciti), Dati non
validi, In conflitto (409, 412) ed Errore (5xx). Un errore nella scrittura
della voce non cambia l'esito del comando e resta solo nel log del server.

Solo il Banco legge il registro, nella sezione «Registro delle operazioni»
delle impostazioni, protetta come le altre dallo sblocco. Le voci si
mostrano dalla più recente, 20 per pagina, con filtri per periodo, gruppo,
operazione, esito, ruolo e account. Nessuno può modificarle: un trigger del
database respinge ogni aggiornamento.

Le voci si conservano per 6 mesi, poi un lavoro giornaliero le elimina a lotti
da 5.000. Il periodo si cambia con `PICUS_REGISTRO_CONSERVAZIONE_MESI`, da 1 a
120 mesi; un valore fuori intervallo ferma l'avvio.
