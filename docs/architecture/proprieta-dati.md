# Proprietà dei dati e dipendenze tra moduli

I sei moduli del monolite scrivono nello stesso database PostgreSQL. Il proprietario di un dato è il modulo che ne applica le regole e ne aggiorna il valore. La ricostruzione delle 57 migrazioni fino alla V65 su PostgreSQL 17 dà **37 tabelle applicative, 255 colonne e 46 chiavi esterne**. Il conteggio esclude la tabella di servizio di Flyway. [Schema generale](diagrams/schema-er/PICUS-Schema-ER.svg) · [Migrazioni comuni](../../src/main/resources/db/migration) · [Migrazioni specifiche di PostgreSQL](../../src/main/resources/db/postgresql)

## Scritture e letture

| Proprietario | Dati e responsabilità di scrittura | Chi li usa e per quale operazione |
|---|---|---|
| [Utenze · 10 tabelle](diagrams/schema-er/PICUS-Schema-ER-utenze.svg) | Gestisce account, stato e versione delle credenziali, preferenza di tema, passkey e identificativo WebAuthn, token, coda inviti, profili, referente e foto OPT, abilitazioni degli operatori. | Catalogo verifica profili e abilitazioni. Richieste usa identità, nomi, revoca e scadenza dei dati. Comunicazioni risolve destinatari e recapiti attivi, Monitoraggio verifica la platea degli operatori e Registro risolve i nomi per la pagina del Banco. |
| [Catalogo · 5 tabelle](diagrams/schema-er/PICUS-Schema-ER-catalogo.svg) | Gestisce misure, comuni, adiacenze, offerte e fasce di disponibilità delle OPT. | Utenze valida i riferimenti territoriali e le misure degli operatori. Richieste verifica misura e compatibilità di un erogatore. Monitoraggio controlla il riferimento alla misura dei conteggi. |
| [Richieste · 7 tabelle](diagrams/schema-er/PICUS-Schema-ER-richieste.svg) | Gestisce pratica, accordo, istante dell’esito corrente, proposte e assensi, contatti, storico, annullamenti da revoca, impostazioni di oscuramento e ritentativi. | Comunicazioni verifica pratica e destinatario degli avvisi collegati a un contatto. L’archivio del Banco legge le pratiche concluse e applica il limite di conservazione ottenuto da Utenze. |
| [Comunicazioni · 5 tabelle](diagrams/schema-er/PICUS-Schema-ER-comunicazioni.svg) | Conserva testo e allegati, destinatari al momento dell’invio, primi riscontri, avvisi personali, data di lettura e coda dei recapiti email. | Richieste chiede una notifica quando registra contatti, esiti o proposte. Monitoraggio chiede l’avviso di completamento delle schede. Il Banco consulta riscontri e consegne. |
| [Monitoraggio · 9 tabelle](diagrams/schema-er/PICUS-Schema-ER-monitoraggio.svg) | Gestisce schede e loro rettifiche, conteggi OPT, categorie e versioni pubblicate per trimestre, finestre di correzione e riepiloghi calcolati. | Il Banco consulta i totali e configura le regole, le OPT e gli operatori rendicontano secondo il ruolo. La notifica di completamento registra anno e trimestre nel modulo Comunicazioni. |
| [Registro · 1 tabella](diagrams/schema-er/PICUS-Schema-ER-registro.svg) | Registra gli esiti dei comandi riconosciuti, anche se respinti. Il trigger impedisce gli aggiornamenti delle voci. Il processo di conservazione elimina le righe scadute. | Il Banco consulta per periodo, operazione, esito, ruolo e account. I nomi visualizzati sono letti in blocco da Utenze. L’identificativo dell’account nella voce è storico e privo di FK. |

## Relazioni tra proprietari

Ogni riga indica il modulo che contiene le FK. I numeri contano i vincoli fisici, ciascuna chiave composta vale una relazione. Le viste di dettaglio mostrano le colonne locali del vincolo. I due estremi della linea indicano la cardinalità. Il cerchio indica la possibilità di zero, la barra uno e la biforcazione molti. Le etichette `PK`, `FK` e `UK` identificano rispettivamente la chiave primaria, una colonna che partecipa a una chiave esterna e l’unicità di una singola colonna. Per l’email, `UK lower` indica l’indice univoco sul valore in minuscolo. Gli indici univoci composti e parziali sono definiti nelle migrazioni.

