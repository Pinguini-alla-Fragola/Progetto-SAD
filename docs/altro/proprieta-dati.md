# Proprietà dei dati e dipendenze tra moduli

Il 15 dicembre 2026 sono state applicate le migrazioni dei due database in ambienti PostgreSQL 17 isolati. La tabella riporta i dati del catalogo PostgreSQL, escluse le tabelle di servizio di Flyway. Il proprietario di un dato ne applica le regole e ne aggiorna il valore.

| Database | Migrazioni | Tabelle | Colonne | Chiavi esterne |
|---|---:|---:|---:|---:|
| [`picus`](../architecture/diagrams/schema-er/PICUS-Schema-ER.svg) | 88 fino a V96 | 48 | 349 | 57, di cui 29 tra moduli |
| [`rendicontazione`](../architecture/diagrams/schema-er/PICUS-Schema-ER-rendicontazione.svg) | 3 fino a V3 | 10 | 71 | 2, interne al servizio |

Compose ospita i due database nello stesso container PostgreSQL, con ruoli distinti. Con `PICUS_RENDICONTAZIONE_REMOTA=false`, valore predefinito, il modulo locale usa le tabelle `monitoraggio_*` di `picus`. Con l’opzione attiva, la webapp inoltra le richieste al servizio che scrive nel database `rendicontazione`. Il passaggio richiede la sospensione delle scritture e il trasferimento dei dati. [Compose](../../docker-compose.yml) · [Migrazioni di PICUS](../../src/main/resources/db/migration) · [Migrazioni PostgreSQL](../../src/main/resources/db/postgresql) · [Migrazioni del servizio](../../rendicontazione/src/main/resources/db/migration)

Rispetto alla [prova del 7 dicembre su V65](../quality-scenarios/esito-ripristino-baseline.md), V66 elimina le fasce di offerta, V71 sostituisce le vecchie tabelle dei conteggi e delle categorie con la scheda unica e V79 unifica le finestre di rettifica. Le migrazioni successive aggiungono accessi persistenti, notifiche sui dispositivi, scambio di eventi e scelta della modalità di conferma della lettura.

Alla [revisione del 15 dicembre](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/bfc68143f8f83b60ca103ffdc65c38766078c390) lo schema comprende anche i consensi, il formato dei messaggi, le figure professionali, gli orari delle offerte e gli assistenti AI. La [V92](../../src/main/resources/db/migration/V92__clic_email_comunicazioni.sql) rimuove le tabelle delle campagne e della misurazione delle aperture introdotte da V86 e V88. Il clic sul collegamento dell'email si registra al primo accesso del destinatario autenticato e resta distinto dal riscontro di lettura.

## Scritture e letture

