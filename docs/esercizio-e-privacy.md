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
almeno 1,1 secondi anche quando più OPT salvano la sede insieme.
L'importazione CSV delle OPT non interroga Nominatim: se cambia il comune,
cancella la sede e l'OPT la indica di nuovo. In produzione impostare:

- `picus.localizzazione.user-agent` con nome e contatto dell'installazione;
- `picus.localizzazione.url` solo per usare un'istanza Nominatim propria.

## Link di recupero della password

Il link inviato per email contiene il token nella query string
(`/recupera?token=...`). La pagina invia `Referrer-Policy: no-referrer`, ma il
token può comparire nei log di accesso del reverse proxy. Configurare il proxy
in modo che non registri la query string di `/recupera`, oppure che ne mascheri
il parametro `token`. Il link vale 15 minuti ed è monouso.

## Limiti di frequenza

I limitatori tengono lo stato in memoria, adatto a una sola istanza.

| Richiesta | Chiave | Soglia | Proprietà |
| --- | --- | --- | --- |
| Richiesta del link di recupero | email digitata | 3 ogni 5 minuti | - |
| Apertura del link e scelta della nuova password | indirizzo IP | 30 ogni 5 minuti | `picus.utenze.recupero.link.max-richieste` |
| Caricamento della foto dell'OPT | account | 10 ogni 5 minuti | `picus.utenze.foto.max-richieste` |

Il limite per IP usa l'indirizzo del client visto dall'applicazione. Dietro un
reverse proxy fidato impostare `server.forward-headers-strategy=native` (o
`framework`). Altrimenti tutte le richieste risultano dallo stesso indirizzo.

## Sessioni dopo il cambio della password

Ogni cambio di password incrementa la versione delle credenziali
dell'account (migrazione V34). Una sessione aperta prima del cambio viene
chiusa alla richiesta successiva, come dopo una revoca.
