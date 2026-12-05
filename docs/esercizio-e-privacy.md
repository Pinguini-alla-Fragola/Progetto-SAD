# Esercizio e trattamento dei dati

Indicazioni per chi installa PICUS in un ambiente condiviso. Completano
l'[aggiornamento del database](aggiornamento-database.md).

## Localizzazione delle sedi delle OPT

Quando un'OPT salva la sede, PICUS invia via, numero civico, comune e
provincia al servizio [Nominatim](https://nominatim.org/) di OpenStreetMap
(`nominatim.openstreetmap.org`) per ricavarne le coordinate. Non invia altri
dati dell'organizzazione. Il modulo della sede lo dice all'OPT. Va riportato
anche nell'informativa sul trattamento dei dati.

La [politica d'uso di Nominatim](https://operations.osmfoundation.org/policies/nominatim/)
chiede al massimo una richiesta al secondo e un'identità esplicita
dell'applicazione. `GeocodificatoreNominatim` distanzia le richieste di
almeno 1,1 secondi anche quando più OPT salvano la sede insieme. Una
ricerca che dovrebbe attendere più di 5 secondi riceve subito l'errore di
servizio non disponibile (503). Gli indirizzi già trovati restano in una
cache in memoria e non si chiedono di nuovo. Ogni OPT può salvare la sede
al massimo 10 volte ogni 5 minuti.
L'importazione CSV delle OPT non interroga Nominatim: se cambia il comune,
cancella la sede e l'OPT la indica di nuovo. In produzione impostare:

- `PICUS_LOCALIZZAZIONE_USER_AGENT` con nome e contatto dell'installazione;
- `PICUS_LOCALIZZAZIONE_URL` solo per usare un'istanza Nominatim propria.

## Link di attivazione e di recupero della password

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

I link spediti prima di questo cambio portano ancora il token nella query
string (`?token=...`). La pagina li accetta finché non scadono, al più 72 ore
dopo il rilascio. In quella finestra il token può comparire nei log di accesso:
configurare il proxy in modo che non registri la query string di `/attiva` e
`/recupera`, oppure che ne mascheri il parametro `token`.

## Avvisi email delle comunicazioni

Ogni comunicazione del Banco accoda un avviso email per destinatario, spedito
dopo l'invio da un lavoro periodico (`picus.comunicazioni.avvisi-email.intervallo`,
5 secondi). L'email porta solo il nome del destinatario e il link
`/dashboard#comunicazioni`: niente titolo, testo, allegati o token. Un errore
del server di posta si riprova fino a 5 volte con attesa crescente; poi il
Banco vede l'avviso non riuscito e può ripeterlo. Senza `spring.mail.host`,
e sempre con i profili `dev` e `test`, la spedizione è simulata. I log
riportano solo gli identificativi, mai gli indirizzi.

## Limiti di frequenza

I limitatori tengono lo stato in memoria, adatto a una sola istanza.

| Richiesta | Chiave | Soglia | Proprietà |
| --- | --- | --- | --- |
| Login | email digitata | 5 tentativi falliti in 5 minuti, poi 1 al minuto | - |
| Login, recupero e attivazione, in tutto | indirizzo IP | 60 ogni 5 minuti | `picus.utenze.ingressi.max-richieste` |
| Richiesta del link di recupero | email digitata | 3 ogni 5 minuti | - |
| Verifica del link di recupero e scelta della nuova password | indirizzo IP | 30 ogni 5 minuti | `picus.utenze.recupero.link.max-richieste` |
| Richiesta di un nuovo link di attivazione | email digitata | 3 ogni 5 minuti | `picus.utenze.attivazione.reinvio.max-richieste` |
| Verifica del link di attivazione | indirizzo IP | 30 ogni 5 minuti | `picus.utenze.attivazione.link.max-richieste` |
| Caricamento della foto dell'OPT | account | 10 ogni 5 minuti | `picus.utenze.foto.max-richieste` |
| Salvataggio della sede dell'OPT | account | 10 ogni 5 minuti | `picus.utenze.sede.max-richieste` |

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

## Sessioni dopo il cambio della password

Ogni cambio di password incrementa la versione delle credenziali
dell'account (migrazione V34). Una sessione aperta prima del cambio viene
chiusa alla richiesta successiva, come dopo una revoca.