| Proprietario | Dati e responsabilità di scrittura | Chi li usa e per quale operazione |
|---|---|---|
| [Utenze · 14 tabelle](../architecture/diagrams/schema-er/PICUS-Schema-ER-utenze.svg) | Gestisce consensi, account, stato e versione delle credenziali, preferenze di interfaccia, dispositivi connessi, token per le notifiche, passkey e identificativo WebAuthn, token, coda inviti, profili, referente e foto OPT, abilitazioni degli operatori. | Catalogo verifica profili e abilitazioni. Richieste usa identità, nomi, revoca e scadenza dei dati. Comunicazioni risolve destinatari e recapiti attivi, Monitoraggio verifica la platea degli operatori e Registro risolve i nomi per la pagina del Banco. |
| [Catalogo · 5 tabelle](../architecture/diagrams/schema-er/PICUS-Schema-ER-catalogo.svg) | Gestisce misure, comuni, adiacenze, offerte delle OPT e fasce orarie per misura. | Utenze valida i riferimenti territoriali e le misure degli operatori. Richieste verifica misura e compatibilità di un erogatore. |
| [Richieste · 8 tabelle](../architecture/diagrams/schema-er/PICUS-Schema-ER-richieste.svg) | Gestisce ultima apertura della coda, pratica, accordo, istante dell’esito corrente, proposte e assensi, contatti, storico, annullamenti da revoca, impostazioni di oscuramento e ritentativi. | Comunicazioni verifica pratica e destinatario degli avvisi collegati a un contatto. L’archivio del Banco legge le pratiche concluse e applica il limite di conservazione ottenuto da Utenze. |
| [Comunicazioni · 6 tabelle](../architecture/diagrams/schema-er/PICUS-Schema-ER-comunicazioni.svg) | Conserva testo, formato e allegati, destinatari al momento dell’invio, modalità di conferma e primi riscontri, avvisi personali, data di lettura e coda dei recapiti email con primo clic. | Richieste chiede una notifica quando registra contatti, esiti o proposte. Il completamento delle schede genera un avviso locale o un evento proveniente dal servizio. Il Banco consulta riscontri e consegne. |
| [Monitoraggio locale · 5 tabelle](../architecture/diagrams/schema-er/PICUS-Schema-ER-monitoraggio.svg) | Registra una scheda per autore e trimestre e gestisce figure, ore e finestre di rettifica per ruolo. | OPT e operatori compilano e rettificano. Il Banco consulta i totali, esporta i dati e configura le finestre. |
| [Assistenti AI · 7 tabelle](../architecture/diagrams/schema-er/PICUS-Schema-ER-agenti.svg) | Gestisce client ammessi, ruoli, collegamenti, chiavi, tentativi e proposte di azione. | Il Banco definisce le autorizzazioni. Ogni azione usa i permessi del titolare del collegamento. |
| [Registro · 1 tabella](../architecture/diagrams/schema-er/PICUS-Schema-ER-registro.svg) | Registra gli esiti dei comandi riconosciuti, anche se respinti, e delle chiamate agli strumenti MCP, comprese le letture. Il trigger impedisce gli aggiornamenti delle voci. Il processo di conservazione elimina le righe scadute. | Il Banco consulta per periodo, operazione, esito, ruolo e account. I nomi visualizzati sono letti in blocco da Utenze. Il riferimento storico all’account è privo di FK. |
| [Eventi di PICUS · 2 tabelle](../architecture/diagrams/schema-er/PICUS-Schema-ER-eventi.svg) | `shared.eventi` salva gli eventi in uscita. `rendicontazioneremota` registra i messaggi ricevuti. | Il processo di pubblicazione legge la coda. Il consumatore degli eventi di Rendicontazione riconosce le riconsegne. |
| [Servizio Rendicontazione · 10 tabelle](../architecture/diagrams/schema-er/PICUS-Schema-ER-rendicontazione.svg) | Gestisce schede, rettifiche, completezza, replica dei compilatori e messaggi nel proprio database. | Il Banco, le OPT e gli operatori accedono tramite la webapp. PICUS riceve gli eventi di completamento e riapertura. |

## Relazioni tra proprietari

Nella vista generale di `picus` ogni riquadro riporta le tabelle del modulo con le loro chiavi primarie. Per limitare gli incroci, le tabelle referenziate da altri moduli ricompaiono con il colore del proprietario. Ogni riga della matrice indica il modulo che contiene le FK. I numeri contano i vincoli fisici, ciascuna chiave composta vale una relazione. Le viste di dettaglio mostrano le colonne locali del vincolo. I due estremi della linea indicano la cardinalità. Il cerchio indica la possibilità di zero, la barra uno e la biforcazione molti. Le etichette `PK`, `FK` e `UK` identificano rispettivamente la chiave primaria, una colonna che partecipa a una chiave esterna e l’unicità di una singola colonna. Per l’email, `UK lower` indica l’indice univoco sul valore in minuscolo. Gli indici univoci composti e parziali sono definiti nelle migrazioni.

| Modulo che contiene il riferimento | FK interne | FK verso altri proprietari |
|---|---:|---|
| Utenze | 14 | 4 verso Catalogo, per comune dei due profili, altri comuni di lavoro e misura dell’operatore. |
| Catalogo | 4 | 1 verso Utenze, per il profilo OPT titolare dell’offerta. |
| Richieste | 3 | 9 verso Utenze e 2 verso Catalogo, per titolarità, erogatore, attori, apertura della coda, impostazione privacy, ritenti, misura e comune. |
| Comunicazioni | 4 | 4 verso Utenze per mittente, destinatari e autore dell’impostazione di lettura, 2 verso Richieste per pratica e riferimenti del contatto. |
| Monitoraggio locale | 2 | 1 verso Utenze per l’autore della scheda. |
| Assistenti AI | 1 | 6 verso Utenze per titolari, richiedenti e amministratori. |
| Servizio Rendicontazione | 2 | 0. Gli identificativi logici dei compilatori arrivano tramite eventi. |
| Registro ed eventi di PICUS | 0 | 0. |

