# ADR-019 · Riepilogo trimestrale del Banco via gRPC

- **Stato** Alternativa scartata nella [ADR-014](ADR-014-rendicontazione-servizio-separato.md)
- **Data** 7 dicembre 2026.
- **Riferimenti** [ADR-001](ADR-001-monolite-modulare-mvc.md) · [Riepilogo Banco #57](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/57) · [Stato per componente #295](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/295) · [Tracciato della scheda #363](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/363).

## Perché il team ha scartato l’ipotesi

**La proposta separava solo la lettura del riepilogo.** Invii e rettifiche
sarebbero rimasti nella webapp. Per poter gestire l’intera Rendicontazione
in un processo autonomo il team ha scelto il
[percorso HTTP con eventi RabbitMQ](../architecture/README.md#diagrammi),
che riusa le API del browser e assegna al servizio un database proprio.

La [sequenza implementata](../architecture/diagrams/rendicontazione/PICUS-Consultazione-Trimestre.svg) mostra come la webapp possa
servire il trimestre in locale oppure inoltrare le richieste al servizio.
Nella [configurazione Compose](../architecture/README.md#componenti-in-esercizio) la [pagina di stato](../pagina-stato-servizi.md)
controlla il percorso attivo su `/actuator/rendicontazione`.

## Ipotesi del 7 dicembre

Il Banco doveva continuare a coordinare le richieste durante il
[picco trimestrale](../quality-scenarios/QS-02A-picco-trimestrale.md). In quella versione la [rotta del Banco](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/f97c624da9c50d6e9b0407c3e548533b11657f32/src/main/java/it/unina/picus/monitoraggio/web/SchedeOperatoreController.java)
chiamava un servizio Java locale e la sonda della Rendicontazione leggeva
lo stesso endpoint di salute della webapp.

La [sequenza proposta](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/505ac3777c3b6f8b3733131382e19430eb201854/docs/adr/ADR-012-riepilogo-trimestrale-grpc.md#sequenza-di-lettura-e-guasto) avrebbe permesso di misurare il costo della
rete e osservare un guasto del riepilogo prima di trasferire gli invii.
La webapp avrebbe mantenuto la sessione, le pagine e il contratto HTTP.
Solo per il riepilogo avrebbe fatto una chiamata gRPC con una richiesta
e una risposta. La consultazione paginata delle singole schede sarebbe
rimasta locale. Il nuovo processo avrebbe avuto una sonda HTTP dedicata.

### Regole del contratto

Il [contratto protobuf v1](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/7164e229c746a66c69948a7b5a30f51a6bd7e3e5/docs/architecture/contratti/rendicontazione/v1/riepilogo.proto) e il [test del consumatore](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/7164e229c746a66c69948a7b5a30f51a6bd7e3e5/docs/architecture/contratti/rendicontazione/v1/test_riepilogo.py)
documentano i campi e gli esempi della proposta. La tabella riporta
come la webapp avrebbe tradotto le risposte.

| Caso | Esito gRPC | Risposta HTTP |
| --- | --- | --- |
| Anno assente o fuori da 2000–2100, trimestre assente o fuori da 1–4 | `INVALID_ARGUMENT` | 400 |
| Identità assente o scaduta | `UNAUTHENTICATED` | 401 |
| Account autenticato senza permesso | `PERMISSION_DENIED` | 403 |
| Trimestre vuoto | `OK` | 200 con zero schede e una mappa vuota |
| Servizio indisponibile o tempo scaduto | `UNAVAILABLE` o `DEADLINE_EXCEEDED` | 503 temporaneo |

- **Totali.** Le [regole del 7 dicembre](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/f97c624da9c50d6e9b0407c3e548533b11657f32/src/main/java/it/unina/picus/monitoraggio/interno/applicazione/ServizioRiepilogoSchede.java) usavano l’ultima scheda
  accettata di ogni operatore e le categorie del periodo. Una voce mai
  dichiarata era assente dalla mappa. Uno zero dichiarato era la stringa
  `"0"`. Le stringhe decimali conservavano esattamente anche i totali grandi.
- **Accesso e tempi.** La webapp avrebbe respinto le sessioni revocate
  secondo [QS-01C](../quality-scenarios/QS-01C-revoca-sessione.md). La chiamata e un eventuale secondo tentativo
  dovevano concludersi entro il tempo assegnato alla pagina. Per ogni
  chiamata si sarebbero registrati tempi, esiti e scadenze senza dati delle schede.
- **Compatibilità.** Nomi e numeri dei campi rimossi sarebbero rimasti
  riservati. Una modifica incompatibile avrebbe richiesto una nuova versione.

## Cosa avrebbe richiesto il passaggio in esercizio

Nella prima prova il monolite sarebbe rimasto l’unico a scrivere i dati.
Una copia di lettura avrebbe incluso versioni, rettifiche e configurazioni
storiche. Il confronto dei due riepiloghi richiedeva dati riferiti allo stesso
istante e una misura del ritardo anche subito dopo una rettifica. Per tornare
indietro sarebbe bastato riportare la lettura al modulo locale.

Spostare anche gli invii avrebbe richiesto altre decisioni. Utenze gestiva i
profili e Catalogo le misure. Con l’[ultima scheda degli operatori](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/blob/f97c624da9c50d6e9b0407c3e548533b11657f32/src/main/java/it/unina/picus/monitoraggio/interno/applicazione/InvioSchedaOperatore.java)
il monolite registrava l’[avviso al Banco](../requirements/regole-funzionali.md#centro-notifiche) nella stessa transazione.
Una coda persistente con consegna gRPC dopo il commit avrebbe ritardato
l’avviso. Sarebbe stato necessario concordare con il Product Owner sia il
ritardo accettabile sia l’istante in cui contare gli operatori attivi.

Il team aveva valutato anche di tenere il riepilogo locale, evitando il costo
di una copia sincronizzata, o di sperimentare prima con il Registro, che
scrive fuori dalla transazione applicativa e ha una tabella senza chiave
esterna verso gli account. Separare subito l’autenticazione avrebbe invece
legato ogni controllo di sessione alla rete, con il problema della
[revoca durante la conferma di una pratica](ADR-008-chiusura-sessioni-revoca-password.md).

Le [verifiche previste](../quality-scenarios/verifiche-architettura.md) riguardavano parità dei riepiloghi, permessi,
picco trimestrale, isolamento dei guasti e ripristino.
