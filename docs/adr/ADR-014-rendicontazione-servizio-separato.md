# ADR-014 · La Rendicontazione diventa un servizio separato

- **Stato** Proposta
- **Data di registrazione** 2026-12-12
- **Riferimenti** [ADR-001](ADR-001-monolite-modulare-mvc.md) · [ADR-011](ADR-011-aggiornamenti-sse.md) · [Esercizio](../esercizio-e-privacy.md)

## Decisione

**Banco, OPT e operatori usano le stesse pagine in entrambe le configurazioni.**
La webapp autentica l’utente e sceglie chi gestisce le schede trimestrali con
`PICUS_RENDICONTAZIONE_REMOTA`.

| Valore | Chi risponde alle richieste su `/api/monitoraggio/**` | Database |
| --- | --- | --- |
| `false` (predefinito) | Il modulo Monitoraggio nella webapp | `picus` |
| `true` | Il gateway della webapp inoltra le richieste a `picus-rendicontazione` via HTTP | `rendicontazione` |

L’esportazione di tutte le schede in ZIP o dei totali in Excel può occupare
molta memoria e CPU. Con il servizio separato il team può riavviare o aggiornare
la Rendicontazione da sola. Se il servizio si ferma, il Banco può continuare
a gestire la coda delle richieste. I due processi condividono comunque le risorse
dello stesso server e lo stesso container PostgreSQL.

## Come comunicano i servizi

Il diagramma mostra il percorso remoto. Il progetto Maven `rendicontazione/`
produce il servizio in ascolto sulla porta interna 8081.

```mermaid
flowchart LR
  B[Browser] -->|/api/monitoraggio/** cookie| P[picus-webapp<br/>gateway]
  P -->|HTTP + JWT EdDSA 60 s| R[picus-rendicontazione]
  R -->|/interno/** token di servizio| P
  P -- outbox --> Q[(RabbitMQ<br/>picus.eventi)]
  R -- outbox --> Q
  Q -->|rendicontazione.utenze| R
  Q -->|picus.rendicontazione| P
  P --- DB1[(PostgreSQL<br/>picus)]
  R --- DB2[(PostgreSQL<br/>rendicontazione)]
```

**Richieste del browser.** Il gateway rimuove i cookie e le intestazioni
interne, aggiunge un JWT firmato con EdDSA valido 60 secondi e inoltra i dati
in streaming. PICUS usa `PICUS_CHIAVE_INTERNA` per la firma e pubblica le
chiavi di verifica su `/interno/jwks.json`. Se il servizio è irraggiungibile,
il gateway risponde HTTP 503. Dopo ripetuti errori, il circuito di protezione
di Resilience4j sospende temporaneamente le chiamate.

**Dati degli utenti.** Il servizio ha un ruolo PostgreSQL proprio. Usa gli ID
degli account senza chiavi esterne fra database. Alle schede (V71) e alle
finestre di rettifica (V79) si aggiungono le ore per figura professionale
(V89 in PICUS, V3 in Rendicontazione).

- La prima copia di nomi, ruoli e stati di OPT e operatori arriva da
  `/interno/compilatori`. Ogni evento `AccountAggiornato` contiene i dati
  aggiornati dell’account. Il servizio ignora le versioni superate.
- Quando serve un dato aggiornato al momento dell’operazione, Rendicontazione
  chiama Utenze con un token di servizio. Chiede l’anagrafica dell’operatore
  all’apertura e all’invio della scheda e l’elenco degli operatori attivi per
  verificare se il trimestre è completo. Le chiamate hanno un tempo massimo,
  un secondo tentativo e un circuito di protezione.

**Avvisi al Banco.** Il trimestre è completo quando tutti gli operatori
attivi hanno inviato la scheda. Se torna a mancare una scheda, il servizio
segnala la riapertura. Gli eventi `TrimestreCompletato` e `TrimestreRiaperto`
passano da RabbitMQ. La webapp registra l’avviso quando riceve l’evento e
solo se il suo `progressivo` è più recente dell’ultimo elaborato (V84).

**Consegna degli eventi.** Ogni processo salva la modifica e l’evento in uscita
nella stessa transazione locale (*outbox*). Ogni modifica coinvolge un solo
database, quindi non serve una saga distribuita.