**Richieste e Catalogo.** Una misura attiva viene bloccata in lettura fino al commit dell’invio. Per l’assegnazione il controllo di compatibilità può bloccare anche profilo, offerta e adiacenza. Una separazione dei database richiederebbe una regola esplicita per la concorrenza fra queste operazioni e la disattivazione di una misura o la revoca dell’erogatore. [Selezione misure](../../src/main/java/it/unina/picus/catalogo/interno/applicazione/ServizioSelezioneMisure.java) · [Compatibilità](../../src/main/java/it/unina/picus/catalogo/interno/applicazione/ServizioRicercaErogatori.java)

**Richieste e Comunicazioni.** La FK composta `(contatto_id, richiesta_id, destinatario_id)` deve corrispondere a `(id, richiesta_id, erogatore_id)` del contatto quando i tre valori sono presenti. Il servizio avvisi verifica i riferimenti tramite la porta fornita da Richieste. Gli avvisi di proposta o assenso identificano la pratica, i tipi riferiti a comunicazioni identificano la comunicazione e quelli di completamento identificano il trimestre. Il tipo determina i campi obbligatori. [Porta dei destinatari](../../src/main/java/it/unina/picus/richieste/interno/applicazione/DestinatariDisponibilita.java) · [V13](../../src/main/resources/db/migration/V13__integrita_avvisi_disponibilita.sql) · [V65](../../src/main/resources/db/migration/V65__notifiche_proposte_appuntamento.sql)

**Monitoraggio locale e Comunicazioni.** L’invio di una scheda operatore blocca il trimestre, confronta gli autori con gli operatori attivi secondo Utenze e, se tutti hanno inviato, registra l’avviso al Banco nella stessa transazione. [Verifica locale](../../src/main/java/it/unina/picus/monitoraggio/interno/applicazione/AvvisoSchedeComplete.java)

**Servizio Rendicontazione e PICUS.** Il servizio salva la scheda e marca il trimestre da verificare. Dopo il commit interroga Utenze, conta gli operatori attivi e include anche chi ha già inviato. Se la verifica fallisce, riprova ogni minuto. Il passaggio a completo o la riapertura produce un evento con progressivo. PICUS riconosce le riconsegne dall’identificativo del messaggio e scarta le transizioni già superate in base al progressivo. [Verifica del servizio](../../rendicontazione/src/main/java/it/unina/picus/rendicontazione/applicazione/VerificaCompletezza.java) · [V84](../../src/main/resources/db/migration/V84__avvisi_trimestre_progressivo.sql)

## Revoca di un erogatore

