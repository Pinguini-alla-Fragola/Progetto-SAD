# ADR-019 · Riepilogo trimestrale del Banco via gRPC

- **Stato** Alternativa scartata nella [ADR-014](ADR-014-rendicontazione-servizio-separato.md). La sequenza e il contratto qui sotto documentano l’ipotesi del 7 dicembre. Per il percorso HTTP e gli eventi RabbitMQ vedere le [viste attuali](../architecture/README.md#diagrammi).
- **Data** 7 dicembre 2026.
- **Riferimenti** [ADR-001](ADR-001-monolite-modulare-mvc.md) · [Riepilogo Banco #57](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/57) · [Stato per componente #295](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/295) · [Tracciato della scheda #363](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/363).

## Problema

Durante il picco trimestrale il Banco deve poter continuare a coordinare le
richieste. Al 7 dicembre il riepilogo era una chiamata Java dentro PICUS. La sonda di
Rendicontazione leggeva lo stesso endpoint di salute della webapp. Una lettura
separata permette di misurare il costo della rete e verificare l'isolamento
dei guasti prima di intervenire sugli invii. [Deployment attuale](../architecture/README.md#componenti-in-esercizio) · [QS-03](../quality-scenarios/QS-03-performance.md)

## Ipotesi del 7 dicembre

Sperimentare la sola lettura del riepilogo. La webapp conserva sessione,
interfaccia e contratto HTTP. Il nuovo servizio espone una RPC unaria.
Il [contratto protobuf v1](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/7164e229c746a66c69948a7b5a30f51a6bd7e3e5/docs/architecture/contratti/rendicontazione/v1/riepilogo.proto)
descrive la proposta sulla baseline del 7 dicembre. In quella versione la
[rotta del Banco](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/f97c624da9c50d6e9b0407c3e548533b11657f32/src/main/java/it/unina/picus/monitoraggio/web/SchedeOperatoreController.java)
usa il servizio applicativo locale.

### Sequenza di lettura e guasto

La [sequenza proposta il 7 dicembre](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/505ac3777c3b6f8b3733131382e19430eb201854/docs/adr/ADR-012-riepilogo-trimestrale-grpc.md#sequenza-di-lettura-e-guasto)
prevedeva una RPC per il riepilogo. La [sequenza implementata](../architecture/diagrams/rendicontazione/PICUS-Consultazione-Trimestre.svg)
mostra il percorso locale e l’inoltro HTTP dell’intera consultazione.

Il client fissa una deadline entro il budget della pagina. La consultazione
paginata delle singole schede segue il percorso esistente. Gli esempi
del [test del consumatore v1](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/7164e229c746a66c69948a7b5a30f51a6bd7e3e5/docs/architecture/contratti/rendicontazione/v1/test_riepilogo.py)
fissano i campi della richiesta e la rappresentazione dei totali.

L’ipotesi prevedeva una sonda HTTP per il nuovo processo e chiamate gRPC
per il riepilogo. La [sonda attuale](../pagina-stato-servizi.md) interroga
invece la webapp su `/actuator/rendicontazione`.

### Regole del contratto

- Anno tra 2000 e 2100, trimestre tra 1 e 4. Un parametro assente o fuori intervallo produce `INVALID_ARGUMENT` (HTTP 400). Identità assente o scaduta produce `UNAUTHENTICATED` (401), utente autenticato senza permesso `PERMISSION_DENIED` (403). La webapp respinge comunque le sessioni revocate secondo [QS-01C](../quality-scenarios/QS-01C-revoca-sessione.md).
- Un trimestre vuoto ha esito `OK`, zero schede e mappa vuota. Una voce mai dichiarata è assente, uno zero dichiarato è la stringa `"0"`. Rappresentare in decimale anche i totali grandi evita conversioni in virgola mobile. La vista usa l'ultima scheda accettata di ogni operatore e le categorie applicabili al periodo. [Regole del riepilogo](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/f97c624da9c50d6e9b0407c3e548533b11657f32/src/main/java/it/unina/picus/monitoraggio/interno/applicazione/ServizioRiepilogoSchede.java)
- `UNAVAILABLE` e `DEADLINE_EXCEEDED` diventano un errore temporaneo della pagina (503). Per questa lettura è possibile un nuovo tentativo entro la deadline complessiva. Registrare tempi, esiti e scadenze senza dati delle schede. Riservare nomi e numeri dei campi rimossi. Una modifica incompatibile richiede una nuova versione del contratto.

### Dati e passaggio in esercizio

Per la prima prova il monolite resta l'unico scrittore. Alimentare nell'ambiente
di collaudo una copia per la lettura con versioni, rettifiche e configurazioni
storiche. Confrontare vecchio e nuovo riepilogo sullo stesso punto dei dati.
Prima del passaggio alle letture reali definire e misurare il ritardo ammissibile
anche subito dopo una rettifica. Il ritorno al percorso locale si effettua
commutando la sola lettura.

Per trasferire le scritture servono decisioni ulteriori. Utenze possiede i
profili e Catalogo le misure referenziate. L'ultima scheda di un trimestre
attiva la notifica al Banco nella stessa transazione. Una coda persistente
con consegna gRPC dopo il commit ritarderebbe la visibilità dell'avviso.
Serve una decisione con il Product Owner su questa garanzia e sull'istante
di riferimento per gli operatori attivi. [Regole del centro notifiche](../requirements/regole-funzionali.md#centro-notifiche) · [Invio della scheda](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/f97c624da9c50d6e9b0407c3e548533b11657f32/src/main/java/it/unina/picus/monitoraggio/interno/applicazione/InvioSchedaOperatore.java)

## Conseguenze e alternative

Il team può mantenere il riepilogo nel monolite se le prove mostrano poco
beneficio rispetto al costo di un nuovo processo, del suo archivio e della
sincronizzazione. Il Registro operazioni offrirebbe un esperimento più piccolo:
scrive fuori dalla transazione applicativa e ha una tabella senza FK all'account.
Separare subito Autenticazione renderebbe la verifica di ogni sessione dipendente
dalla rete e richiederebbe una nuova garanzia sulla revoca durante la conferma
di una pratica. [Revoca e sessioni](ADR-008-chiusura-sessioni-revoca-password.md)

Il passaggio in esercizio va deciso sui risultati di parità dei riepiloghi,
autorizzazione, picco trimestrale, isolamento del guasto e ripristino.
[Casi di verifica ed evidenze](../quality-scenarios/verifiche-architettura.md)