| Modulo che contiene il riferimento | FK interne | FK verso altri proprietari |
|---|---:|---|
| Utenze | 9 | 3 verso Catalogo, per comune dei due profili e misura dell’operatore. |
| Catalogo | 4 | 1 verso Utenze, per il profilo OPT titolare dell’offerta. |
| Richieste | 3 | 8 verso Utenze e 2 verso Catalogo, per titolarità, erogatore, attori, impostazione privacy, ritenti, misura e comune. |
| Comunicazioni | 4 | 3 verso Utenze per mittente e destinatari, 2 verso Richieste per pratica e riferimenti del contatto. |
| Monitoraggio | 4 | 2 verso i profili Utenze e 1 verso la misura di Catalogo. |
| Registro | 0 | 0. |

**Richieste e Catalogo.** Una misura attiva viene bloccata in lettura fino al commit dell’invio. Per l’assegnazione il controllo di compatibilità può bloccare anche profilo, offerta e adiacenza. Una separazione dei database richiederebbe una regola esplicita per la concorrenza fra queste operazioni e la disattivazione di una misura o la revoca dell’erogatore. [Selezione misure](../../src/main/java/it/unina/picus/catalogo/interno/applicazione/ServizioSelezioneMisure.java) · [Compatibilità](../../src/main/java/it/unina/picus/catalogo/interno/applicazione/ServizioRicercaErogatori.java)

**Richieste e Comunicazioni.** La FK composta `(contatto_id, richiesta_id, destinatario_id)` deve corrispondere a `(id, richiesta_id, erogatore_id)` del contatto quando i tre valori sono presenti. Il servizio avvisi verifica i riferimenti tramite la porta fornita da Richieste. Gli avvisi di proposta o assenso identificano la pratica, i tipi riferiti a comunicazioni identificano la comunicazione e quelli di completamento identificano il trimestre. Il tipo determina i campi obbligatori. [Porta dei destinatari](../../src/main/java/it/unina/picus/richieste/interno/applicazione/DestinatariDisponibilita.java) · [V13](../../src/main/resources/db/migration/V13__integrita_avvisi_disponibilita.sql) · [V65](../../src/main/resources/db/migration/V65__notifiche_proposte_appuntamento.sql)

**Monitoraggio e Comunicazioni.** L’invio di una scheda blocca il trimestre, confronta gli operatori che hanno inviato con quelli attivi secondo Utenze e, se tutti hanno completato l’invio, registra l’avviso al Banco nella stessa transazione. In Comunicazioni l’unicità per anno, trimestre e destinatario evita una seconda notifica di completamento alla stessa persona. La regola opera tra moduli anche in assenza di una FK verso Monitoraggio. [Invio scheda](../../src/main/java/it/unina/picus/monitoraggio/interno/applicazione/InvioSchedaOperatore.java) · [V54](../../src/main/resources/db/migration/V54__centro_notifiche.sql)

## Revoca di un erogatore

1. Utenze blocca l’account, lo pone in stato `REVOCATO`, registra l’istante, invalida i token attivi di attivazione e recupero e rimuove le passkey. L’identificativo opaco WebAuthn dell’utente resta. La verifica della sessione legge lo stato corrente a ogni richiesta protetta. [Revoca](../../src/main/java/it/unina/picus/utenze/interno/applicazione/ServizioAmministrazioneUtenze.java) · [Controllo sessione](../../src/main/java/it/unina/picus/utenze/web/VerificaSessioneFilter.java)
2. Nella stessa transazione Richieste accoda l’account in `richieste_annullamenti_revoca`. Dopo il commit apre una nuova transazione e annulla le pratiche ancora *In programmazione* o *Confermate* assegnate all’erogatore. Registra transizioni e avvisi. Se un tentativo fallisce, la coda conserva il lavoro e il processo periodico lo riprende. [Gestione della coda](../../src/main/java/it/unina/picus/richieste/interno/applicazione/AnnullamentoSuRevocaUtenza.java) · [Annullamento delle pratiche](../../src/main/java/it/unina/picus/richieste/interno/applicazione/ServizioAnnullamentoRevocaErogatore.java)
3. La riattivazione mantiene lo stesso identificativo e cambia la versione delle credenziali. Il limite di conservazione ha valore predefinito di cinque anni. Una volta superato, la riattivazione registra in `dati_scaduti_fino_a` il limite da applicare ai dati precedenti. L’archivio degli esiti legge questa informazione da Utenze. Gli avvisi email verificano ancora il recapito attivo prima della consegna. [V58](../../src/main/resources/db/migration/V58__data_revoca_account.sql) · [Riattivazione](../../src/main/java/it/unina/picus/utenze/interno/applicazione/ServizioRiattivazioneUtenze.java) · [Conservazione in Richieste](../../src/main/java/it/unina/picus/richieste/interno/applicazione/ConservazioneDaUtenze.java) · [Consegna email](../../src/main/java/it/unina/picus/comunicazioni/interno/applicazione/ConsegnaAvvisiEmail.java)