1. Utenze blocca l’account, lo pone in stato `REVOCATO`, registra l’istante, invalida i token attivi di attivazione e recupero e rimuove passkey, accessi persistenti e relativi token di notifica. L’identificativo opaco WebAuthn dell’utente resta. La verifica della sessione legge lo stato corrente a ogni richiesta protetta. [Revoca](../../src/main/java/it/unina/picus/utenze/interno/applicazione/ServizioAmministrazioneUtenze.java) · [Controllo sessione](../../src/main/java/it/unina/picus/utenze/web/VerificaSessioneFilter.java)
2. Nella stessa transazione Richieste accoda l’account in `richieste_annullamenti_revoca`. Dopo il commit apre una nuova transazione e annulla le pratiche ancora *In programmazione* o *Confermate* assegnate all’erogatore. Registra transizioni e avvisi. Se un tentativo fallisce, la coda conserva il lavoro e il processo periodico lo riprende. [Gestione della coda](../../src/main/java/it/unina/picus/richieste/interno/applicazione/AnnullamentoSuRevocaUtenza.java) · [Annullamento delle pratiche](../../src/main/java/it/unina/picus/richieste/interno/applicazione/ServizioAnnullamentoRevocaErogatore.java)
3. Utenze salva nell’outbox la fotografia dell’account nella stessa transazione della revoca. Il servizio applica l’evento `AccountAggiornato` solo se la sequenza è più recente di quella registrata. [Evento dell’account](../../src/main/java/it/unina/picus/utenze/interno/applicazione/EventiAccountAggiornato.java) · [Replica dei compilatori](../../rendicontazione/src/main/java/it/unina/picus/rendicontazione/compilatori/ReplicaCompilatori.java)
4. La riattivazione mantiene lo stesso identificativo e cambia la versione delle credenziali. Il limite di conservazione ha valore predefinito di cinque anni. Una volta superato, la riattivazione registra in `dati_scaduti_fino_a` il limite da applicare ai dati precedenti. L’archivio degli esiti legge questa informazione da Utenze. Gli avvisi email verificano ancora il recapito attivo prima della consegna. [V58](../../src/main/resources/db/migration/V58__data_revoca_account.sql) · [Riattivazione](../../src/main/java/it/unina/picus/utenze/interno/applicazione/ServizioRiattivazioneUtenze.java) · [Conservazione in Richieste](../../src/main/java/it/unina/picus/richieste/interno/applicazione/ConservazioneDaUtenze.java) · [Consegna email](../../src/main/java/it/unina/picus/comunicazioni/interno/applicazione/ConsegnaAvvisiEmail.java)

## Consultazione per tabella

Ogni gruppo indica il proprietario delle scritture. La colonna dei lettori comprende sia il caso d’uso che interroga la persistenza sia i moduli che ne consumano i dati attraverso un’interfaccia. La colonna FK elenca i soli vincoli fisici **in uscita verso altri proprietari**. Il trattino vale zero. La revoca aggiorna lo stato dell’account e gli impedisce l’accesso. Prosecuzione della consegna, visibilità storica e successive riattivazioni sono specificate nelle righe interessate.

### Utenze

| Tabella | Lettori e impiego | FK verso altri moduli | Effetto della revoca |
|---|---|---|---|
| `utenze_account` | Utenze per accesso, sessioni e anagrafiche. Catalogo e Richieste per gli erogatori attivi, Comunicazioni per destinatari e recapiti, Monitoraggio per la platea, Registro per i nomi. | — | Stato `REVOCATO` e istante `revocato_il` sulla stessa riga. L’identificativo continua a risolvere i riferimenti storici. |
| `utenze_consensi` | Utenze verifica l’accettazione dei Termini e la versione del testo. | — | Un consenso precedente non riattiva un account. |
| `utenze_profili_opt` | Utenze per anagrafica, referente e sede. Catalogo per compatibilità e offerte, Richieste per i riferimenti territoriali. | `comune_codice → catalogo_comuni.codice` | Il profilo resta. Alla riattivazione oltre la finestra Utenze svuota sede, riferimento foto e referente, conservando i dati identificativi della struttura. |
| `utenze_foto_opt` | Utenze per mostrare la foto di profilo e distinguere la versione corrente. | — | La foto resta alla revoca ed è eliminata alla riattivazione OPT oltre la finestra. |
| `utenze_profili_operatore` | Utenze per scheda personale, Catalogo per comune e disponibilità del Centro PICUS, Monitoraggio per l’anagrafica della scheda. | `comune_codice → catalogo_comuni.codice` | La riga resta collegata allo storico. La ricerca di operatori attivi esclude l’account revocato. |
| `utenze_operatori_misure` | Utenze associa l’operatore alle misure. Catalogo consuma l’abilitazione per ricerca e assegnazione. | `misura_id → catalogo_misure.id` | Le associazioni restano, ma l’account revocato non soddisfa il controllo di abilitazione attiva. |
| `utenze_operatori_comuni` | Utenze e Catalogo usano i comuni di lavoro aggiuntivi per la compatibilità territoriale. | `comune_codice → catalogo_comuni.codice` | Il profilo revocato esce dalla ricerca. Alla riattivazione oltre la finestra si cancellano i comuni aggiuntivi. |
| `utenze_accessi_persistenti` | Utenze riconosce e gestisce i dispositivi connessi. | — | La revoca elimina tutti gli accessi persistenti dell’account. |
| `utenze_token_notifiche` | Utenze risolve i token dei dispositivi per la consegna delle notifiche. | — | La cancellazione del dispositivo elimina il token in cascata. |
| `utenze_token_attivazione` | Utenze verifica l’attivazione, il reinvio e l’ordine dei link per account. | — | I token ancora attivi dell’account vengono invalidati. |
| `utenze_token_recupero_password` | Utenze verifica e consuma il link di recupero. | — | I token ancora attivi dell’account vengono invalidati. |
| `utenze_passkey` | Utenze verifica la credenziale pubblica WebAuthn, il contatore e le passkey gestibili dall’account. | — | Tutte le credenziali dell’account vengono rimosse nella transazione di revoca. |
| `utenze_passkey_utente` | Utenze risolve l’identificativo opaco WebAuthn associato all’account. | — | Lo `user_handle` resta anche quando l’account ha perso tutte le passkey. |
| `utenze_inviti_importazione_opt` | Il processo di consegna di Utenze prenota gli inviti CSV e controlla lo stato dell’account. | — | Al successivo tentativo di prenotazione, una riga dovuta per un account che ha lasciato lo stato di attesa viene rimossa. |

