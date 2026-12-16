# Scenari di qualità

Gli scenari di qualità descrivono come PICUS dovrebbe comportarsi in situazioni concrete.
Ogni scheda indica la risposta attesa e come verificarla.
Le priorità in tabella sono quelle proposte dal team.

Le [evidenze di verifica](verifiche-architettura.md) riportano le condizioni e i risultati delle prove sul monolite e sugli assistenti AI. Le prove del contratto gRPC riguardano un’alternativa scartata.

| Scenario | Area | Priorità proposta |
| --- | --- | --- |
| [QS-01A Consultazione non autorizzata di una richiesta](QS-01A-consultazione-richieste.md) | Sicurezza | P1 |
| [QS-01B Annullamento non autorizzato di una richiesta confermata](QS-01B-annullamento-richieste.md) | Sicurezza | P1 |
| [QS-01C Revoca di un account con sessione già aperta](QS-01C-revoca-sessione.md) | Sicurezza | P1 |
| [QS-02A Esclusione degli identificativi degli assistiti dalle richieste](QS-02A-identificativi-assistiti.md) | Privacy | P1 |
| [QS-02B Visibilità dei dati dell’operatore nel dettaglio della richiesta](QS-02B-visibilita-dati-operatore.md) | Privacy | P1 |
| [QS-03 Consultazione delle richieste durante il picco trimestrale](QS-03-performance.md) | Performance | P2 |
| [QS-04A Inviare una richiesta da smartphone](QS-04A-invio-richiesta-smartphone.md) | Usabilità | P1 |
| [QS-04B Ritrovare i dettagli di un appuntamento da smartphone](QS-04B-dettagli-appuntamento-smartphone.md) | Usabilità | P1 |
| [QS-04C Rispondere a una richiesta di disponibilità da smartphone](QS-04C-risposta-disponibilita-smartphone.md) | Usabilità | P1 |
| [QS-05A Ripristino dopo il fermo dell’applicazione](QS-05A-ripristino-applicazione.md) | Disponibilità | P2 |
| [QS-05B Ripristino da backup dopo la perdita del database](QS-05B-ripristino-da-backup.md) | Disponibilità | P2 |
| [QS-06 Aggiornamento del catalogo senza rilascio software](QS-06-modificabilita.md) | Modificabilità | P2 |
| [QS-07 Ripetere un invio dopo un’interruzione della connessione](QS-07-ritentativo-invio.md) | Affidabilità | P2 |

## Assistenti AI

[ADR-022](../adr/ADR-022-assistenti-ai-mcp.md) descrive i permessi, le conferme richieste e i limiti delle chiamate.

| Scenario | Area | Priorità proposta |
| --- | --- | --- |
| [QS-8A Dati visibili agli assistenti AI](QS-8A-privacy-assistenti.md) | Privacy | P1 |
| [QS-8B Conferma delle azioni preparate dagli assistenti AI](QS-8B-azioni-assistenti.md) | Sicurezza | P1 |
| [QS-8C Isolamento degli assistenti AI tra account](QS-8C-isolamento-assistenti.md) | Sicurezza | P1 |
| [QS-8D Tempi della coda del Banco con gli assistenti AI attivi](QS-8D-carico-assistenti.md) | Performance | P2 |
| [QS-8E Disattivazione degli assistenti AI per ruolo o per client](QS-8E-spegnimento-assistenti.md) | Disponibilità | P2 |
| [QS-8F Tracciabilità delle operazioni degli assistenti AI](QS-8F-registro-assistenti.md) | Tracciabilità | P2 |

Nelle migrazioni già applicate e nei verbali precedenti, le sigle da QS-15 a QS-20 corrispondono, nello stesso ordine, a QS-8A, QS-8B, QS-8C, QS-8D, QS-8E e QS-8F.
