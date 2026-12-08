# Regole funzionali di riferimento

Versione 0.5 del **7 dicembre 2026**. Comprende il ciclo a sei stati, le regole di annullamento e le decisioni sui conteggi trimestrali delle OPT.

## Richiesta e accordo

- Il modulo richiede misura del catalogo, persona/nucleo e comune. Accetta anche `description`, testo semplice facoltativo per descrivere il bisogno senza identificativi degli assistiti. Il dettaglio con la descrizione è riservato alla OPT titolare e al Banco autorizzato. Per un nucleo accetta anche il numero facoltativo di persone a cui serve la misura (#256): un intero da 1 in su, anche inferiore ai componenti del nucleo. Per una persona il dato non è ammesso. Come la descrizione, il numero è visibile solo alla OPT titolare e al Banco. Il sistema gestisce ID, data di invio, OPT titolare e stato. Il modulo esclude gli allegati.
- L’invio valido crea la richiesta in stato Creata, in coda e senza assegnatario. La presa in carico esplicita del Banco la porta a Presa in carico. La semplice consultazione lascia la richiesta in coda.
- Coda in ordine di arrivo. L’elenco include le OPT compatibili, anche se erogano tramite professionisti, e gli operatori interni o esterni pagati dal Banco. Prima stesso comune, poi limitrofi. A parità di prossimità precedono gli operatori del Banco, poi si considera il minor carico. In assenza di una soluzione locale si valuta il remoto PICUS compatibile e infine il rifiuto. Periodo/stati del carico e spareggi restano da definire.
- Il Banco sceglie chi interpellare e contatta un erogatore per volta. La notifica e la risposta competono all’account organizzativo della OPT o all’account personale dell’operatore del Banco interpellato. Il rifiuto di un candidato mantiene la richiesta Presa in carico e consente di cercare un’alternativa. Individuato un erogatore disponibile, il Banco lo assegna e la richiesta passa a In programmazione. Il Banco può ritirare un contatto ancora in attesa: l’erogatore riceve un avviso, una sua risposta successiva è respinta con un avviso di risposta tardiva e non viene più proposto né assegnato per quella richiesta. Per decidere, il Banco vede da quanto tempo il contatto aspetta la risposta, contato dall’istante di invio con l’orologio del dispositivo: è solo un’indicazione, senza ritiro automatico, soglie o avvisi. L’annullamento ritira i contatti rimasti aperti ([Q-19](open-questions.md#q-19-erogatore-senza-risposta)).
- Banco ed erogatore concordano i dettagli con le proposte di appuntamento (#398, decisione su [#38](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/38)). Con la richiesta In programmazione il Banco invia la prima proposta: modalità, data e ora, luogo solo in presenza e preferenze organizzative facoltative, senza identificativi degli assistiti. La modalità segue l’ambito dell’assegnazione: a distanza solo per il Centro PICUS a distanza e per misure abilitate. Ogni parte può dare l’assenso alla proposta dell’altra o sostituirla con una nuova, che diventa l’unica corrente; chi propone rimanda la revisione dello scambio che ha letto, che cresce a ogni proposta e a ogni assenso: se nel frattempo è cambiata, anche solo per un assenso, riceve un conflitto e rilegge prima di rispondere. Ogni proposta e ogni assenso notificano l’altra parte. L’assenso non cambia lo stato e non fissa l’appuntamento; la OPT richiedente non partecipa allo scambio. API: `GET /api/richieste/{id}/proposte` restituisce le proposte dalla più recente e le azioni consentite alla parte; `POST /api/richieste/{id}/proposte` (`revisione` è quella restituita dalla lettura) e `POST /api/richieste/{id}/proposte/{numero}/assenso`, ripetibile senza effetti.
- Solo il Banco di coordinamento registra i dettagli e conferma l’accordo, con o senza una proposta accettata. In presenza registra data, ora, luogo, nome/cognome e telefono del referente. A distanza registra data, ora e link. Con la conferma lo scambio di proposte si chiude.
- Conferma, stato e visibilità costituiscono un solo esito: l’accordo completo diventa Confermata e la OPT consulta i dettagli; li comunica all’assistito fuori dall’app. Nessuna verifica della prestazione svolta.
- Dopo la conferma i dettagli sono immutabili. L’annullamento conserva i dettagli e lascia chiusa la ricerca.
- L’archivio degli esiti del Banco elenca le richieste Confermate, Rifiutate e Annullate con misura, OPT richiedente, esito e data dell’esito, quella del passaggio all’esito attuale (#394). Si cerca per misura o organizzazione e si filtra per esito e per giorni dell’esito in ora di Roma; l’ordine parte dall’esito più recente. Le richieste in corso restano nella coda. Un annullamento dopo la conferma lo indica accanto all’esito; le richieste concluse prima dello storico dei cambi di stato non hanno data. Il dettaglio riporta all’archivio con gli stessi filtri. API: `GET /api/richieste/archivio` con `testo`, `esito` (`confermata`, `rifiutata`, `annullata`), `dal` e `al` (`2026-03-14`), `ordine` (`recenti` o `meno-recenti`), `pagina` e `dimensione`. Quando i dati di una OPT revocata superano il periodo di conservazione, cinque anni dalla revoca, l’archivio esclude le richieste che ha inviato, anche se l’account viene poi riattivato: restano visibili solo quelle inviate dopo la riattivazione. La scadenza la decide Utenze, con la stessa regola della scheda del Banco e della riattivazione ([#42](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/42)).

| Stato iniziale | Azione | Stato risultante |
| --- | --- | --- |
| Nessuna richiesta | Invio valido della OPT | Creata |
| Creata | Il Banco prende esplicitamente in carico la richiesta | Presa in carico |
| Presa in carico | Il Banco assegna un erogatore disponibile | In programmazione |
| In programmazione | Banco conferma accordo completo | Confermata |
| Presa in carico o In programmazione | Il Banco conclude che manca una soluzione | Rifiutata, con Nessun erogatore disponibile |
| Qualsiasi stato | Un account della matrice annulla la richiesta | Annullata |

La rinuncia dell’erogatore già assegnato porta ad Annullata. Il rifiuto finale spetta al Banco e il motivo libero è facoltativo (#36).

## Permessi per ruolo e relazione con la risorsa

| Operazione o dato | Account consentiti | Limiti |
| --- | --- | --- |
| Dati e richieste di una OPT | Account titolare e Banco autorizzato | L’erogatore interpellato vede i dati minimi della singola richiesta. L’assegnatario vede i dettagli della propria assegnazione. |
| Risposta alla disponibilità | Account OPT o account personale del Banco interpellato | Soltanto per il contatto ricevuto |
| Presa in carico, conferma accordo e rifiuto finale | Banco di coordinamento | L’account Operatore interno non equivale al ruolo Banco |
| Proposte di appuntamento | Banco di coordinamento ed erogatore assegnato | Solo con la richiesta In programmazione; la prima proposta è del Banco. Negate alla OPT richiedente, agli altri erogatori e agli operatori non assegnati. |
| Archivio degli esiti | Banco autorizzato | Sola consultazione, senza dati degli assistiti |
| Annullamento | Account della matrice di annullamento | Qualsiasi stato. Motivo facoltativo in Creata, obbligatorio negli altri stati. |
| Scheda personale | Interno o esterno pagato dal Banco titolare della scheda e Banco autorizzato | Invio del solo titolare. Accesso negato all’account OPT e agli altri operatori. |
| Fasce di disponibilità dell’offerta | OPT titolare e Banco autorizzato | Pubblicazione, modifica e rimozione della sola OPT titolare, per misure attive con offerta corrente. Il Banco consulta le fasce di ogni OPT e quelle dell’erogatore assegnato per l’accordo. |
| Conteggi OPT | OPT titolare e Banco autorizzato | Viste aggregate del monitoraggio al Banco; estensione ad altre OPT non definita |
| Comunicazione e riscontro | Destinatario e Banco autorizzato | Ogni destinatario conferma soltanto per sé |
| Registro delle operazioni | Banco autorizzato, con le impostazioni sbloccate | Sola consultazione: nessuno modifica o elimina le voci, che scadono da sole dopo il periodo di conservazione |

Il server ricava identità, ruolo, organizzazione, titolarità e assegnazione da sessione e dati persistiti. I parametri del client identificano la risorsa richiesta e non determinano i permessi.

Il vincolo #28 si verifica per incremento con casi consentiti e negati. Il [catalogo degli scenari](../quality-scenarios/README.md) descrive le verifiche pianificate, con QS-01A per consultazione, QS-01B per annullamento e QS-01C per revoca.

### Matrice di annullamento

| Account | Richieste che può annullare |
| --- | --- |
| Banco di coordinamento | Tutte |
| OPT richiedente | Quelle inviate dal proprio account |
| OPT erogatrice | Quelle assegnate al proprio account, anche se eroga tramite un professionista |
| Operatore interno o esterno pagato dal Banco | Quelle assegnate al proprio account personale |

Il motivo è facoltativo da Creata e obbligatorio negli altri stati. PICUS avvisa Banco, OPT richiedente ed erogatore se assegnato, anche durante la programmazione, tranne chi annulla: se annulla il Banco, nessun suo account riceve l’avviso (#383). Il server nega l’operazione a chi è soltanto interpellato o a un collega dell’assegnatario. Una richiesta già Annullata resta tale. In caso di diniego stato e dati restano invariati. Forma e visibilità del motivo restano in [Q-04](open-questions.md#q-04-confine-e-annullamento).

## Offerta e disponibilità

Nel percorso base l’offerta dichiara le misure e la disponibilità concreta si verifica sulla singola richiesta. Il calendario per misura resta facoltativo (#73). Il dato temporale minimo richiesto nella seconda tornata resta da decidere in Q-03.

Per ogni misura offerta la OPT può pubblicare fino a 20 fasce di disponibilità indicative (#264): orario di inizio e fine nell’ora di Roma, periodo di validità e cadenza giornaliera, settimanale nei giorni scelti, mensile o trimestrale. Le cadenze mensile e trimestrale ripetono il giorno del primo giorno di validità, o l’ultimo giorno dei mesi più corti. Nel passaggio all’ora legale gli orari dell’ora saltata valgono come le 03:00 e la fascia che resta senza durata quel giorno non compare; nel ritorno all’ora solare un orario ripetuto vale al primo passaggio. Le OPT pubblicano soltanto fasce in presenza: la modalità a distanza resta riservata al Centro PICUS finché il team non estende la regola. Per registrare l’accordo di una pratica In programmazione il Banco consulta le occorrenze future dell’erogatore assegnato, filtrate sulla modalità ammessa. L’accordo confermato conserva i propri dati: modificare o rimuovere la fascia non lo altera. Il ritiro dell’offerta rimuove le sue fasce.

Il ritiro dell’offerta o la disattivazione di una misura non cancellano riferimenti già usati. Continuazione delle pratiche in corso e registrazione di attività pregresse da precisare in Q-20.

## Comunicazioni e monitoraggio

Le comunicazioni possono raggiungere tutte le OPT o un loro gruppo tramite account organizzativi, oppure tutti gli operatori del Banco (interni ed esterni pagati dal Banco) o un loro gruppo tramite account personali. «Confermo la ricezione» registra la prima data e ora per account e comunicazione. Per la OPT il riscontro è dell’organizzazione. La sola apertura lascia il riscontro in sospeso.

Conteggi OPT: anno/trimestre, misura e voce. Vista trimestrale e cumulativa sul periodo derivano dagli stessi dati; nessun secondo inserimento. Cumulativo di conteggi dichiarati, non persone uniche; categorie sovrapponibili restano distinte e dato mancante non equivale a zero. Vedi #41 per controlli, correzioni e significato delle voci.

Interni ed esterni pagati dal Banco inviano ciascuno la propria scheda personale, indipendente dalle richieste. #57 riepiloga il singolo trimestre delle schede, #69 consulta il monitoraggio organizzativo OPT. Le attività dei professionisti esterni dell'OPT rientrano nei suoi conteggi aggregati. L'attribuzione fra più OPT è fuori perimetro. L'inserimento ministeriale è manuale. [Decisione sui conteggi](open-questions.md#q-13-dati-quantitativi-opt)

Rettifiche dei dati inviati (#414, #418). Il Banco apre e chiude due finestre indipendenti dalle Impostazioni › Rettifiche: una per i conteggi delle OPT e una per le schede degli operatori. Entrambe sono chiuse per impostazione e possono avere una scadenza in ora di Roma, ancora valida nell’istante indicato. Lo stato della finestra (aperta, chiusa o scaduta) lo decide il server con le stesse regole del salvataggio, che le verifica di nuovo al momento dell’invio: chi aveva aperto il modulo prima della chiusura o della scadenza riceve un rifiuto chiaro e i dati già inviati restano com’erano.

- Scheda dell’operatore: solo il titolare la rettifica, dal dettaglio delle schede inviate («Correggi invio»), con il modulo precompilato. La rettifica sostituisce tutti i dati della scheda con le regole del tracciato e le categorie pubblicate per il suo trimestre; un conteggio lasciato vuoto non è più dichiarato. Ogni rettifica accettata alza di uno la versione della scheda e ne registra l’istante; una rettifica partita da una versione superata è un conflitto. Il riepilogo del Banco conta una sola scheda per operatore e trimestre, con i soli valori in vigore.
- Conteggi della OPT: «Correggi invio» compare negli invii registrati quando la OPT consulta un solo trimestre con dati; una vista su più trimestri chiede di sceglierne uno. Il modulo si apre sulla misura scelta con trimestre e misura bloccati e le voci inviate con i loro valori: una voce inviata non si toglie, per azzerarla si indica 0, e si possono aggiungere voci non ancora dichiarate. Il valore corretto sostituisce il precedente nella consultazione della OPT e nei totali del Banco; uno 0 dichiarato resta distinto da una voce mai dichiarata.

API: `GET`/`PUT /api/monitoraggio/configurazione-opt` e `/api/monitoraggio/configurazione-schede` (Banco, dietro lo sblocco delle impostazioni, con la revisione letta in `versioneRecord`); `GET /api/monitoraggio/conteggi-opt/rettifica?anno&trimestre` (OPT) e `GET /api/monitoraggio/schede-operatore/rettifica` (operatore) danno stato e scadenza della finestra senza le impostazioni del Banco; `PUT /api/monitoraggio/schede-operatore/{id}?versione=N` rettifica la scheda, mentre i conteggi si correggono con lo stesso `POST /api/monitoraggio/conteggi-opt` del primo invio. Il registro delle operazioni annota la rettifica della scheda e le modifiche delle due finestre (migrazione V60).

## Centro notifiche

Ogni account riceve le notifiche degli eventi che lo riguardano, una sola per evento e destinatario, registrate nella stessa transazione dell’evento. Chi compie l’azione non riceve la notifica. Lo stato di lettura sta sul server ed è dell’account: lo stesso account vede le stesse notifiche lette su ogni dispositivo. Una notifica contiene solo tipo, istante, identificativi, misura e comune, o anno e trimestre: mai dati degli assistiti né testi delle comunicazioni (#383).

| Categoria | Notifica | Destinatari |
| --- | --- | --- |
| Richieste | Richiesta annullata | Account del Banco, OPT richiedente ed erogatore assegnato, tranne chi annulla |
| Richieste | Richiesta rifiutata | OPT richiedente |
| Richieste | Accordo confermato | OPT richiedente ed erogatore assegnato |
| Richieste | Nuova proposta di appuntamento, proposta accettata | L’altra parte dello scambio: l’erogatore assegnato oppure gli account del Banco |
| Disponibilità | Nuova richiesta di disponibilità, contatto ritirato | Erogatore interpellato |
| Disponibilità | Risposta disponibile o non disponibile | Account del Banco |
| Comunicazioni | Nuova comunicazione, nuovo promemoria | Destinatari della comunicazione |
| Monitoraggio | Schede del trimestre complete | Account del Banco, quando l’ultimo operatore attivo invia la scheda del trimestre |

Non sono notifiche le richieste nuove in coda (il Banco ne vede il numero sulla voce «Richieste»), l’avviso email non consegnato, la singola scheda trimestrale e la risposta dopo il ritiro del contatto, che resta un’informazione del contatto. La conferma di ricezione di una comunicazione segna come letta anche la sua notifica. Alla migrazione gli avvisi già registrati restano consultabili e risultano letti.

L’API è riservata all’account in sessione: `GET /api/notifiche` restituisce una pagina dalla più recente (`categoria` = `richieste`, `disponibilita`, `comunicazioni` o `monitoraggio`; `nonLette=true`; `pagina` e `dimensione`); `GET /api/notifiche/non-lette` il numero delle non lette; `POST /api/notifiche/{id}/lettura` segna una notifica (`404` se non è dell’account); `POST /api/notifiche/lettura` segna le non lette, di una `categoria` o di tutte, fino all’istante `fino` della più recente mostrata. `GET /api/richieste/coda/nuove` dà al Banco il numero delle richieste Creata.

Nell’interfaccia la campanella accanto al cerchio dell’account mostra il numero delle non lette e apre il pannello con i filtri per categoria (Monitoraggio solo per il Banco, Comunicazioni per OPT e operatori) e «Solo non lette». Aprire una notifica non letta la segna come letta. Una notifica di comunicazione o di promemoria apre quel messaggio nella sezione Comunicazioni, senza confermarne la ricezione. Il numero si aggiorna all’apertura della pagina, al ritorno sulla scheda del browser, all’apertura del pannello e dopo ogni lettura. Restano accanto alle sezioni solo i contatori di lavoro: comunicazioni da confermare, richieste di disponibilità in attesa di risposta e, per il Banco, richieste nuove (#384).