[Revoca dei dispositivi](../../src/main/java/it/unina/picus/utenze/interno/applicazione/ServizioAccessiPersistenti.java) · [Token di notifica](../../src/main/resources/db/migration/V81__notifiche_sul_dispositivo.sql) · [Dati del profilo OPT](../../src/main/java/it/unina/picus/utenze/interno/persistenza/ProfiloOptJpa.java) · [Coda inviti](../../src/main/java/it/unina/picus/utenze/interno/applicazione/CodaInvitiImportazioneOpt.java)

### Catalogo

| Tabella | Lettori e impiego | FK verso altri moduli | Effetto della revoca |
|---|---|---|---|
| `catalogo_comuni` | Catalogo per selezione e ricerca territoriale. Utenze valida e mostra i comuni, Richieste usa i comuni della pratica e della coda Banco. | — | L’elenco dei comuni conserva la stessa validità. |
| `catalogo_adiacenze` | Catalogo per gli erogatori nei comuni limitrofi. Richieste usa il risultato nel coordinamento. | — | Restano i collegamenti geografici. L’erogatore revocato viene escluso dal controllo sul profilo. |
| `catalogo_misure` | Catalogo per gestione e offerte, Utenze per abilitazioni, Richieste per invio e verifica della misura. | — | Il catalogo delle misure conserva la stessa validità. |
| `catalogo_orari_settimanali` | Catalogo associa gli intervalli alla coppia OPT e misura. Richieste li mostra per proporre un appuntamento. | — | La ricerca esclude le OPT revocate. |
| `catalogo_offerte_opt` | Catalogo per gestione dell’offerta, Richieste per la compatibilità della OPT candidata. | `opt_id → utenze_profili_opt.account_id` | L’offerta resta associata al profilo. Una OPT revocata è esclusa dalla ricerca dei candidati attivi e dal controllo alla conferma. |

[Ricerca e blocco della compatibilità](../../src/main/java/it/unina/picus/catalogo/interno/applicazione/ServizioRicercaErogatori.java) · [Orari per offerta](../../src/main/resources/db/migration/V89_1__orari_settimanali_offerte_opt.sql)

### Richieste