## Consultazione per tabella

Ogni gruppo indica il proprietario delle scritture. La colonna dei lettori comprende sia il caso d’uso che interroga la persistenza sia i moduli che ne consumano i dati attraverso un’interfaccia. La colonna FK elenca i soli vincoli fisici **in uscita verso altri proprietari**. Il trattino vale zero. La revoca aggiorna lo stato dell’account e gli impedisce l’accesso. Prosecuzione della consegna, visibilità storica e successive riattivazioni sono specificate nelle righe interessate.

### Utenze

| Tabella | Lettori e impiego | FK verso altri moduli | Effetto della revoca |
|---|---|---|---|
| `utenze_account` | Utenze per accesso, sessioni e anagrafiche. Catalogo e Richieste per gli erogatori attivi, Comunicazioni per destinatari e recapiti, Monitoraggio per la platea, Registro per i nomi. | — | Stato `REVOCATO` e istante `revocato_il` sulla stessa riga. L’identificativo continua a risolvere i riferimenti storici. |
| `utenze_profili_opt` | Utenze per anagrafica, referente e sede. Catalogo per compatibilità e offerte, Richieste per i riferimenti territoriali e Monitoraggio per la titolarità dei conteggi. | `comune_codice → catalogo_comuni.codice` | Il profilo resta. Alla riattivazione oltre la finestra Utenze svuota sede, riferimento foto e referente, conservando i dati identificativi della struttura. |
| `utenze_foto_opt` | Utenze per mostrare la foto di profilo e distinguere la versione corrente. | — | La foto resta alla revoca ed è eliminata alla riattivazione OPT oltre la finestra. |
| `utenze_profili_operatore` | Utenze per scheda personale, Catalogo per comune e disponibilità del Centro PICUS, Monitoraggio per la titolarità delle schede. | `comune_codice → catalogo_comuni.codice` | La riga resta collegata allo storico. La ricerca di operatori attivi esclude l’account revocato. |
| `utenze_operatori_misure` | Utenze associa l’operatore alle misure. Catalogo consuma l’abilitazione per ricerca e assegnazione. | `misura_id → catalogo_misure.id` | Le associazioni restano, ma l’account revocato non soddisfa il controllo di abilitazione attiva. |
| `utenze_token_attivazione` | Utenze verifica l’attivazione, il reinvio e l’ordine dei link per account. | — | I token ancora attivi dell’account vengono invalidati. |
| `utenze_token_recupero_password` | Utenze verifica e consuma il link di recupero. | — | I token ancora attivi dell’account vengono invalidati. |
| `utenze_passkey` | Utenze verifica la credenziale pubblica WebAuthn, il contatore e le passkey gestibili dall’account. | — | Tutte le credenziali dell’account vengono rimosse nella transazione di revoca. |
| `utenze_passkey_utente` | Utenze risolve l’identificativo opaco WebAuthn associato all’account. | — | Lo `user_handle` resta anche quando l’account ha perso tutte le passkey. |
| `utenze_inviti_importazione_opt` | Il processo di consegna di Utenze prenota gli inviti CSV e controlla lo stato dell’account. | — | Al successivo tentativo di prenotazione, una riga dovuta per un account che ha lasciato lo stato di attesa viene rimossa. |

[Verifica del profilo attivo](../../src/main/java/it/unina/picus/catalogo/interno/applicazione/BloccoProfiloOpt.java) · [Dati del profilo OPT](../../src/main/java/it/unina/picus/utenze/interno/persistenza/ProfiloOptJpa.java) · [Coda inviti](../../src/main/java/it/unina/picus/utenze/interno/applicazione/CodaInvitiImportazioneOpt.java)

### Catalogo

