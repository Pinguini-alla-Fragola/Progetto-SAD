# Requisiti e modelli di analisi

Qui sono raccolti i requisiti e i modelli di analisi di PICUS. I diagrammi
mostrano il contesto, i processi attuali e quelli previsti, inclusa la gestione
degli account. I documenti di riferimento sono le [regole di accesso](regole-accessi.md)
e le [regole funzionali](regole-funzionali.md). Le domande aperte sono
raccolte nel [registro dei chiarimenti](open-questions.md).

## Come leggere i flussi

Alcune tavole descrivono le prime versioni dei processi. Per usare i diagrammi
durante il collaudo si applicano queste precisazioni.

- **IAM-24.** Dopo l’anteprima il Banco conferma il CSV. PICUS salva gli account e accoda gli inviti. La [spedizione delle email](../adr/ADR-009-inviti-dopo-importazione-opt.md) parte dopo il salvataggio e può finire dopo la visualizzazione del report.
- **IAM-26 e IAM-30.** Se la OPT o l’operatore revocato è l’erogatore assegnato, PICUS annulla le richieste *In programmazione* o *Confermate*. Registra il motivo, avvisa le parti e conserva lo storico. La ricerca rimane chiusa. La [decisione sulla revoca](open-questions.md#q-18-subentro-nelle-pratiche-dopo-revoca) riguarda l’assegnatario. Il caso della [sola OPT titolare](open-questions.md#q-22-ciclo-di-vita-da-confermare) resta aperto.
- **TOBE-01A.** Per un nucleo la OPT può indicare a quante persone serve la misura. A parità di territorio e tipo di erogatore, contano solo gli appuntamenti confermati che iniziano da ora in poi. A parità di carico si ordinano i candidati per nome e poi per identificativo. Le pratiche da fissare hanno un contatore separato.
- **TOBE-01B.** Il Banco invia la prima proposta tramite PICUS. Le parti possono accettare o fare una controproposta. Il luogo serve in presenza. A distanza il Banco inserisce il link alla conferma finale, possibile anche senza un assenso registrato. Chi annulla non riceve l’avviso. Se annulla il Banco sono esclusi tutti i suoi account. [Regole della richiesta](regole-funzionali.md#richiesta-e-accordo)
- **TOBE-02.** Ogni operatore dichiara le ore per figura professionale. Il Banco consulta ore e costi per figura. Le OPT inviano soltanto i 13 conteggi.

## Diagrammi

| Diagramma | Anteprima |
| --- | --- |
| Diagramma di contesto | ![Diagramma di contesto](diagrams/context/Context%20Diagram.png) |
| Prima bozza del contesto | ![Prima bozza del contesto](diagrams/context/DiagrammaIniziale_PICUS.png) |
| ASIS-01A · Gestione delle richieste | ![Gestione attuale delle richieste](diagrams/as-is/ASIS-01A/ASIS-01-richieste.png) |
| ASIS-01B · Rendicontazione | ![Rendicontazione attuale](diagrams/as-is/ASIS-01B/ASIS-01-rendicontazione.png) |
| TOBE-01A · Invio della richiesta e ricerca della disponibilità | ![Invio e disponibilità](diagrams/to-be/TOBE-01A/TOBE-01A-richieste-disponibilita.png) |
| TOBE-01B · Appuntamento ed esito della richiesta | ![Appuntamento ed esito](diagrams/to-be/TOBE-01B/TOBE-01B-appuntamento-esito.png) |
| TOBE-02 · Rendicontazione | ![Rendicontazione prevista](diagrams/to-be/TOBE-02/TOBE-02-rendicontazione.png) |
| IAM-24 · Caricamento delle utenze OPT da CSV | ![Caricamento da CSV](diagrams/iam/IAM-24/IAM-24-caricamento-csv-opt.png) |
| IAM-25 · Accesso | ![Accesso](diagrams/iam/IAM-25/IAM-25-accesso.png) |
| IAM-26 · Revoca dell’utenza OPT | ![Revoca utenza OPT](diagrams/iam/IAM-26/IAM-26-revoca-opt.png) |
| IAM-27 · Creazione dell’account operatore | ![Creazione account operatore](diagrams/iam/IAM-27/IAM-27-creazione-operatore.png) |
| IAM-28 · Accessi per ruolo | ![Accessi per ruolo](diagrams/iam/IAM-28/IAM-28-accessi-per-ruolo.png) |
| IAM-30 · Revoca dell’account operatore | ![Revoca account operatore](diagrams/iam/IAM-30/IAM-30-revoca-operatore.png) |
| IAM-33 · Recupero password | ![Recupero password](diagrams/iam/IAM-33/IAM-33-recupero-password.png) |
