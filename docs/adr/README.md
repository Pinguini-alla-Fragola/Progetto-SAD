# Registro delle decisioni

Ogni scheda spiega una scelta di progetto, il motivo e le conseguenze.
Lo stato indica la decisione del team. Una proposta può già avere codice
e prove, come nel caso della Rendicontazione.

- **Struttura e accesso.** Le ADR 001–003 e 011 sono accettate. Le [viste tecniche](../architecture/README.md#diagrammi) mostrano come collaborano i moduli.
- **Rendicontazione.** La [ADR-014](ADR-014-rendicontazione-servizio-separato.md) descrive i due percorsi disponibili. Il gateway usa HTTP e il servizio scambia eventi tramite RabbitMQ. La [ADR-019](ADR-019-riepilogo-trimestrale-grpc.md) conserva l’alternativa gRPC scartata, indicata come ADR-012 nella versione 0.13 del PDF.
- **Assistenti AI.** La [ADR-022](ADR-022-assistenti-ai-mcp.md) tratta accessi, dati e conferme. Gli [scenari QS-8A–QS-8F](../quality-scenarios/README.md) indicano come verificarli.

Il [documento di progetto](../Documentazione_SAD_2026.pdf) riassume le decisioni in A8 e raccoglie le viste tecniche in D3.

| ADR | Decisione | Stato |
| --- | --- | --- |
| [ADR-001](ADR-001-monolite-modulare-mvc.md) | Una webapp Spring Boot suddivisa in moduli | Accettata |
| [ADR-002](ADR-002-ciclo-di-vita-richiesta.md) | Un solo stato per la richiesta e il suo appuntamento | Accettata |
| [ADR-003](ADR-003-isolamento-e-validazione-richieste.md) | Chi può vedere una richiesta e quali dati può inviare | Accettata |
| [ADR-004](ADR-004-comuni-limitrofi.md) | Come PICUS decide quali comuni sono limitrofi | Proposta |
| [ADR-005](ADR-005-destinatari-e-riscontri-comunicazioni.md) | Salvare i destinatari quando parte una comunicazione | Proposta |
| [ADR-006](ADR-006-versioni-categorie-per-trimestre.md) | Le categorie trimestrali prima e dopo la migrazione V71 | Proposta |
| [ADR-007](ADR-007-conteggi-trimestrali-e-cumulativi.md) | Dai conteggi per misura alla scheda trimestrale | Proposta |
| [ADR-008](ADR-008-chiusura-sessioni-revoca-password.md) | Chiudere le sessioni dopo una revoca o un cambio password | Proposta |
| [ADR-009](ADR-009-inviti-dopo-importazione-opt.md) | Spedire gli inviti dopo l’importazione delle OPT | Proposta |
| [ADR-010](ADR-010-coordinate-sede-opt.md) | Scegliere la sede della OPT tra gli indirizzi suggeriti da Photon | Proposta |
| [ADR-011](ADR-011-aggiornamenti-sse.md) | Avvisare i browser con un flusso di eventi | Accettata |
| [ADR-012](ADR-012-app-desktop-e-mobile.md) | App desktop e mobile che aprono il sito di PICUS | Proposta |
| [ADR-013](ADR-013-resta-connesso-sul-dispositivo.md) | Restare connessi sul dispositivo personale | Proposta |
| [ADR-014](ADR-014-rendicontazione-servizio-separato.md) | La Rendicontazione diventa un servizio separato | Proposta |
| [ADR-015](ADR-015-servizio-stato-indipendente.md) | Pubblicare lo stato da un servizio indipendente da PICUS | Proposta |
| [ADR-016](ADR-016-contratti-http-ed-elenchi.md) | Uniformare i contratti HTTP e interrogare gli elenchi sul server | Proposta |
| [ADR-017](ADR-017-distribuzione-demo-e-integrita-release.md) | Verificare il commit e approvare la pubblicazione della demo | Proposta |
| [ADR-018](ADR-018-verifiche-automatiche-stack.md) | Verificare persistenza, sicurezza e copertura nella CI | Proposta |
| [ADR-019](ADR-019-riepilogo-trimestrale-grpc.md) | Riepilogo trimestrale del Banco via gRPC | Alternativa scartata in ADR-014 |
| [ADR-020](ADR-020-accesso-con-passkey.md) | Autenticare gli utenti con passkey WebAuthn | Proposta |
| [ADR-021](ADR-021-oscuramento-locale-dati-personali.md) | Oscurare i dati personali prima del salvataggio | Proposta |
| [ADR-022](ADR-022-assistenti-ai-mcp.md) | Collegare gli assistenti AI a PICUS tramite MCP | Proposta |
