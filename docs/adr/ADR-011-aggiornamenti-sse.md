# ADR-011: Avvisare i browser con un flusso di eventi

- **Stato** Accettata
- **Data di registrazione** 2026-12-08
- **Riferimenti** [#439](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/439) · [#440](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/440) · [Aggiornamenti automatici](../esercizio-e-privacy.md#aggiornamenti-automatici)

## Problema

Banco, OPT e operatori vedono le modifiche degli altri solo ricaricando la
pagina o con letture periodiche, come quella ogni 30 secondi della panoramica
dell’OPT. Le letture periodiche si ripetono anche quando non cambia nulla e
arrivano comunque in ritardo. La storia #439 chiede che una modifica compaia
entro 3 secondi, che la campanella si aggiorni e che, dopo una disconnessione,
la pagina si riallinei senza duplicati.

## Decisione

Ogni scheda visibile apre un flusso Server-Sent Events su `GET /api/eventi`.
Il flusso porta solo segnali: l’argomento cambiato (`richieste`, `contatti`,
`notifiche`, `comunicazioni`, `utenze`, `catalogo`, `monitoraggio`,
`impostazioni`, `registro`) e, quando c’è, l’id della risorsa. Il browser
rilegge i dati con le API che usa già, quindi i permessi restano dove sono e
il flusso non espone dati.

- I servizi dichiarano i segnali dentro la loro transazione con
  `SegnalazioniApi`. Il modulo `aggiornamenti` li consegna dopo il commit, una
  volta per argomento e risorsa. Un comando respinto non segnala nulla.
- Un segnale va a degli account o a tutti gli account di un ruolo.
- Ogni flusso comincia con `pronto`: il browser rilegge quello che mostra,
  perché durante la disconnessione può aver perso dei segnali. Non si usa
  `Last-Event-ID` per riprendere gli eventi, così il server non conserva uno
  storico.
- Un `battito` ogni 25 secondi tiene aperta la connessione attraverso i proxy.
- Un flusso dura al massimo 30 minuti, poi il browser si ricollega.
  Al massimo 5 flussi per sessione e 10 per account: oltre, il più vecchio
  riceve `sostituito` e si chiude. Quella scheda non riapre il flusso e passa
  alla rilettura di ripiego; se il browser prova comunque a ricollegarsi,
  rimanda l’id `sostituito` e riceve 204, che ferma `EventSource`. Così, a
  schede ferme, flussi e riletture restano stabili. Con 1000 flussi aperti il
  server risponde 503 con `Retry-After`.
- Il flusso e le letture con l’header `X-Lettura-Automatica` non contano come
  attività: dopo 30 minuti senza azioni dell’utente la sessione scade anche
  con la scheda aperta.
- I flussi si chiudono all’uscita, alla scadenza della sessione, alla revoca,
  al cambio della password, alla rimozione di una passkey e allo spegnimento.
- L’applicazione è un solo processo ([ADR-001](ADR-001-monolite-modulare-mvc.md)):
  i flussi aperti sono tenuti in memoria.

Alternative scartate: letture periodiche più frequenti, che caricano il server
anche quando non cambia nulla; WebSocket, che porta un canale bidirezionale
che qui non serve e richiede più configurazione sul proxy; dati completi nel
flusso, che duplicherebbero permessi e formati delle API; eventi consegnati
prima del commit, che potrebbero annunciare modifiche poi annullate.

## Conseguenze

Ogni scheda visibile tiene aperta una connessione HTTP. L’attesa non occupa
thread di Tomcat e gli invii usano thread virtuali. Il proxy deve inoltrare
`text/event-stream` senza trattenerlo e attendere più di 25 secondi senza
dati. PICUS gira come una sola istanza (vincolo dichiarato in
[ADR-001](ADR-001-monolite-modulare-mvc.md#vincoli-di-esercizio-una-sola-istanza)):
con più istanze servirebbe un canale comune, per esempio LISTEN/NOTIFY di
PostgreSQL. Il browser (#441) rilegge a
ogni segnale e torna alle letture ogni 60 secondi solo mentre il flusso è
interrotto. Dal 10 dicembre 2026 i segnali coprono anche account, profili e
passkey, catalogo e offerte, schede trimestrali, impostazioni e registro: un
modulo scritto e non salvato non si rilegge mai sopra quello che si sta
scrivendo.