1. Il mittente seleziona gli eventi con `FOR UPDATE SKIP LOCKED`, li pubblica
   su `picus.eventi` (exchange di tipo *topic*) e attende la conferma di RabbitMQ.
2. Il destinatario registra gli ID già elaborati. Gli avvisi e i segnali SSE
   possono arrivare in ritardo o più volte senza duplicare gli effetti.
3. Dopo cinque tentativi falliti, `picus.eventi.dlx` instrada il messaggio
   nella coda degli scarti.

## Risposte in caso di errore o ritardo

| Caso | Risposta |
| --- | --- |
| Utenze non fornisce l’anagrafica | Il modulo indica `anagraficaDisponibile=false`. L’invio che richiede quei dati riceve HTTP 503. |
| Manca la verifica degli operatori attivi | Con `verificaCompletezza=IN_ATTESA`, il quadro del Banco mostra «In attesa di verifica». |
| Scheda già registrata | Un nuovo primo invio riceve HTTP 409. Ripetere lo stesso `PUT` ha effetto una sola volta. |
| Due esportazioni già in corso con il limite predefinito | La successiva riceve HTTP 503 con `Retry-After: 10`. |

La [pagina di stato](../pagina-stato-servizi.md) interroga
`/actuator/rendicontazione`. Il servizio può continuare a rispondere via HTTP
anche se il broker è fermo.

- **200** · Il percorso è operativo.
- **429** · Il servizio è pronto ma il broker è irraggiungibile, ci sono
  messaggi scartati o un messaggio attende da almeno due minuti.
- **503** · Il servizio remoto non è pronto o non risponde.

Il servizio scrive i log in formato ECS. Con l’osservabilità attiva invia tracce
e metriche al collettore via OTLP/HTTP. Il gateway e gli eventi propagano
`traceparent` per collegare le tracce della stessa operazione.

## Passaggio fra i due percorsi

Sospendere le scritture con `PICUS_RENDICONTAZIONE_SCRITTURE_SOSPESE` prima
di cambiare percorso. **Cambiare solo l’interruttore può esporre dati vecchi.**

- [Copia verso il servizio](../../scripts/rendicontazione/copia-dati.sh).
  Per ogni trimestre la verifica riparte dall’ultimo passaggio annunciato da
  PICUS. Il servizio ricontrolla i trimestri senza un completamento annunciato
  prima che termini la copia.
- [Ritorno al modulo locale](../../scripts/rendicontazione/riporta-dati.sh).
  Lo script controlla conflitti e corrispondenza dei dati prima del commit,
  poi marca gli eventi come inviati.

Vanno salvati entrambi i database con lo [script di backup](../../scripts/db/backup.sh).
Il servizio e il broker aggiungono due container. Il percorso remoto comporta
una chiamata di rete in più e un possibile ritardo nell’aggiornamento dei nomi
e degli avvisi.

## Alternative e verifiche

Il team ha scelto HTTP per riusare le API JSON del browser senza traduzioni.
La [proposta gRPC di sola lettura](ADR-019-riepilogo-trimestrale-grpc.md)
lasciava le scritture nel monolite. Limitare le sole esportazioni lasciava
anche i rilasci e i riavvii nello stesso processo. Per il volume di eventi
previsto su una sola VPS il team ha preferito RabbitMQ a Kafka.

I [test di parità](../../src/test/java/it/unina/picus/parita/) confrontano
risposte e file scaricati fra i due percorsi. A parte le differenze esplicite
indicate sopra, i risultati per Banco, OPT e operatori devono coincidere.
[QS-02A](../quality-scenarios/QS-02A-picco-trimestrale.md) richiede tempi entro 2 secondi
per almeno il 95% delle aperture della coda ed entro 3 secondi per almeno il 95%
degli invii di ciascun tipo, errori entro l’1% e zero invii confermati persi
o duplicati.

Dopo la review e la prima chiusura trimestrale reale resta da valutare
la rimozione del percorso locale e delle tabelle `monitoraggio_*`, con il
conseguente aggiornamento di ADR-001.