| Tabella | Lettori e impiego | FK verso altri moduli | Effetto della revoca |
|---|---|---|---|
| `richieste` | Richieste per liste, dettaglio, accordo e archivio esiti. Comunicazioni riceve i riferimenti necessari per gli avvisi. | `titolare_id → utenze_profili_opt.account_id`, `misura_id → catalogo_misure.id`, `comune_codice → catalogo_comuni.codice`, `erogatore_id → utenze_account.id` | L’annullamento automatico riguarda le pratiche assegnate all’erogatore revocato negli stati *In programmazione* o *Confermata*. Il ruolo di sola OPT titolare non attiva questo annullamento. L’archivio applica la scadenza dei dati della titolare. |
| `richieste_aperture_coda` | Richieste calcola i nuovi arrivi dall’ultima apertura della coda per account del Banco. | `account_id → utenze_account.id` | La revoca di un erogatore conserva l’istante di apertura del Banco. |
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
| `comunicazioni_destinatari` | Comunicazioni consulta destinatari, prima conferma e sua modalità, anche per individuare chi deve ancora rispondere. | `destinatario_id → utenze_account.id` | Si conservano la platea registrata all’invio e i riscontri già avvenuti. |
| `comunicazioni_impostazione_lettura` | Comunicazioni applica la scelta del Banco tra conferma all’apertura ed esplicita. | `aggiornata_da → utenze_account.id` | La scelta e l’autore dell’ultima modifica restano registrati. |
| `comunicazioni_avvisi_operativi` | Comunicazioni mostra avvisi personali, contatore e stato di lettura. Registra anche passaggi del trimestre e stato dell’invio al dispositivo. | `destinatario_id → utenze_account.id`, `richiesta_id → richieste.id`, `(contatto_id, richiesta_id, destinatario_id) → richieste_contatti_disponibilita.(id, richiesta_id, erogatore_id)` | Si aggiungono gli avvisi di annullamento dovuti alla revoca. Gli avvisi già presenti restano associati al destinatario. |
| `comunicazioni_avvisi_email` | Il processo di consegna prenota e aggiorna gli avvisi. Il Banco consulta gli esiti e ripete le consegne ammesse. Il codice del collegamento, la prima consegna e il primo clic alimentano il conteggio dei clic. | — | Prima della spedizione viene risolto il recapito attivo. Per un destinatario ormai inattivo l’esito diventa `DESTINATARIO_NON_ATTIVO`. |

[Destinatari e riscontri](../adr/ADR-005-destinatari-e-riscontri-comunicazioni.md) · [Consegna degli avvisi](../../src/main/java/it/unina/picus/comunicazioni/interno/applicazione/ConsegnaAvvisiEmail.java)

### Monitoraggio locale

| Tabella | Lettori e impiego | FK verso altri moduli | Effetto della revoca |
|---|---|---|---|
| `monitoraggio_elenco_figure` | Versione dell’elenco modificabile dal Banco. | — | L’elenco resta comune a tutti gli operatori. |
| `monitoraggio_figure` | Nomi, posizione e stato delle figure professionali. | — | Le figure già utilizzate restano consultabili. |
| `monitoraggio_schede_figure` | Ore per coppia scheda e figura. | — | Le ore già dichiarate restano associate alla scheda. |
| `monitoraggio_schede` | Il Banco consulta ed esporta le schede di operatori e OPT. Per ogni autore e trimestre esiste al massimo una scheda, con il numero di versione corrente. | `autore_id → utenze_account.id` | Le schede già inviate restano associate all’account. La verifica locale di completezza considera gli operatori attivi. |
| `monitoraggio_finestre_rettifica` | Monitoraggio applica le regole di rettifica del Banco per ciascun tipo di scheda. | — | La scelta vale per gli account abilitati. |

[Scheda unica](../../src/main/resources/db/migration/V71__schede_trimestrali_modello_committente.sql) · [Finestre di rettifica](../../src/main/resources/db/migration/V79__finestre_rettifica_monitoraggio.sql)

### Assistenti AI

| Tabella | Lettori e impiego | FK verso altri moduli | Effetto della revoca |
|---|---|---|---|
| `agenti_impostazioni` | Il Banco configura il servizio. | `aggiornata_da → utenze_account.id` | L’autore resta un riferimento amministrativo. |
| `agenti_client_ammessi` | Il Banco seleziona i client autorizzati. | `aggiunto_da → utenze_account.id` | L’elenco è distinto dalle abilitazioni del singolo account. |
| `agenti_ruoli` | Il servizio verifica l’abilitazione del ruolo. | `aggiornata_da → utenze_account.id` | Il ruolo da solo non consente l’accesso. |
| `agenti_collegamenti` | Il servizio lega l’assistente al titolare. | `account_id → utenze_account.id` | L’account revocato non può usare il collegamento. |
| `agenti_tentativi` | Il servizio tratta i tentativi di collegamento. | `account_id → utenze_account.id` | L’abilitazione richiede un account attivo. |
| `agenti_azioni` | Il titolare valuta una proposta riferita al proprio collegamento. | `account_id → utenze_account.id` | L’esecuzione richiede autorizzazioni valide anche alla conferma. |
| `agenti_chiavi` | Il servizio custodisce il materiale crittografico cifrato. | — | Le chiavi del servizio sono indipendenti dall’utente. |

