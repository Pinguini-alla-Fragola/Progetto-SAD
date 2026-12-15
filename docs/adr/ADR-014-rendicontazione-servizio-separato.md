# ADR-014: La Rendicontazione diventa un servizio separato

- **Stato** Proposta
- **Data di registrazione** 2026-12-12
- **Riferimenti** [ADR-001](ADR-001-monolite-modulare-mvc.md) · [ADR-011](ADR-011-aggiornamenti-sse.md) · [Esercizio](../esercizio-e-privacy.md)

## Problema

La Rendicontazione trimestrale (modulo `monitoraggio`) vive nello stesso
processo di PICUS. Un export pesante (ZIP di tutte le schede, totali in Excel)
consuma memoria e CPU dello stesso processo che serve la coda del Banco, e la
Rendicontazione non si può rilasciare né riavviare da sola. ADR-001 la indica
già come primo candidato a servizio separato. Il corso chiede di renderla un
microservizio con i pattern relativi.

Vincoli: comportamento e risultati identici per Banco, OPT e operatori; dati
esistenti conservati; una sola VPS con Docker Compose; ritorno al monolite
possibile in ogni momento. Scenari di qualità: QS-03 (coda del Banco p95 < 2 s,
invii p95 < 3 s, errori < 1%).

## Decisione

La Rendicontazione diventa il servizio `picus-rendicontazione` (progetto Maven
`rendicontazione/`, porta 8081), con PICUS davanti come gateway.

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

- **Database per servizio.** Database `rendicontazione` con ruolo proprio nello
  stesso container PostgreSQL. Il modello delle schede della V71 e delle finestre della V79 si estende alle figure professionali (V89 in PICUS e V3 in Rendicontazione). Nessuna
  chiave esterna verso gli account.
- **Replica dei compilatori.** Il servizio tiene una copia di nomi, ruoli e stati
  degli OPT e degli operatori: fotografia iniziale da `/interno/compilatori`,
  poi evento `AccountAggiornato` con la fotografia completa dell'account
  (event-carried state transfer, si scarta una sequenza vecchia).
- **Outbox transazionale** in entrambi i processi, relay con `for update skip
  locked` e conferme del broker; **consumatore idempotente** (tabella dei
  messaggi ricevuti). Exchange `picus.eventi` (topic), DLX `picus.eventi.dlx`,
  5 consegne poi DLQ.
- **Chiamate sincrone solo dove serve una risposta ora:** anagrafica
  dell'operatore all'apertura del modulo e all'invio, elenco degli operatori
  attivi per la regola del trimestre completo. Timeout, un nuovo tentativo e
  circuit breaker; se Utenze non risponde l'invio dà 503 e il quadro mostra
  «In attesa di verifica».
- **HTTP e non gRPC**, a differenza di quanto previsto in ADR-001: le API del
  browser esistono già in HTTP/JSON e il gateway le inoltra senza tradurle.
- **Gateway.** PICUS autentica il browser, toglie cookie e intestazioni interne,
  aggiunge un JWT EdDSA di 60 secondi (chiave in `PICUS_CHIAVE_INTERNA`, JWKS su
  `/interno/jwks.json`) e inoltra in streaming. Circuit breaker Resilience4j;
  con il servizio giù il browser riceve 503 e PICUS resta sano.
- **Avvisi del Banco.** Il servizio pubblica `TrimestreCompletato` e
  `TrimestreRiaperto` con un `progressivo`; PICUS registra l'avviso solo se il
  progressivo è nuovo (V84), così non ci sono doppioni né avvisi superati.
- **Interruttore** `PICUS_RENDICONTAZIONE_REMOTA` (predefinito `false`): spento,
  PICUS usa il codice locale. Si cambia con le scritture sospese
  (`PICUS_RENDICONTAZIONE_SCRITTURE_SOSPESE`) e gli script di copia e di ritorno
  dei dati: la copia fa ripartire la completezza di ogni trimestre dall'ultimo
  passaggio annunciato da PICUS, lascia da verificare quelli senza un
  completamento annunciato e finisce quando il lavoro periodico del servizio li
  ha verificati; il ritorno controlla conflitti e coincidenza prima del commit e
  marca gli eventi come inviati solo dopo.
- **Osservabilità.** Sonda `/actuator/rendicontazione` per la pagina di stato
  (429 se il messaggio più vecchio non ancora gestito ha 2 minuti o se ci sono
  messaggi scartati), readiness senza broker, log ECS, tracce OpenTelemetry con `traceparent`
  propagato dal gateway e negli eventi.
- **Nessuna saga.** Ogni operazione scrive in un solo database; i passi che
  seguono (avvisi, segnali SSE) sono eventi ripetibili.

Alternative scartate:

| Opzione | Perché no |
| --- | --- |
| Monolite con export limitati | Risolve il carico degli export (le sue parti sono comprese qui) ma non dà rilascio né guasti separati e non soddisfa il requisito del corso |
| Servizio di sola lettura via gRPC | Due processi sullo stesso schema, scritture ancora nel monolite, nessun isolamento dei dati |
| Kafka | Troppo per il volume di eventi di PICUS; RabbitMQ basta e pesa meno sulla VPS |

## Conseguenze

- Positive: la Rendicontazione si rilascia e si riavvia da sola; un export
  pesante o un guasto non rallenta richieste e comunicazioni; la pagina di stato
  mostra un segnale vero; i confini diventano verificabili anche a runtime.
- Negative: due container in più (servizio e broker) e un secondo database da
  salvare (`scripts/db/backup.sh` esteso); consistenza eventuale di nomi e
  avvisi, di pochi secondi; un salto di rete in più per le chiamate del
  monitoraggio.
- Differenze ammesse rispetto al monolite: `anagraficaDisponibile` nel modulo,
  503 all'invio senza Utenze, 409 con la scheda già registrata, PUT idempotente,
  al massimo 2 export in parallelo (503 con `Retry-After: 10`),
  `verificaCompletezza` nel quadro del Banco. Il test di parità
  (`src/test/java/it/unina/picus/parita/`) controlla che tutto il resto, file
  scaricati compresi, sia identico.
- Lavoro che resta: rimuovere il codice locale e le tabelle `monitoraggio_*`
  dopo la review e dopo la prima chiusura trimestrale reale; aggiornare ADR-001.
