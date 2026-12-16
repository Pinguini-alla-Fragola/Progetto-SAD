# ADR-011 · Avvisare i browser con un flusso di eventi

- **Stato** Accettata
- **Data di registrazione** 2026-12-08
- **Riferimenti** [#439](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/439) · [#440](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/440) · [Aggiornamenti automatici](../esercizio-e-privacy.md#aggiornamenti-automatici)

## Decisione

**Quando un dato cambia, PICUS avvisa il browser. Il browser rilegge i dati tramite le API già
autorizzate.** Ogni scheda visibile apre un flusso Server-Sent Events (SSE) su
`GET /api/eventi`.

Prima, la panoramica della OPT interrogava il server ogni 30 secondi anche senza novità. La
storia #439 chiede di mostrare le modifiche entro 3 secondi, aggiornare la campanella e
recuperare i dati senza duplicati dopo una disconnessione.

## Dalla modifica alla schermata

1. Il servizio indica tramite `SegnalazioniApi` quali account o ruoli avvisare. Se la
   transazione va a buon fine, il modulo Aggiornamenti invia un segnale per ciascuna coppia di
   argomento e risorsa. Una modifica annullata non genera segnali.
2. Il segnale contiene l’argomento e, se presente, l’ID della risorsa. Gli argomenti sono
   `richieste`, `contatti`, `notifiche`, `comunicazioni`, `utenze`, `catalogo`, `monitoraggio`,
   `impostazioni` e `registro`.
3. Il browser rilegge i dati interessati senza sovrascrivere i moduli in compilazione. Dal 10
   dicembre 2026 gli aggiornamenti coprono anche account, profili e passkey, catalogo e offerte,
   schede trimestrali, impostazioni e registro.

## Disconnessioni e limiti

Ogni connessione inizia con `pronto`. Anche dopo una riconnessione, il browser rilegge i dati
visibili e recupera le modifiche che può aver perso. Il server può così evitare di conservare
uno storico degli eventi.

| Condizione | Comportamento |
| --- | --- |
| Flusso interrotto per 30 secondi | Il browser attiva le letture periodiche ogni 60 secondi fino alla riconnessione (#441). |
| Scheda nascosta da un minuto | Il browser chiude il flusso e lo riapre quando la scheda torna visibile. |
| Flusso aperto da 30 minuti | Il flusso termina e il browser si ricollega. |
| Oltre 5 flussi per sessione o 10 per account | Il flusso più vecchio riceve `sostituito` e si chiude. La scheda passa subito alle letture periodiche. Se `EventSource` tenta di riaprire lo stesso flusso con `Last-Event-ID: sostituito`, il server risponde HTTP 204 per fermare i tentativi. |
| 1.000 flussi aperti nel processo | Il server rifiuta una nuova connessione con HTTP 503 e `Retry-After: 30`. |
| 30 minuti senza azioni dell’utente | La sessione scade. Il flusso e le richieste con `X-Lettura-Automatica` non contano come attività. |

PICUS chiude i flussi anche all’uscita, alla scadenza della sessione, alla revoca dell’account,
al cambio password, alla rimozione di una passkey e allo spegnimento.

## Conseguenze e alternative

Ciascuna scheda visibile tiene aperta una connessione HTTP. L’attesa lascia liberi i thread di
Tomcat e gli invii usano thread virtuali. Il proxy deve inoltrare subito le risposte
`text/event-stream` e accettare pause superiori ai 25 secondi tra due segnali `battito`.

La [webapp](ADR-001-monolite-modulare-mvc.md) conserva le connessioni in memoria e richiede
[una sola istanza](ADR-001-monolite-modulare-mvc.md#vincoli-di-esercizio-una-sola-istanza). Per
aggiungere repliche servirebbe un canale comune, per esempio `LISTEN/NOTIFY` di PostgreSQL.

Letture periodiche più frequenti avrebbero aumentato il carico anche a dati fermi. WebSocket
avrebbe richiesto più configurazione sul proxy per un canale bidirezionale superfluo. Inviare i
dati completi avrebbe duplicato formati e controlli di accesso delle API. Attendere il commit
evita di annunciare modifiche che potrebbero essere annullate.