[Perimetro e controlli degli assistenti](../adr/ADR-022-assistenti-ai-mcp.md)

### Registro

| Tabella | Lettori e impiego | FK verso altri moduli | Effetto della revoca |
|---|---|---|---|
| `registro_operazioni` | Il Banco può cercare operazioni negate e chiamate MCP. Per gli strumenti conserva nome ed esito, senza argomenti o risultati. Il processo di conservazione individua le righe scadute. | — | Il comando di revoca è tracciato. Le voci già registrate conservano identificativo e ruolo dell’attore, con il proprio periodo di conservazione. |

[Operazioni di Utenze tracciate](../../src/main/java/it/unina/picus/utenze/web/OperazioniTracciateUtenze.java) · [Schema del registro](../../src/main/resources/db/migration/V55__registro_operazioni.sql)

### Eventi di PICUS

| Tabella | Lettori e impiego | FK verso altri moduli | Effetto della revoca |
|---|---|---|---|
| `outbox_eventi` | Il processo di pubblicazione legge in ordine di sequenza gli eventi da consegnare a RabbitMQ. | — | La nuova fotografia dell’account comprende lo stato revocato. |
| `rendicontazione_messaggi_ricevuti` | Il consumatore di PICUS riconosce un messaggio del servizio già elaborato. | — | La deduplicazione riguarda l’identificativo del messaggio e segue la propria scadenza. |

[Outbox](../../src/main/resources/db/migration/V83__outbox_eventi.sql) · [Messaggi ricevuti](../../src/main/java/it/unina/picus/rendicontazioneremota/interno/persistenza/MessaggiRicevutiJdbc.java)

### Servizio Rendicontazione

Il database `rendicontazione` usa identificativi logici. Il servizio ottiene la fotografia iniziale dei compilatori tramite HTTP, poi aggiorna la replica con gli eventi di PICUS. L’autore della scheda e l’account nella replica si riferiscono alla stessa identità in Utenze.

| Tabella | Lettori e impiego | FK verso altri moduli | Effetto della revoca |
|---|---|---|---|
| `elenco_figure` | Versione dell’elenco modificabile dal Banco. | — | L’elenco resta comune a tutti gli operatori. |
| `figure` | Nomi, posizione e stato delle figure professionali. | — | Le figure già utilizzate restano consultabili. |
| `schede_figure` | Ore per coppia scheda e figura. | — | Le ore già dichiarate restano associate alla scheda. |
| `schede` | Il servizio gestisce le schede, genera totali ed esportazioni e mantiene l’anagrafica dell’operatore al momento dell’invio. | — | Le schede ricevute restano nel trimestre. |
| `finestre_rettifica` | Il servizio verifica la finestra per ruolo prima di accettare una correzione. | — | Le regole valgono per gli account abilitati. |
| `compilatori` | Il servizio risolve nome, ruolo, stato e riferimento dalla propria replica. | — | L’evento più recente aggiorna lo stato dell’account. |
| `fotografia_compilatori` | Il caricamento iniziale registra sequenza e istante al termine della copia. | — | La revoca successiva aggiorna il singolo compilatore. |
| `completezza_trimestri` | Il servizio verifica conteggi, stato e progressivo del trimestre. | — | La verifica include gli operatori ancora attivi e gli autori che hanno già inviato. |
| `outbox` | Il processo di pubblicazione legge gli eventi del servizio da consegnare al broker. | — | Un cambiamento della completezza può generare un nuovo evento. |
| `messaggi_ricevuti` | Il consumatore degli eventi di Utenze deduplica i messaggi in ingresso. | — | Una riconsegna dello stesso messaggio viene riconosciuta. |

[Schema del servizio](../../rendicontazione/src/main/resources/db/migration/V1__schema_iniziale.sql) · [Completezza e fotografia](../../rendicontazione/src/main/resources/db/migration/V2__completezza_trimestri.sql)
