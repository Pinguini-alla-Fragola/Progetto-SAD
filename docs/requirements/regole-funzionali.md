# Regole funzionali di riferimento

Versione 0.5 del **7 dicembre 2026**. Comprende il ciclo a sei stati, le regole di annullamento e le decisioni sui conteggi trimestrali delle OPT.

## Richiesta e accordo

- Il modulo richiede misura del catalogo, persona/nucleo e comune. Accetta anche `description`, testo semplice facoltativo per descrivere il bisogno senza identificativi degli assistiti. Il dettaglio con la descrizione è riservato alla OPT titolare e al Banco autorizzato. Per un nucleo accetta anche il numero facoltativo di persone a cui serve la misura (#256): un intero da 1 in su, anche inferiore ai componenti del nucleo. Per una persona il dato non è ammesso. Come la descrizione, il numero è visibile solo alla OPT titolare e al Banco. Il sistema gestisce ID, data di invio, OPT titolare e stato. Il modulo esclude gli allegati.
- L’invio valido crea la richiesta in stato Creata, in coda e senza assegnatario. La presa in carico esplicita del Banco la porta a Presa in carico. La semplice consultazione lascia la richiesta in coda.
- Coda in ordine di arrivo. L’elenco include le OPT compatibili, anche se erogano tramite professionisti, e gli operatori interni o esterni pagati dal Banco. Prima stesso comune, poi limitrofi. A parità di prossimità precedono gli operatori del Banco, poi si considera il minor carico. In assenza di una soluzione locale si valuta il remoto PICUS compatibile e infine il rifiuto. Periodo/stati del carico e spareggi restano da definire.
- Il Banco sceglie chi interpellare e contatta un erogatore per volta. La notifica e la risposta competono all’account organizzativo della OPT o all’account personale dell’operatore del Banco interpellato. Il rifiuto di un candidato mantiene la richiesta Presa in carico e consente di cercare un’alternativa. Individuato un erogatore disponibile, il Banco lo assegna e la richiesta passa a In programmazione. Il Banco può ritirare un contatto ancora in attesa: l’erogatore riceve un avviso, una sua risposta successiva è respinta con un avviso di risposta tardiva e non viene più proposto né assegnato per quella richiesta. Per decidere, il Banco vede da quanto tempo il contatto aspetta la risposta, contato dall’istante di invio con l’orologio del dispositivo: è solo un’indicazione, senza ritiro automatico, soglie o avvisi. L’annullamento ritira i contatti rimasti aperti ([Q-19](open-questions.md#q-19-erogatore-senza-risposta)).
- Banco ed erogatore concordano i dettagli con le proposte di appuntamento (#398, decisione su [#38](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/38)). Con la richiesta In programmazione il Banco invia la prima proposta: modalità, data e ora, luogo solo in presenza e preferenze organizzative facoltative, salvate con i dati personali sostituiti da segnaposto come la descrizione della richiesta (con l’oscuramento disattivato dal Banco, in chiaro e senza identificativi degli assistiti). La modalità segue l’ambito dell’assegnazione: a distanza solo per il Centro PICUS a distanza e per misure abilitate. Ogni parte può dare l’assenso alla proposta dell’altra o sostituirla con una nuova, che diventa l’unica corrente; chi propone rimanda la revisione dello scambio che ha letto, che cresce a ogni proposta e a ogni assenso: se nel frattempo è cambiata, anche solo per un assenso, riceve un conflitto e rilegge prima di rispondere. Ogni proposta e ogni assenso notificano l’altra parte. L’assenso non cambia lo stato e non fissa l’appuntamento; la OPT richiedente non partecipa allo scambio. API: `GET /api/richieste/{id}/proposte` restituisce le proposte dalla più recente e le azioni consentite alla parte; `POST /api/richieste/{id}/proposte` (`revisione` è quella restituita dalla lettura; `503` con codice `PREFERENZE_NON_REGISTRABILI` se le preferenze non si possono oscurare) e `POST /api/richieste/{id}/proposte/{numero}/assenso`, ripetibile senza effetti.
- Solo il Banco di coordinamento registra i dettagli e conferma l’accordo, con o senza una proposta accettata. In presenza registra data, ora, luogo, nome/cognome e telefono del referente. A distanza registra data, ora e link. Con la conferma lo scambio di proposte si chiude.
- Conferma, stato e visibilità costituiscono un solo esito: l’accordo completo diventa Confermata e la OPT consulta i dettagli; li comunica all’assistito fuori dall’app. Nessuna verifica della prestazione svolta.
- Dopo la conferma i dettagli sono immutabili. L’annullamento conserva i dettagli e lascia chiusa la ricerca.
- OPT e operatori hanno il calendario degli appuntamenti, prima sezione della loro area. Mostra gli appuntamenti delle richieste che erogano: Confermate con data e ora dell’accordo e, In programmazione, la data della proposta corrente, indicando se attende la risposta dell’erogatore o quella del Banco. La OPT vede anche gli appuntamenti Confermati delle richieste che ha inviato, segnati come «Richiesta inviata da te», con l’erogatore e il referente; non vede le proposte, a cui non partecipa. Ogni appuntamento apre la sua richiesta. I giorni sono in ora di Roma; sul telefono si vede una settimana alla volta. API: `GET /api/richieste/appuntamenti` con `dal` e `al` (`2026-12-01`), al massimo 92 giorni.
- L’archivio degli esiti del Banco elenca le richieste Confermate, Rifiutate e Annullate con misura, OPT richiedente, esito e data dell’esito, quella del passaggio all’esito attuale (#394). Si cerca per misura o organizzazione e si filtra per esito e per giorni dell’esito in ora di Roma; l’ordine parte dall’esito più recente. Le richieste in corso restano nella coda. Un annullamento dopo la conferma lo indica accanto all’esito; le richieste concluse prima dello storico dei cambi di stato non hanno data. Il dettaglio riporta all’archivio con gli stessi filtri. API: `GET /api/richieste/archivio` con `testo`, `esito` (`confermata`, `rifiutata`, `annullata`), `dal` e `al` (`2026-03-14`), `ordine` (`recenti` o `meno-recenti`), `pagina` e `dimensione`. Quando i dati di una OPT revocata superano il periodo di conservazione, cinque anni dalla revoca, l’archivio esclude le richieste che ha inviato, anche se l’account viene poi riattivato: restano visibili solo quelle inviate dopo la riattivazione. La scadenza la decide Utenze, con la stessa regola della scheda del Banco e della riattivazione ([#42](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/42)).

| Stato iniziale | Azione | Stato risultante |
| --- | --- | --- |
| Nessuna richiesta | Invio valido della OPT | Creata |
| Creata | Il Banco prende esplicitamente in carico la richiesta | Presa in carico |
| Presa in carico | Il Banco assegna un erogatore disponibile | In programmazione |
| In programmazione | Banco conferma accordo completo | Confermata |
| Presa in carico o In programmazione | Il Banco conclude che manca una soluzione | Rifiutata, con Nessun erogatore disponibile |
| Qualsiasi stato | Un account della matrice annulla la richiesta | Annullata |
| In programmazione o Confermata | L’account dell’erogatore assegnato viene revocato: annullamento automatico | Annullata, con il motivo della revoca |

La rinuncia dell’erogatore già assegnato porta ad Annullata. Il rifiuto finale spetta al Banco e il motivo libero è facoltativo (#36).

## Permessi per ruolo e relazione con la risorsa

| Operazione o dato | Account consentiti | Limiti |
| --- | --- | --- |
| Dati e richieste di una OPT | Account titolare e Banco autorizzato | L’erogatore interpellato vede i dati minimi della singola richiesta. L’assegnatario vede i dettagli della propria assegnazione. |
| Risposta alla disponibilità | Account OPT o account personale del Banco interpellato | Soltanto per il contatto ricevuto |
| Presa in carico, conferma accordo e rifiuto finale | Banco di coordinamento | L’account Operatore interno non equivale al ruolo Banco |
| Proposte di appuntamento | Banco di coordinamento ed erogatore assegnato | Solo con la richiesta In programmazione; la prima proposta è del Banco. Negate alla OPT richiedente, agli altri erogatori e agli operatori non assegnati. |
| Calendario degli appuntamenti | OPT e operatori | Solo gli appuntamenti delle richieste che l’account eroga e, per la OPT, quelli Confermati delle richieste che ha inviato. Negato al Banco. |
| Archivio degli esiti | Banco autorizzato | Sola consultazione, senza dati degli assistiti |
| Annullamento | Account della matrice di annullamento | Qualsiasi stato. Motivo facoltativo in Creata, obbligatorio negli altri stati. |
| Scheda trimestrale dell’operatore | Interno o esterno pagato dal Banco titolare della scheda e Banco autorizzato | Invio e rettifica del solo titolare. Accesso negato all’account OPT e agli altri operatori. Il Banco legge e scarica, non compila. |
| Conteggi trimestrali della OPT | OPT titolare e Banco autorizzato | Invio e rettifica della sola OPT titolare. Il Banco legge, somma e scarica; nessun accesso alle altre OPT. |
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

Nel percorso base l’offerta dichiara le misure e la disponibilità concreta si verifica sulla singola richiesta. Le OPT non pubblicano calendari né fasce di disponibilità per misura (#73 li rendeva facoltativi): data e ora si concordano con le proposte di appuntamento. Il dato temporale minimo richiesto nella seconda tornata resta da decidere in Q-03.

Il ritiro dell’offerta o la disattivazione di una misura non cancellano riferimenti già usati. Le pratiche già aperte su una misura poi disattivata proseguono: ricerca degli erogatori e contatto restano possibili. La registrazione delle attività pregresse è da precisare in Q-20.

## Comunicazioni e monitoraggio

Le comunicazioni possono raggiungere tutte le OPT o un loro gruppo tramite account organizzativi, oppure tutti gli operatori del Banco (interni ed esterni pagati dal Banco) o un loro gruppo tramite account personali. Per ogni account PICUS registra data, ora e modalità della prima conferma di lettura. La conferma avviene all’apertura oppure, se il Banco richiede un gesto esplicito, con «Confermo la lettura». Per la OPT il riscontro è dell’organizzazione. [ADR-005](../adr/ADR-005-destinatari-e-riscontri-comunicazioni.md)

Monitoraggio trimestrale sul modello «Scheda operatore» del committente (#363-#366, migrazione V71). Ogni operatore (interno o esterno pagato dal Banco) e ogni OPT invia una sola scheda per trimestre concluso, cioè dal primo giorno del trimestre successivo in ora di Roma; i trimestri vanno dal 2000 al 2100. Il primo invio è consentito per l’ultimo trimestre concluso, anche con le rettifiche chiuse. Un trimestre precedente rimasto senza scheda si recupera solo mentre il Banco tiene aperta la finestra delle rettifiche per quel tipo di scheda (operatori oppure OPT); a finestra chiusa o scaduta il modulo e l’invio lo rifiutano. Il server legge la finestra con le stesse regole e lo stesso blocco della rettifica, così un recupero non entra dopo la chiusura. In «Compila» anno e trimestre si scelgono separati: si aprono l’ultimo trimestre concluso, quelli già inviati (per consultarli o rettificarli) e, a finestra aperta, quelli da recuperare. Le schede e i conteggi registrati prima di V71 erano dati di prova e sono stati cancellati; le categorie configurabili dal Banco non esistono più.

- Scheda dell’operatore: nome, cognome e codice fiscale vengono dal profilo registrato dal Banco e si copiano nella scheda all’invio; senza codice fiscale l’invio è rifiutato con l’invito a chiedere al Banco di aggiungerlo (del codice si controlla solo il formato). L’operatore dichiara luogo e data di nascita (dal 1900 a sedici anni prima del giorno dell’invio), tipologia di operatore, tipologia di contratto, livello (obbligatorio solo per i contratti da dipendente), costo orario lordo fino a 9.999,99 € e ore del trimestre fino a 2.208, con al massimo due decimali. Il modulo di un nuovo trimestre propone l’inquadramento dell’ultima scheda inviata.
- Conteggi della OPT: gli stessi numeri dell’attività, senza dati personali, inquadramento, ore e costo. I conteggi comprendono le attività dei professionisti esterni dell’OPT. [Decisione sui conteggi](open-questions.md#q-13-dati-quantitativi-opt)
- Attività, uguale per tutti: nuclei familiari incontrati e accompagnati ai servizi pubblici e privati; destinatari finali donne e uomini; fasce d’età (meno di 18, 18-29, 30-64, 65 anni e più); «di cui» con disabilità, cittadini di paesi terzi, stranieri e minoranze, senza dimora. Ogni numero è obbligatorio, intero, da 0 a 999.999: un numero mancante non diventa zero. Le fasce d’età fanno donne più uomini, ogni «di cui» non supera i destinatari finali e i nuclei accompagnati non superano quelli incontrati. Gli errori arrivano tutti insieme, ciascuno sul proprio campo; il database ripete le stesse quadrature.
- Il Banco consulta un trimestre alla volta, scelto con anno e numero (#472): gli anni proposti sono quelli con almeno una scheda più quello dell’ultimo trimestre concluso, e i trimestri non ancora conclusi non si scelgono. Per il trimestre mostra schede ricevute e attese per operatori e OPT (sono attesi gli account attivi e quelli revocati che hanno inviato), totali di ogni voce per operatori, OPT e insieme, ore e costo per tipologia di operatore. L’elenco degli invii mostra prima chi manca, per nome, poi chi ha inviato, dal cambiamento più recente. I totali sommano numeri dichiarati, non persone distinte.
- Download: ogni scheda in Excel sul modello del committente, identico anche nell’aspetto (una X sulle caselle scelte; la scheda della OPT è lo stesso modello senza dati personali), i totali del trimestre in Excel e un archivio .zip con tutte le schede ricevute. I testi entrano nelle celle come testo, mai come formule.
- Inserimento ministeriale manuale, a partire dai file scaricati.

Rettifiche dei dati inviati (#414, #418). Il Banco apre e chiude due finestre indipendenti dalle Impostazioni › Rettifiche: una per le schede delle OPT e una per quelle degli operatori. Entrambe sono chiuse per impostazione e possono avere una scadenza in ora di Roma, ancora valida nell’istante indicato. Lo stato della finestra (aperta, chiusa o scaduta) lo decide il server con le stesse regole del salvataggio, che le verifica di nuovo al momento dell’invio: chi aveva aperto il modulo prima della chiusura o della scadenza riceve un rifiuto chiaro e i dati già inviati restano com’erano. Solo chi ha inviato la scheda la rettifica, con il modulo precompilato; la rettifica sostituisce tutti i dati con le stesse regole del primo invio, alza di uno la versione e ne registra l’istante. Una rettifica partita da una versione superata è un conflitto. Mentre la finestra di un tipo è aperta, chi ha saltato un trimestre di quel tipo può anche inviarne la scheda per la prima volta. I totali del Banco usano solo i valori in vigore.

API: `GET /api/monitoraggio/schede/modulo?anno&trimestre` (modulo, inquadramento proposto, scheda già inviata e stato delle rettifiche), `POST /api/monitoraggio/schede?anno&trimestre` (primo invio), `GET /api/monitoraggio/schede/mie`, `GET /api/monitoraggio/schede/{id}`, `PUT /api/monitoraggio/schede/{id}?versione=N` (rettifica) e `GET /api/monitoraggio/schede/{id}/excel`. Per il Banco `GET /api/monitoraggio/trimestri` (anni con almeno una scheda, dal più recente), `GET /api/monitoraggio/trimestri/{anno}/{trimestre}` (quadro), `…/invii?tipo=operatori|opt&stato=tutti|inviate|mancanti&testo&pagina&dimensione`, `…/totali.xlsx` e `…/schede.zip`. `GET`/`PUT /api/monitoraggio/configurazione-opt` e `/api/monitoraggio/configurazione-schede` (Banco, dietro lo sblocco delle impostazioni, con la revisione letta in `versioneRecord`). Il registro delle operazioni annota invio e rettifica delle schede e le modifiche delle due finestre.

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

Nell’interfaccia la campanella accanto al cerchio dell’account mostra il numero delle non lette e apre il pannello con i filtri per categoria (Monitoraggio solo per il Banco, Comunicazioni per OPT e operatori) e «Solo non lette». Aprire una notifica non letta la segna come letta. Una notifica di comunicazione o di promemoria apre la pagina del messaggio e applica la modalità di conferma scelta dal Banco. Il numero si aggiorna all’apertura della pagina, al ritorno sulla scheda del browser, all’apertura del pannello e dopo ogni lettura. Restano accanto alle sezioni solo i contatori di lavoro: comunicazioni da confermare, richieste di disponibilità in attesa di risposta e, per il Banco, richieste nuove (#384).
