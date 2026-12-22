# Demo PICUS su VPS

La demo è raggiungibile su `https://demo.picus.strawberrypenguin.it`. Caddy gestisce HTTPS e verifica gli inviti prima di inoltrare le richieste a Spring Boot su `127.0.0.1:8080`. PostgreSQL e Postfix usano reti Docker private. I dati della demo sono sintetici.

## Configurare il DNS in Cloudflare

1. Accedi a Cloudflare e apri la zona `strawberrypenguin.it`. In **DNS → Records**, premi **Add record**. Se esiste già un record per `demo.picus.strawberrypenguin.it`, controlla dove punta prima di sostituirlo.
2. Imposta il tipo **A** e usa i seguenti valori.

   | Campo | Valore |
   | --- | --- |
   | **Name** | `demo.picus` |
   | **IPv4 address** | L'IPv4 pubblico del VPS indicato nel pannello del provider |
   | **Proxy status** | **DNS only** (nuvola grigia) |
   | **TTL** | **Auto** |

3. Salva e verifica che il nome risultante sia `demo.picus.strawberrypenguin.it`. Se trovi un record `AAAA` per quel nome, mantienilo solo se l'IPv6 pubblico del VPS è effettivamente raggiungibile su `80` e `443`.

Caddy ottiene e rinnova il certificato quando il nome risolve verso il VPS e le porte TCP `80` e `443` sono raggiungibili anche attraverso il firewall del provider. [Gestione dei record Cloudflare](https://developers.cloudflare.com/dns/manage-dns-records/how-to/create-dns-records/) · [HTTPS automatico di Caddy](https://caddyserver.com/docs/automatic-https)

## Verificare la pubblicazione

Da PowerShell, esegui questi controlli dopo la propagazione DNS.

```powershell
Resolve-DnsName -Name demo.picus.strawberrypenguin.it -Type A -Server 1.1.1.1
curl.exe -I http://demo.picus.strawberrypenguin.it/login
curl.exe -I -H "Accept: text/html" https://demo.picus.strawberrypenguin.it/login
curl.exe -I https://demo.picus.strawberrypenguin.it/invito
```

- La query DNS restituisce l'IPv4 del VPS. HTTP risponde `308` verso lo stesso percorso in HTTPS.
- HTTPS presenta un certificato valido e `/login` risponde `303` verso `/invito` per una navigazione senza sessione. `/invito` risponde `200`.
- Apri un link diretto in una finestra privata. Devi vedere **Profili dimostrativi**. Scegli **Banco di coordinamento** e premi **Accedi**. Dopo la revoca, una nuova navigazione sullo stesso browser deve rimandare a `/invito`.

Se DNS è corretto ma il certificato è ancora in attesa, controlla sul VPS `rc-service caddy status` e `tail -n 50 /var/log/caddy/caddy.log`. Dopo aver corretto la causa puoi riavviare il servizio con `rc-service caddy restart`.

### Proxy Cloudflare facoltativo

Prima di attivare la nuvola arancione, verifica che Cloudflare abbia un certificato edge attivo per il nome esatto. Se la zona completa è `strawberrypenguin.it`, Universal SSL copre il primo livello e il nome della demo richiede copertura aggiuntiva. Con il proxy attivo, usa **Full (strict)** per verificare il certificato di Caddy all'origine. Verifica gli effetti sugli altri sottodomini prima di cambiare un'impostazione a livello di zona. Ripeti i controlli HTTPS e di login dopo il cambio. [Copertura Universal SSL](https://developers.cloudflare.com/ssl/edge-certificates/universal-ssl/limitations/) · [Modalità Full (strict)](https://developers.cloudflare.com/ssl/origin-configuration/ssl-modes/full-strict/)

Prima di usare il proxy Cloudflare, configura in Caddy gli indirizzi Cloudflare come proxy fidati e la sorgente dell'IP del visitatore. Il limite per IP usa l'indirizzo calcolato da Caddy. Con **DNS only** è l'indirizzo della connessione al VPS. [Proxy fidati in Caddy](https://caddyserver.com/docs/caddyfile/options#trusted-proxies)

## Gestire la demo sul VPS

Il progetto Compose è `picus-demo`. Il wrapper sul server seleziona i file di configurazione e il file ambiente corretti.

```sh
rc-service picus-demo-firewall status
rc-service docker status
rc-service caddy status
rc-service picus-demo-invites status
/opt/picus-demo/compose ps
/opt/picus-demo/compose logs --tail=50 picus-webapp
curl -fsS -o /dev/null http://127.0.0.1:8080/login
```

### Generare e revocare gli inviti

Esegui i comandi via SSH sul VPS. Sostituisci `ID_INVITO` con l'identificativo restituito da `crea` o `elenca`.

#### Link diretto per la valutazione

```sh
picus-inviti crea --diretto --etichetta "valutazione" --ore 720
picus-inviti elenca
picus-inviti revoca ID_INVITO
```

Invia il link completo in privato. Chi lo possiede può usare i profili della demo, compreso il Banco con le sue funzioni di modifica. Il link è riutilizzabile per 30 giorni dalla creazione in questo esempio. Non richiede registrazione, password personale o codice email. Se il programma di posta tronca il link, incollalo per intero in **Link o codice d’invito**. Seleziona un profilo e premi **Accedi**. I campi si compilano da soli.

Il gateway rimuove il frammento dall’indirizzo, valida il codice via POST ed emette un cookie per il browser. Conserva le ultime 12 sessioni di ciascun link. Riaprirlo non sposta la scadenza. La revoca blocca il link e tutte le sue sessioni al controllo successivo. Con `--json` usa `url`, `id` e `scadenza`. Non pubblicare l’URL nei log o nel repository.

#### Inviti con verifica email

```sh
picus-inviti crea --etichetta "revisore-01" --ore 36
picus-inviti elenca
picus-inviti revoca ID_INVITO
```

Per generare gli inviti tramite uno script, aggiungi `--json` a `crea` e leggi i campi `id`, `durata_ore`, `attiva_entro`, `codice` e `url`. Alla creazione `scadenza` è `null`. `--ore` accetta un numero intero positivo e il valore predefinito è 24. Condividi privatamente il link o il codice. `elenca` mostra identificativo, etichetta, stato e il termine di attivazione o la scadenza dell'accesso, in UTC.

Il visitatore conferma l’invito entro 48 ore, sceglie email e password e inserisce il codice a sei cifre ricevuto via email. Alla verifica dell’email decorrono le ore impostate con `--ore`. Per gli accessi successivi seleziona **Ho già un account** e usa email e password fino alla scadenza dell’invito. Gli inviti e le sessioni precedenti conservano la loro scadenza. `revoca` chiude le sessioni dell’invito.

La password segue la regola di PICUS. Deve contenere almeno 12 caratteri e occupare al massimo 72 byte UTF-8. Il servizio la salva con BCrypt, costo 12. Il codice email vale 10 minuti e consente al massimo cinque tentativi. Un altro codice può essere richiesto dopo un minuto. Il gateway limita le richieste e l’invio ripetuto allo stesso indirizzo.

Dopo la verifica, seleziona uno dei **Profili dimostrativi** per compilare le credenziali di prova e premi **Accedi**.

Il gateway ascolta su `127.0.0.1:8787` e usa SQLite per gli account demo e gli hash di token, codici e sessioni. Per collaudare un OTP usa un indirizzo `@picus.test` e leggi il messaggio nella Maildir locale come descritto sotto. I sorgenti del servizio e le regole Caddy si trovano in [scripts/demo/invites](../../scripts/demo/invites/).


### Collaudare le e-mail di attivazione

Accedi come Banco e registra una OPT con un indirizzo fittizio `@picus.test`. Postfix consegna il messaggio alla casella locale sul VPS. Elenca i messaggi via SSH e sostituisci `PERCORSO_MESSAGGIO` con il percorso restituito.

```sh
/opt/picus-demo/compose exec -T picus-smtp find /var/lib/picus-capture/Maildir/new -type f
/opt/picus-demo/compose exec -T picus-smtp cat PERCORSO_MESSAGGIO | python3 -c 'from email import policy; from email.parser import BytesParser; import sys; print(BytesParser(policy=policy.default).parse(sys.stdin.buffer).get_body(preferencelist=("plain",)).get_content())'
/opt/picus-demo/compose logs --tail=50 picus-smtp
/opt/picus-demo/compose exec -T picus-smtp postqueue -p
```

Apri il link di attivazione in un browser con un invito alla demo già riscattato. Il link determina l'attivazione dell'account PICUS e il relativo accesso alla demo continua a essere gestito dalla pagina di invito.

### Attivare il recapito esterno

Postfix usa `noreply@mail.picus.strawberrypenguin.it`. Nella zona Cloudflare `strawberrypenguin.it` aggiungi questi record. I nomi nella tabella sono relativi alla zona.

| Tipo | Nome | Valore |
| --- | --- | --- |
| A | `mail.picus` | IPv4 pubblico del VPS, **DNS only** |
| TXT | `mail.picus` | `v=spf1 ip4:IPV4_DEL_VPS -all` |
| TXT | `demo2026._domainkey.mail.picus` | Riga pubblica restituita dal comando DKIM qui sotto |
| TXT | `_dmarc.mail.picus` | `v=DMARC1; p=none` |

```sh
cat /opt/picus-demo/mail/dkim-public.txt
```

Nel pannello del provider VPS imposta anche il PTR dell'IPv4 a `mail.picus.strawberrypenguin.it`, dopo aver pubblicato il record A. Per questo servizio di solo invio bastano i record elencati. Per collaudare il recapito esterno delle email di attivazione inviate dall’app PICUS, inserisci in `/opt/picus-demo/mail/destinatari.txt` un indirizzo esterno di collaudo autorizzato per riga e riavvia il solo SMTP. [Record e-mail Cloudflare](https://developers.cloudflare.com/dns/manage-dns-records/how-to/email-records/) · [Reverse DNS su Hostinger](https://www.hostinger.com/support/4805528-how-to-setup-reverse-dns-on-vps/)

```sh
vi /opt/picus-demo/mail/destinatari.txt
/opt/picus-demo/compose restart picus-smtp
```

Dopo il riavvio, registra l'account di prova o reinvia il suo invito dal Banco. Controlla la ricezione e gli esiti di SPF, DKIM e DMARC nelle intestazioni del messaggio. La chiave privata, l'elenco reale e le credenziali restano nei file del VPS. Sulla rete Docker dedicata, la porta 25 di Postfix accetta tutti gli indirizzi dei domini studenti.unina.it, unina.it e gmail.com, i destinatari di collaudo configurati e gli indirizzi interni picus.test. Il gateway invia gli OTP dall’endpoint SMTP autenticato su 127.0.0.1:2525, utilizzabile solo con la credenziale locale del servizio.

Le email degli avvisi possono contenere l'immagine che misura le aperture. Caddy inoltra `GET /email/aperture/{codice}` a PICUS senza passare dagli inviti e toglie cookie, `Authorization` e `Forwarded`: i programmi di posta e i loro proxy la caricano senza sessione e PICUS non riceve quella di chi la carica. Il percorso originale deve già contenere il prefisso esatto e un solo codice nell’alfabeto Base64 URL. La query è facoltativa. Il corpo è limitato a 1 KB. Dalla V88 il codice è condiviso dalla campagna. Nei log di errore Caddy oscura il codice di apertura e il parametro `token` degli inviti. Possono restare IP e User-Agent nel file corrente e in tre copie ruotate a 10 MiB.

**Prima del merge in `ops/demo-vps`**, aggiornare manualmente il filtro dei log di `scripts/demo/vps/Caddyfile` in `/etc/caddy/Caddyfile` sul VPS, preservando eventuali impostazioni locali. Il push sul ramo avvia il deploy, che installa `Caddyfile.routes` e ricarica Caddy. Se il filtro è ancora quello precedente, un errore della webapp può lasciare il codice in chiaro nei log.

1. Validare con `caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile`.
2. Se la verifica riesce, applicare con `caddy reload --config /etc/caddy/Caddyfile --adapter caddyfile`.
3. Prima del merge provare la configurazione candidata in isolamento con il backend indisponibile e codici sintetici. Per `GET /email/aperture/CODICEPROVA` il log di errore deve riportare `/email/aperture/REDACTED`. Anche il valore del parametro `token` degli inviti deve risultare oscurato.

### Collegare un client MCP alla demo

L'indirizzo MCP è `https://demo.picus.strawberrypenguin.it/mcp`. Usa un client
Streamable HTTP che supporti OAuth con PKCE S256 e un Client ID Metadata
Document (CIMD). Nelle impostazioni PICUS il Banco deve abilitare gli
assistenti per il ruolo di prova e ammettere il dominio del documento del
client. Per una prova in sola lettura scegli `picus.lettura` nel consenso.

1. Riscatta l'invito nel browser che il client userà per OAuth e accedi a
   PICUS con l'account di prova.
2. Nel client avvia il collegamento e conferma i permessi nella pagina
   di PICUS. Se compare la pagina d'invito, completa l'accesso e ricomincia
   il collegamento dal client nello stesso browser.
3. Prova lo strumento `chi_sono` per verificare il ruolo e i permessi
   del collegamento.

Caddy inoltra direttamente a PICUS `GET /mcp` e `POST /mcp`, i tre documenti
di discovery OAuth e le richieste `POST` a `/oauth2/token` e
`/oauth2/revoke`. Il client invia il bearer a PICUS solo nell'header
`Authorization`. Queste route mantengono il limite del corpo di 1 MB
in Caddy e i limiti applicativi di PICUS. Autorizzazione nel browser,
pagina del consenso, login, dashboard e API ordinarie richiedono l'invito.

Prima di pubblicare le route MCP, installa il launcher `picus-demo-cd`
aggiornato e applica il filtro nel Caddyfile principale come descritto
sopra. Il launcher verifica il filtro nella configurazione adattata da
Caddy prima di entrare in manutenzione e lo ricontrolla prima di riaprire
la demo. Se il filtro manca, il rilascio si interrompe con le istruzioni
per aggiornare `/etc/caddy/Caddyfile`.

La configurazione versionata tiene disattivati i log di accesso del sito.
Il filtro oscura `code`, `state` e i token nell'URI e nel referrer dei
log di errore. Verifica in isolamento forzando una risposta 502 con valori
sintetici. [Log di Caddy](https://caddyserver.com/docs/caddyfile/directives/log)

### File di deploy versionati

La directory [scripts/demo/vps](../../scripts/demo/vps/) contiene Caddy, l'overlay Compose, il firewall OpenRC e le build di SMTP e Photon. `runtime.env`, i dump, i log, l'archivio inviti e la chiave DKIM privata sono stato locale del VPS. Conserva le copie operative con permessi riservati.

L'overlay `compose.vps.yml` e il wrapper `compose` si installano in `/opt/picus-demo/`. I file di `scripts/demo/invites/` usati dal servizio si installano in `/usr/local/lib/picus-demo-invites/`. `Caddyfile` va in `/etc/caddy/`. Le unità OpenRC si installano in `/etc/init.d/` con i nomi `picus-demo-firewall` e `picus-demo-invites`. Caddy importa le regole del gateway d'invito. Per inizializzare Postfix su un VPS nuovo, esegui dalla radice del checkout sul server:

```sh
umask 077
install -d -m 0700 /opt/picus-demo/mail
test -s /opt/picus-demo/mail/dkim-private.pem || openssl genpkey \
  -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out /opt/picus-demo/mail/dkim-private.pem
test -f /opt/picus-demo/mail/destinatari.txt || touch /opt/picus-demo/mail/destinatari.txt
chiave=$(openssl pkey -in /opt/picus-demo/mail/dkim-private.pem -pubout -outform DER | openssl base64 -A)
printf 'v=DKIM1; k=rsa; p=%s\n' "$chiave" > /opt/picus-demo/mail/dkim-public.txt
apk add py3-bcrypt
test -s /opt/picus-demo/mail/otp-smtp.password ||   openssl rand -hex 32 > /opt/picus-demo/mail/otp-smtp.password
chmod 0400 /opt/picus-demo/mail/otp-smtp.password
install -m 0400 -o picus-invites -g picus-invites /opt/picus-demo/mail/otp-smtp.password   /var/lib/picus-demo-invites/otp-smtp.password
docker build -t picus-demo/smtp:v4 scripts/demo/vps/mail
/opt/picus-demo/compose up -d --no-deps --no-build --pull never picus-smtp
```

### Pagina di stato

Caddy pubblica la pagina alla radice di `https://status.strawberrypenguin.it/` tramite `picus-stato` su `127.0.0.1:8090`. I vecchi URL pubblici sotto `/stato/` sul dominio della demo e sul sottodominio di stato reindirizzano a quell’indirizzo. Il controllo di rilascio può leggere `/stato/stato.json` sul dominio demo tramite loopback. La dashboard conserva i campioni nel volume `storico-stato` e rileva anche la disponibilità di Postfix dalla rete Docker di posta.

L’overlay Compose imposta `PICUS_STATO_URL=https://status.strawberrypenguin.it/` per il link **Stato servizi** nella demo e `STATO_URL_ACCESSO=https://demo.picus.strawberrypenguin.it/login` per **Accedi a PICUS**. Per sostituire i valori predefiniti, imposta le stesse variabili in `/opt/picus-demo/runtime.env`.

Dalla radice del checkout, prepara l’immagine con `docker build -f servizio-stato/Dockerfile -t "picus-demo/stato:$release" .`, con `release` uguale a `PICUS_RELEASE`. Avvia il servizio con `/opt/picus-demo/compose up -d --no-deps picus-stato`.

L’oscuratore RizzoPII gira sulla rete Docker interna. Prepara l’immagine con `/opt/picus-demo/compose build picus-oscuramento` e avvia il servizio con `/opt/picus-demo/compose up -d --no-deps picus-oscuramento`. La dashboard controlla `/health`, disponibile quando il modello è pronto. Conserva nel file `/opt/picus-demo/runtime.env` una chiave stabile `PICUS_OSCURAMENTO_CHIAVE_IMPRONTE`, generata con `openssl rand -base64 32`.

### App Android

L'app Android usa le passkey della demo solo se il sito la riconosce. Dopo il primo rilascio dell'app, imposta in `/opt/picus-demo/runtime.env` la variabile `PICUS_APP_ANDROID_IMPRONTE` con l'impronta SHA-256 del certificato che firma l'APK, riportata nel riepilogo del workflow «App desktop e mobile», e ricrea la webapp. Caddy inoltra `/.well-known/assetlinks.json` a PICUS senza passare dagli inviti: Android lo legge senza cookie e non segue i redirect. Senza la variabile il file è una lista vuota e l'app funziona con la password.

### Notifiche push dell'app Android

PICUS invia le notifiche della campanella all'app Android con Firebase Cloud Messaging. La chiave JSON dell'account di servizio Firebase è segreta: si copia solo sul VPS, mai nel repository o in chat. La cartella `/opt/picus-demo/segreti` è montata in sola lettura nella webapp come `/run/picus-segreti`. La webapp gira con UID 10001 e gruppo root (l'immagine non ha un utente 10001), quindi cartella e file appartengono all'UID 10001 e nessun altro, tranne root sul VPS, può leggerli.

```sh
install -d -m 0500 -o 10001 -g 10001 /opt/picus-demo/segreti
install -m 0400 -o 10001 -g 10001 chiave-firebase.json /opt/picus-demo/segreti/firebase.json
rm chiave-firebase.json
echo 'PICUS_FIREBASE_CREDENZIALI=/run/picus-segreti/firebase.json' >> /opt/picus-demo/runtime.env
/opt/picus-demo/compose up -d --no-deps picus-webapp
/opt/picus-demo/compose logs --tail=50 picus-webapp | grep -i firebase
```

Il collaudo del deploy avvia la webapp su una copia del database con `PICUS_FIREBASE_CREDENZIALI` vuota, così non invia notifiche ai dispositivi reali. La webapp deve raggiungere `oauth2.googleapis.com` e `fcm.googleapis.com` in HTTPS. Senza la variabile, o con un file illeggibile, la webapp parte lo stesso e lo scrive nel log; le notifiche restano nella campanella. Per revocare la chiave si elimina dalla console Google Cloud e si toglie il file.

### Indirizzi delle sedi con Photon

La webapp cerca gli indirizzi della sede delle OPT su `picus-photon`, un'istanza Photon con i soli dati della Campania: il servizio pubblico `photon.komoot.io` non risponde all'IP del VPS. Photon gira sulla rete Docker interna `localizzazione`, senza uscita verso internet, con 1 GB di memoria. L'indice resta nel volume `indice-photon`.

Il job `picus-photon-indice` scarica il dump italiano di Photon pubblicato da GraphHopper e ne verifica l'MD5. Con [campania.jq](../../scripts/demo/vps/photon/campania.jq) tiene i luoghi della regione Campania, riconosciuti dalla regione fra le righe d'indirizzo, e li importa in una cartella nuova sotto `indici/`. Prima di attivare il nuovo indice lo avvia in isolamento e cerca il testo di `PHOTON_VERIFICA_RICERCA`, impostabile in `/opt/picus-demo/runtime.env` e per default `via Toledo, Napoli`. Se non trova vie o civici in Campania, il job esce con errore e l'indice attivo non cambia. Sul volume lavora un solo job alla volta: un secondo avvio esce subito senza toccare nulla. Il dump predefinito è `photon-dump-italy-1.0-latest.jsonl.zst` della cartella `https://download1.graphhopper.com/public/europe/italy/`, adatto a Photon 1.x. Per sceglierne un altro imposta `PHOTON_DUMP_URL` in `/opt/picus-demo/runtime.env`. Dalla radice del checkout sul server:

```sh
docker build -t picus-demo/photon:1.3.0 scripts/demo/vps/photon
/opt/picus-demo/compose run --rm --no-deps picus-photon-indice
/opt/picus-demo/compose up -d --no-deps --no-build --pull never picus-photon
/opt/picus-demo/compose exec -T picus-photon curl -fsS 'http://127.0.0.1:2322/api?q=via+roma,+Pozzuoli&limit=1'
```

Per aggiornare i dati ripeti il job e riavvia il servizio con `/opt/picus-demo/compose restart picus-photon`. Il job attiva il nuovo indice riscrivendo con una rinomina atomica il file `attivo` del volume, che `picus-photon` legge all'avvio: se si interrompe, resta attivo l'indice di prima. L'indice sostituito resta sotto `indici/`, indicato dal file `precedente`, fino alla costruzione successiva. Per tornare a quell'indice esegui questo comando e riavvia il servizio:

```sh
/opt/picus-demo/compose run --rm --no-deps --entrypoint sh picus-photon-indice -c 'cp precedente attivo.tmp && mv attivo.tmp attivo'
```

Per usare un'altra istanza Photon imposta `PICUS_LOCALIZZAZIONE_URL` in `/opt/picus-demo/runtime.env`.

### Backup PostgreSQL

Il controllo di salute del container apre una connessione al database selezionato da `PICUS_VPS_DB_NAME` ed esegue una lettura SQL. La webapp usa il ruolo `picus_runtime`. Il job di migrazione usa `picus_migrator` e prepara anche i registri degli account di prova. Il wrapper VPS applica il profilo demo dall’overlay del server. Conserva `runtime.env` con permessi 0600 e insieme ai materiali riservati di recupero. Per proteggere le impostazioni del Banco, imposta in quel file una password separata in `PICUS_IMPOSTAZIONI_PASSWORD`.

La demo parte con la rendicontazione locale di PICUS. Il file Compose base richiede `RENDICONTAZIONE_DB_PASSWORD` e `PICUS_BROKER_PASSWORD` anche per convalidare l'overlay del VPS. Su un VPS nuovo genera due valori distinti con `openssl rand -hex 32` e salvali in `/opt/picus-demo/runtime.env`. In modalità locale i servizi separati restano esclusi.

Prepara le due immagini della release candidata e collauda prima il rilascio su una copia. Durante l'attivazione, con il database corrente già in esecuzione e un backup verificato, prepara i ruoli **prima** di validare la nuova configurazione Compose. Il nome passato al programma deve coincidere con il database scelto per l'applicazione. Esegui quindi il job della release candidata e verifica l'esito prima di avviare la webapp.

```sh
python3 /opt/picus-demo/source/scripts/demo/vps/prepara-ruoli.py --database "$database"
/opt/picus-demo/compose run --rm --no-deps picus-migrazioni
```

Il job verifica e applica le migrazioni e assegna i permessi di esercizio alle tabelle. A servizio avviato verifica che le connessioni JDBC usino `picus_runtime` e collauda un accesso applicativo.

### Mantenere attiva la Rendicontazione separata

La CD conserva la modalità già attiva. Il [passaggio iniziale di ADR-014](../adr/ADR-014-rendicontazione-servizio-separato.md) resta un intervento distinto. Durante quel passaggio sospendi i rilasci ordinari e le scritture, identifica il database PICUS attivo, conserva e prova i backup di entrambi i database, verifica la destinazione e usa gli script di trasferimento in `scripts/rendicontazione/`. Non ripetere la copia iniziale a ogni rilascio. Dopo il passaggio il servizio possiede le scritture nuove.

Prima di riabilitare la CD verifica questi prerequisiti.

1. Installa amministrativamente la versione aggiornata di `scripts/demo/vps/deploy.py` come `/usr/local/sbin/picus-demo-cd`. Conserva la versione precedente e i permessi. Il contratto SSH resta invariato. Installa `compose`, `compose.vps.yml` e `compose.rendicontazione.yml` in `/opt/picus-demo/` dalla stessa revisione. Il file `compose.collaudo.yml` serve solo alla copia temporanea e viene letto dal candidato.
2. Prepara l’immagine `picus-demo/rendicontazione:$PICUS_RELEASE`, un broker dedicato con volume persistente e le chiavi stabili `PICUS_CHIAVE_INTERNA`, `RENDICONTAZIONE_CHIAVE` e `PICUS_RENDICONTAZIONE_CHIAVE_PUBBLICA`. Mantieni segreti e credenziali nel file privato `runtime.env`. Verifica spazio e memoria per il collaudo parallelo con PostgreSQL, RabbitMQ e le due JVM.
3. A passaggio completato usa una sola riga esatta `PICUS_RENDICONTAZIONE_REMOTA=true` in `runtime.env`. Il wrapper aggiunge il profilo e l’overlay separati. La webapp deve già usare il servizio, le scritture devono essere riaperte e la sonda deve rispondere `UP`. Il database del servizio è `rendicontazione` di default. Dopo una promozione valgono i nomi salvati in `PICUS_VPS_DB_NAME` e `PICUS_VPS_RENDICONTAZIONE_DB_NAME`. Per gli interventi manuali leggi entrambi i nomi correnti.

Il launcher verifica modalità, ruoli, sonda e consumatori. Collauda le due copie e le migrazioni in un altro progetto Compose con reti interne, senza porte pubblicate, posta o push. Una sonda interna effettua il login Banco e legge i periodi di monitoraggio attraverso il gateway con `GET /api/monitoraggio/trimestri`. Le impostazioni del Banco restano protette. La CD blocca i cambi alla configurazione del broker, da pianificare separatamente.

In manutenzione il launcher ferma entrambi i processi e RabbitMQ, salva `picus.dump` e `rendicontazione.dump` nello stesso backup, quindi promuove due database nuovi. Conserva il container e il volume di RabbitMQ. Prima del riavvio del broker un errore ripristina la coppia precedente. Dal riavvio in poi possono esserci scritture da eventi anche con Caddy ancora in manutenzione. Se il controllo delle code o la riapertura fallisce, mantieni i database promossi, verifica il broker, i due consumatori e `/actuator/rendicontazione` prima di riaprire Caddy. Correggi in avanti o usa il rollback compatibile delle immagini.

### Copia prima del rilascio

Il workflow **Deploy demo VPS** parte a ogni push su `ops/demo-vps`. Anche un push su `main`, incluso un merge di una pull request, avvia una nuova esecuzione su `ops/demo-vps`. Per avviarlo a mano, usa **Actions → Deploy demo VPS → Run workflow** e scegli `main` oppure `ops/demo-vps`. L'esecuzione sul branch demo integra la testa di `main`, poi esegue build e test sullo SHA risultante. Se il merge incontra un conflitto, il workflow si ferma prima della pubblicazione.

Il job **Pubblica sul VPS** indica lo SHA da approvare nell’ambiente GitHub `demo-vps`. Apri l'esecuzione più recente con test riusciti e verifica che lo SHA nel nome del job coincida con la testa di `ops/demo-vps`. Scegli **Review deployments**, seleziona `demo-vps` e conferma con **Approve and deploy**. GitHub rende disponibile la chiave SSH dopo l’approvazione.

Il VPS accetta il comando `deploy SHA` con la chiave dedicata e verifica che lo SHA sia la testa di `ops/demo-vps` e contenga il `main` corrente. Se uno dei branch avanza dopo il collaudo, annulla le esecuzioni superate ancora in attesa con **Cancel workflow** e usa l'esecuzione aggiornata. Se non c'è ancora un'esecuzione aggiornata, usa **Run workflow** per ripetere allineamento e collaudo.

Il VPS costruisce le immagini, prova la release su una copia PostgreSQL a posta disattivata e apre una breve manutenzione per il backup finale. Promuove il database copiato a scritture ferme e verifica l’accesso Banco prima della riapertura. Durante la manutenzione la demo risponde 503 con la pagina `scripts/demo/vps/manutenzione.html` della release in arrivo, che torna da sola in PICUS alla riapertura; lo stato dei servizi resta raggiungibile. Il blocco `.release.lock` è condiviso con il rollback. Le credenziali applicative restano in `runtime.env` sul VPS e i log operativi sono consultabili localmente da root.

I comandi SSH e di rilascio sono installati come `/usr/local/sbin/picus-demo-cd-ssh` e `/usr/local/sbin/picus-demo-cd`. Un aggiornamento di questi comandi richiede l’installazione amministrativa sul VPS. Per interventi su firewall, Postfix e unità OpenRC usa i rispettivi comandi operativi.

Con `STATO_GESTIONE_TOKEN` configurato, il rilascio pubblica una stima iniziale di 45 minuti. Dopo la riapertura
e le verifiche di un rilascio riuscito, la scheda resta «In manutenzione» per cinque minuti mentre le sonde
tornano a determinare lo stato dei servizi. La finestra mostrata va dall'inizio dell'intervento alla scadenza
dell'avviso. In caso di rollback il rilascio chiude la manutenzione al ripristino della demo precedente.

I dump si trovano in `/opt/picus-demo/backups/`. Per una nuova copia del database prima di un aggiornamento, esegui sul VPS:

```sh
umask 077
database=$(sed -n 's/^PICUS_VPS_DB_NAME=//p' /opt/picus-demo/runtime.env)
database=${database:-picus}
/opt/picus-demo/compose exec -T picus-db pg_dump -U picus -Fc "$database" \
  > "/opt/picus-demo/backups/picus-$(date -u +%Y%m%dT%H%M%SZ).dump"
if grep -qx 'PICUS_RENDICONTAZIONE_REMOTA=true' /opt/picus-demo/runtime.env; then
  report=$(sed -n 's/^PICUS_VPS_RENDICONTAZIONE_DB_NAME=//p' /opt/picus-demo/runtime.env)
  /opt/picus-demo/compose exec -T picus-db pg_dump -U picus -Fc "${report:-rendicontazione}" \
    > "/opt/picus-demo/backups/rendicontazione-$(date -u +%Y%m%dT%H%M%SZ).dump"
fi
```

Se serve un punto di ripristino coerente fra i due database, ferma prima entrambi i processi che scrivono e la consegna degli eventi. Due dump a caldo possono rappresentare momenti diversi. Conserva i riferimenti delle immagini e la configurazione del rilascio precedente insieme ai dump. Prova il ripristino su copie separate prima di usarli per recuperare la demo.

### Tornare alla webapp precedente dopo la riapertura

Con Rendicontazione separata usa **anche** `--con-rendicontazione` sia con `--check` sia per eseguire il rollback. Collauda e conserva entrambe le immagini precedenti. Il comando verifica gli storici Flyway dei due database e cambia insieme `PICUS_WEBAPP_RELEASE` e `PICUS_RENDICONTAZIONE_RELEASE` con una sola scrittura di `runtime.env`. Rimangono attivi gli stessi database e lo stesso broker. Il rilascio successivo rimuove entrambi i riferimenti. Per tornare alla modalità locale serve invece sincronizzare i dati verso PICUS con scritture ferme e destinazioni verificate.

Dal momento della riapertura gli utenti possono avere già ricevuto conferma di nuove richieste. Il database attivo e le sue credenziali rimangono la fonte dei dati anche quando si torna alla webapp precedente. Riattivare un vecchio database o una copia di `runtime.env` può rendere invisibili quelle richieste.

1. Identifica gli SHA completi delle due immagini webapp. Collauda la coppia in un progetto Compose isolato con le stesse migrazioni e dati sintetici. Avvia la release attuale, invia una richiesta e conserva il suo identificativo. Avvia la precedente sullo stesso database e rileggi identificativo, stato e dettagli. Controlla anche le funzioni che il team intende mantenere attive durante il rollback.
2. Sul VPS esegui il controllo seguente con i due SHA. Verifica configurazione e ruolo del database corrente, disponibilità delle immagini, discendenza dei commit e uguaglianza di SQL e callback di preflight fra le due release. Una lettura amministrativa dello storico Flyway confronta tutte le versioni, i nomi degli script, i checksum e l’esito con il contenuto del commit.

   ```sh
   python3 /opt/picus-demo/source/scripts/demo/vps/rollback-webapp.py "$attuale" "$precedente" --check
   ```

3. Apri una breve finestra di manutenzione e ripeti il comando senza `--check`. Il programma prende il blocco `.release.lock`, salva atomicamente il solo riferimento `PICUS_WEBAPP_RELEASE` e ricrea la webapp. Attende il controllo di salute e verifica identità dell’immagine, connessione e container PostgreSQL. Se l’avvio fallisce riprova la release di partenza sul database corrente. Prima di chiudere la finestra, verificare l’accesso e rileggere una richiesta confermata dopo il rilascio. Se il processo viene interrotto, confrontare immagine in esecuzione e `runtime.env` e completare l’attivazione del riferimento scelto sul database corrente.
4. Se il controllo SQL o il collaudo di compatibilità fallisce, mantieni i dati sul database corrente e prepara una correzione in avanti. Se una conversione è indispensabile, concorda il fermo delle scritture, acquisisci una copia a quel punto, collauda la conversione su un database separato e riconcilia richieste e storico fino all’ultima conferma. Solo dopo tale verifica si può cambiare il database di esercizio.

La successiva promozione deve rimuovere l’eventuale override `PICUS_WEBAPP_RELEASE` quando aggiorna `PICUS_RELEASE`. Serializza promozioni e rollback con lo stesso blocco esclusivo. Servizio di stato, gateway, SMTP e PostgreSQL mantengono la loro versione durante il rollback della sola webapp.
