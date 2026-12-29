# ADR-014 · Separazione del servizio di Rendicontazione

- **Stato** Accettato
- **Data di registrazione** 2026-12-12
- **Riferimenti** [ADR-001](ADR-001-monolite-modulare-mvc.md) · [ADR-011](ADR-011-aggiornamenti-sse.md) · [Esercizio](../altro/esercizio-e-privacy.md) · [ADR-019](ADR-019-riepilogo-trimestrale-grpc.md) · [Verifiche di architettura](../quality-scenarios/verifiche-architettura.md)

## Problema

La gestione delle schede trimestrali e la produzione dei riepiloghi possono richiedere molte risorse, soprattutto durante i periodi di maggiore attività, rallentando le altre funzionalità di PICUS.

## Decisione

PICUS permette di gestire la Rendicontazione attraverso due configurazioni.

| Configurazione | Funzionamento |
| --- | --- |
| Locale | La Rendicontazione è gestita dal modulo Monitoraggio dell’applicazione principale. È la configurazione predefinita. |
| Separata | La Rendicontazione è gestita da un microservizio Spring Boot con un proprio database PostgreSQL. |

Nella configurazione separata, un gateway interno alla webapp inoltra le richieste al microservizio tramite **HTTP**. I servizi utilizzano **RabbitMQ** per scambiarsi gli eventi necessari.

L’interfaccia utilizzata da Banco, OPT e operatori rimane invariata.

## Conseguenze

Nella configurazione separata la Rendicontazione può essere aggiornata e riavviata indipendentemente dall’applicazione principale.

Un’interruzione del microservizio rende temporaneamente indisponibili le funzionalità di rendicontazione. Le altre attività di PICUS possono proseguire. Questa scelta richiede inoltre la gestione di più servizi e della loro comunicazione.

Finché esistono entrambe le configurazioni, le regole delle schede, l’esportazione e i modelli Excel sono presenti in due copie e ogni correzione va fatta in entrambe. La CI le confronta e si ferma se divergono; le differenze volute sono elencate in [copie-diverse.txt](../../scripts/rendicontazione/copie-diverse.txt).
