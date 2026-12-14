# Scenari di qualità

Gli scenari di qualità descrivono come PICUS dovrebbe comportarsi in situazioni concrete.
Ogni scheda indica la risposta attesa e come verificarla.
Le priorità in tabella sono quelle proposte dal team.

Le [evidenze di verifica](verifiche-architettura.md) distinguono i risultati
ottenuti sul monolite del 7 dicembre dai criteri proposti per l’alternativa gRPC.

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
| [QS-15 Un assistente AI non riceve dati personali](QS-15-privacy-assistenti.md) | Privacy | P1 |
| [QS-16 Un’azione preparata da un assistente AI parte solo con la conferma della persona](QS-16-azioni-assistenti.md) | Sicurezza | P1 |
| [QS-17 Un assistente AI resta nel perimetro del suo account](QS-17-isolamento-assistenti.md) | Sicurezza | P1 |
| [QS-18 Gli assistenti AI non rallentano la coda del Banco](QS-18-carico-assistenti.md) | Performance | P2 |
| [QS-19 Il Banco spegne gli assistenti AI di un ruolo](QS-19-spegnimento-assistenti.md) | Disponibilità | P2 |
| [QS-20 Ogni chiamata di un assistente AI resta nel registro](QS-20-registro-assistenti.md) | Tracciabilità | P2 |