| Tabella | Lettori e impiego | FK verso altri moduli | Effetto della revoca |
|---|---|---|---|
| `catalogo_comuni` | Catalogo per selezione e ricerca territoriale. Utenze valida e mostra i comuni, Richieste usa i comuni della pratica e della coda Banco. | — | L’elenco dei comuni conserva la stessa validità. |
| `catalogo_adiacenze` | Catalogo per gli erogatori nei comuni limitrofi. Richieste usa il risultato nel coordinamento. | — | Restano i collegamenti geografici. L’erogatore revocato viene escluso dal controllo sul profilo. |
| `catalogo_misure` | Catalogo per gestione e offerte, Utenze per abilitazioni, Richieste per invio e verifica della misura, Monitoraggio per conteggi per misura. | — | Il catalogo delle misure conserva la stessa validità. |
| `catalogo_offerte_opt` | Catalogo per gestione dell’offerta, Richieste per la compatibilità della OPT candidata. | `opt_id → utenze_profili_opt.account_id` | L’offerta resta associata al profilo. Una OPT revocata è esclusa dalla ricerca dei candidati attivi e dal controllo alla conferma. |
| `catalogo_fasce_offerta` | Catalogo per le disponibilità dichiarate e Richieste per le fasce indicative dell’accordo. | — | Le fasce seguono la riga dell’offerta. La revoca dell’account conserva tale riga e le relative fasce. |

[Ricerca e blocco della compatibilità](../../src/main/java/it/unina/picus/catalogo/interno/applicazione/ServizioRicercaErogatori.java) · [Relazione tra fasce e offerta](../../src/main/resources/db/migration/V49__fasce_offerta_opt.sql)

### Richieste

| Tabella | Lettori e impiego | FK verso altri moduli | Effetto della revoca |
|---|---|---|---|
| `richieste` | Richieste per liste, dettaglio, accordo e archivio esiti. Comunicazioni riceve i riferimenti necessari per gli avvisi. | `titolare_id → utenze_profili_opt.account_id`, `misura_id → catalogo_misure.id`, `comune_codice → catalogo_comuni.codice`, `erogatore_id → utenze_account.id` | L’annullamento automatico riguarda le pratiche assegnate all’erogatore revocato negli stati *In programmazione* o *Confermata*. Il ruolo di sola OPT titolare non attiva questo annullamento. L’archivio applica la scadenza dei dati della titolare. |
| `richieste_contatti_disponibilita` | Richieste per interpello, risposta, ritiro e assegnazione. Comunicazioni verifica il destinatario di un contatto tramite la porta di Richieste. | `erogatore_id → utenze_account.id` | I contatti restano riferibili alla pratica e all’erogatore. La compatibilità per una nuova assegnazione richiede un account attivo. |
| `richieste_proposte` | Richieste per proposta corrente, storico e assenso alla data. | `autore_id → utenze_account.id`, `accettata_da → utenze_account.id` | Le proposte e gli assensi storici restano. Il servizio applica i controlli di stato della pratica per ulteriori comandi. |
| `richieste_transizioni` | Richieste per cronologia della pratica. | `attore_id → utenze_account.id` | Per ciascuna pratica annullata viene aggiunta la transizione automatica con attore assente. Le transizioni precedenti restano. |
| `richieste_annullamenti_revoca` | Il processo di ripresa di Richieste cerca gli erogatori per cui deve ancora completare l’annullamento. | — | Riga registrata nella transazione della revoca, rimossa quando il lavoro termina. In caso di errore il lavoro viene riprogrammato. |
| `richieste_impostazioni_privacy` | Richieste legge la scelta del Banco sull’oscuramento, anche durante il controllo prima del commit. | `aggiornata_da → utenze_account.id` | Conserva impostazione e riferimento all’autore. Il comportamento SQL `ON DELETE SET NULL` riguarda una cancellazione fisica. |
| `richieste_invii_rifiutati` | Richieste riconosce i riferimenti di invio chiusi da un rifiuto certo. | `titolare_id → utenze_profili_opt.account_id` | Il profilo resta e il riferimento continua a impedire il riuso dello stesso invio. |

[Proposte di appuntamento](../../src/main/java/it/unina/picus/richieste/interno/applicazione/ServizioProposteAppuntamento.java) · [Ritenti rifiutati](../../src/main/resources/db/migration/V50__ritenti_invio_oscurato.sql) · [Impostazione privacy](../../src/main/resources/db/migration/V51__impostazioni_privacy_richieste.sql)

### Comunicazioni

