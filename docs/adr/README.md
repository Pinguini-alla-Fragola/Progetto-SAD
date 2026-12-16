# Registro delle decisioni

Ogni scheda spiega una scelta di progetto, il motivo e le conseguenze.
Il registro comprende 21 ADR accettati e un’alternativa scartata.

- **Struttura e accesso.** Gli ADR 001–003 e 011 descrivono i moduli, le richieste, i permessi e gli aggiornamenti. Le [viste tecniche](../architecture/README.md#diagrammi) mostrano come collaborano i moduli.
- **Rendicontazione.** L’[ADR-014](ADR-014-rendicontazione-servizio-separato.md) descrive i due percorsi disponibili. Il gateway usa HTTP e il servizio scambia eventi tramite RabbitMQ. L’[ADR-019](ADR-019-riepilogo-trimestrale-grpc.md) conserva l’alternativa gRPC scartata, indicata come ADR-012 nella versione 0.13 del PDF.
- **Assistenti AI.** L’[ADR-022](ADR-022-assistenti-ai-mcp.md) tratta accessi, dati e conferme. Gli [scenari di qualità](../quality-scenarios/README.md) indicano come verificarli.

Il [documento di progetto](../Documentazione_SAD_2026.pdf) riassume le decisioni in A8 e raccoglie le viste tecniche in D3.

| ADR | Decisione | Stato |
| --- | --- | --- |
| [ADR-001](ADR-001-monolite-modulare-mvc.md) | Architettura modulare dell’applicazione | Accettato |
| [ADR-002](ADR-002-ciclo-di-vita-richiesta.md) | Gestione del ciclo di vita delle richieste | Accettato |
| [ADR-003](ADR-003-isolamento-e-validazione-richieste.md) | Controllo degli accessi e dei dati delle richieste | Accettato |
| [ADR-004](ADR-004-comuni-limitrofi.md) | Utilizzo di un catalogo territoriale basato sui dati ISTAT | Accettato |
| [ADR-005](ADR-005-destinatari-e-riscontri-comunicazioni.md) | Gestione dei destinatari e delle conferme di lettura | Accettato |
| [ADR-006](ADR-006-figure-professionali.md) | Gestione delle figure professionali degli operatori | Accettato |
| [ADR-007](ADR-007-schede-trimestrali-e-riepiloghi.md) | Gestione delle schede trimestrali e dei riepiloghi | Accettato |
| [ADR-008](ADR-008-chiusura-sessioni-revoca-password.md) | Interruzione delle sessioni dopo la revoca o il cambio di password | Accettato |
| [ADR-009](ADR-009-inviti-dopo-importazione-opt.md) | Invio automatico degli inviti dopo l’importazione delle OPT | Accettato |
| [ADR-010](ADR-010-coordinate-sede-opt.md) | Localizzazione delle sedi delle OPT | Accettato |
| [ADR-011](ADR-011-aggiornamenti-sse.md) | Aggiornamento automatico delle informazioni | Accettato |
| [ADR-012](ADR-012-app-desktop-e-mobile.md) | Applicazioni desktop e mobile basate sulla webapp | Accettato |
| [ADR-013](ADR-013-resta-connesso-sul-dispositivo.md) | Accesso persistente sui dispositivi personali | Accettato |
| [ADR-014](ADR-014-rendicontazione-servizio-separato.md) | Separazione del servizio di Rendicontazione | Accettato |
| [ADR-015](ADR-015-servizio-stato-indipendente.md) | Servizio indipendente per lo stato del sistema | Accettato |
| [ADR-016](ADR-016-contratti-http-ed-elenchi.md) | Gestione delle richieste HTTP e degli elenchi sul server | Accettato |
| [ADR-017](ADR-017-distribuzione-demo-e-integrita-release.md) | Distribuzione controllata dell’applicazione | Accettato |
| [ADR-018](ADR-018-verifiche-automatiche-stack.md) | Verifica automatica della qualità del software | Accettato |
| [ADR-019](ADR-019-riepilogo-trimestrale-grpc.md) | Comunicazione tramite gRPC per il riepilogo trimestrale | Scartato |
| [ADR-020](ADR-020-accesso-con-passkey.md) | Autenticazione tramite passkey | Accettato |
| [ADR-021](ADR-021-oscuramento-locale-dati-personali.md) | Oscuramento dei dati personali prima del salvataggio | Accettato |
| [ADR-022](ADR-022-assistenti-ai-mcp.md) | Integrazione degli assistenti AI tramite MCP | Accettato |