| Tabella | Lettori e impiego | FK verso altri moduli | Effetto della revoca |
|---|---|---|---|
| `comunicazioni` | Comunicazioni mostra al Banco lo storico degli invii e a ciascun destinatario i messaggi ricevuti. | `mittente_id → utenze_account.id` | La comunicazione inviata rimane nello storico. |
| `comunicazioni_allegati` | Comunicazioni autorizza il download per il messaggio di appartenenza. | — | Gli allegati restano associati al messaggio, con accesso subordinato a sessione e permessi correnti. |
| `comunicazioni_destinatari` | Comunicazioni consulta destinatari e prima conferma esplicita, anche per individuare chi deve ancora rispondere. | `destinatario_id → utenze_account.id` | Si conservano la platea registrata all’invio e i riscontri già avvenuti. |
| `comunicazioni_avvisi_operativi` | Comunicazioni mostra avvisi personali, contatore e stato di lettura. Richieste e Monitoraggio chiedono la registrazione di avvisi di dominio. | `destinatario_id → utenze_account.id`, `richiesta_id → richieste.id`, `(contatto_id, richiesta_id, destinatario_id) → richieste_contatti_disponibilita.(id, richiesta_id, erogatore_id)` | Si aggiungono gli avvisi di annullamento dovuti alla revoca. Gli avvisi già presenti restano associati al destinatario. |
| `comunicazioni_avvisi_email` | Il processo di consegna prenota e aggiorna gli avvisi. Il Banco consulta gli esiti e ripete le consegne ammesse. | — | Prima della spedizione viene risolto il recapito attivo. Per un destinatario ormai inattivo l’esito diventa `DESTINATARIO_NON_ATTIVO`. |

[Destinatari e riscontri](../adr/ADR-005-destinatari-e-riscontri-comunicazioni.md) · [Consegna degli avvisi](../../src/main/java/it/unina/picus/comunicazioni/interno/applicazione/ConsegnaAvvisiEmail.java)

### Monitoraggio

| Tabella | Lettori e impiego | FK verso altri moduli | Effetto della revoca |
|---|---|---|---|
| `monitoraggio_schede_operatore` | Monitoraggio per dettaglio, rettifica e riepilogo delle schede accettate. | `operatore_id → utenze_profili_operatore.account_id` | Le schede restano associate all’operatore. Alla verifica di completamento del trimestre vengono considerati gli account operatore attualmente attivi. |
| `monitoraggio_conteggi_scheda` | Monitoraggio ricostruisce le voci della scheda e ne calcola i totali. | — | I valori restano con la scheda. |
| `monitoraggio_conteggi_opt` | Monitoraggio per il dettaglio OPT e il cumulativo del Banco per periodo, misura e voce. | `opt_id → utenze_profili_opt.account_id`, `misura_id → catalogo_misure.id` | I valori già dichiarati restano associati alla OPT. La revoca impedisce nuovi invii con l’identità revocata. |
| `monitoraggio_versioni_categorie` | Monitoraggio per bozze, pubblicazione e risoluzione della versione valida per il periodo. | — | Le versioni storiche conservano validità per i rispettivi trimestri. |
| `monitoraggio_voci_versione_categorie` | Monitoraggio per codici, descrizioni e ordine delle voci di ogni versione. | — | Le voci della versione restano disponibili per dichiarazioni e riepiloghi storici. |
| `monitoraggio_configurazioni_trimestre` | Monitoraggio risolve la versione applicabile al tracciato nel trimestre. | — | Restano le associazioni già pubblicate. |
| `monitoraggio_configurazione` | Monitoraggio e Banco leggono revisione e finestra di correzione dei conteggi OPT. | — | Le regole di periodo continuano a valere per gli account abilitati. |
| `monitoraggio_rettifiche_schede` | Monitoraggio e Banco leggono revisione e finestra di rettifica delle schede operatore. | — | Le regole di rettifica continuano a valere per gli account abilitati. |
| `monitoraggio_categorie` | La migrazione V31 ha usato le categorie iniziali per costruire la versione storica delle voci OPT. I percorsi di invio correnti risolvono la versione del trimestre. | — | Il repertorio iniziale resta nel database. |

[Conteggi per OPT e periodo](../../src/main/java/it/unina/picus/monitoraggio/interno/applicazione/MonitoraggioOptService.java) · [Migrazione delle categorie](../../src/main/resources/db/migration/V31__configurazione_tm_opt_01.sql) · [Rettifiche delle schede](../../src/main/resources/db/migration/V60__rettifiche_schede_operatore.sql)

### Registro

| Tabella | Lettori e impiego | FK verso altri moduli | Effetto della revoca |
|---|---|---|---|
| `registro_operazioni` | Registro consente al Banco di interrogare le operazioni, incluse quelle negate. Il processo di conservazione individua le righe scadute. | — | Il comando di revoca è tracciato. Le voci già registrate conservano identificativo e ruolo dell’attore, con il proprio periodo di conservazione. |

[Operazioni di Utenze tracciate](../../src/main/java/it/unina/picus/utenze/web/OperazioniTracciateUtenze.java) · [Schema del registro](../../src/main/resources/db/migration/V55__registro_operazioni.sql)
