# Registro dei chiarimenti

Qui teniamo traccia delle domande ancora aperte e delle risposte che hanno
chiarito i requisiti. Lo stato delle issue è nella bacheca
[Domande al committente](https://github.com/orgs/Pinguini-alla-Fragola/projects/2/views/3).

## Q-01 Continuità del referente OPT

L'OPT aggiorna il referente dal proprio profilo. Il Banco cambia l'email
di accesso sulla stessa utenza. Il passaggio conserva l'identità
organizzativa e le richieste già inviate. [Decisione #65](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/65#issuecomment-7039345336) · [Regole applicate a referente ed email](regole-accessi.md#referente-email-di-accesso-e-riattivazione)

## Q-02 Modulo minimo della richiesta

Per il team sono obbligatori misura, tipo di destinatario (persona o nucleo)
e comune. La descrizione è facoltativa e va scritta senza identificativi
degli assistiti. Restano da precisare le validazioni di dettaglio.
[#48](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/48)

## Q-03 Disponibilità preventiva

La [#73](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/73) tratta il calendario come facoltativo. Nella versione della quarta review, le [fasce settimanali per misura](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/652) guidano la [scelta di data e ora](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/656). La disponibilità effettiva si verifica sulla singola richiesta. Le fasce non riservano posti.

## Q-04 Confine e annullamento

La [matrice di annullamento](regole-funzionali.md#matrice-di-annullamento)
indica chi può annullare. Il motivo è facoltativo solo quando la richiesta è
Creata. Restano da definire il formato del motivo e chi può leggerlo.
[#37](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/37) · [#54](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/54)

## Q-05 Storico dopo revoca

La revoca blocca l'accesso. Il Banco può consultare lo storico per cinque anni
dalla revoca. Alla scadenza il requisito prevede la cancellazione automatica.
La guida operativa distingue i controlli già attivi sulla visibilità e sul
profilo dalla cancellazione ancora da completare nei moduli.
[Decisione #42](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/42#issuecomment-7039377919) · [Esercizio e trattamento dei dati](../esercizio-e-privacy.md)

## Q-06 Scheda personale e controlli

La scheda trimestrale personale riguarda gli operatori del Banco, inclusi
gli esterni pagati dal Banco. Il tracciato vigente raccoglie conteggi, ore
e costo orario lordo, senza firma. Le categorie possono sovrapporsi. Il Banco
abilita le correzioni e può fissarne la scadenza. La correzione sostituisce
il valore precedente nel riepilogo. La migrazione V71 introduce la scheda del committente per operatori e OPT.
[Regole di compilazione](regole-funzionali.md#comunicazioni-e-monitoraggio)
[Decisione #41](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/41#issuecomment-7039387094) · [Tracciato](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/363)

## Q-07 Qualità e dimensionamento

Il team ha definito carichi e soglie per gli
[scenari di qualità](../quality-scenarios/README.md). Il PO deve ancora
confermare che rappresentino i picchi di utilizzo, le priorità di ripristino
e i tempi accettabili per il Banco. Le misure sul monolite del 7 dicembre e le
condizioni di prova sono raccolte nelle
[evidenze di collaudo](../quality-scenarios/verifiche-architettura.md).

## Q-08 Ricezione delle comunicazioni

Il Banco può scrivere a tutte le OPT, a tutti gli operatori o a un gruppo di
destinatari. Il Banco sceglie la conferma all’apertura o con il pulsante e vede
quando è arrivata la prima conferma. Restano da definire i limiti degli
allegati e la composizione dei gruppi.
[ADR-005](../adr/ADR-005-destinatari-e-riscontri-comunicazioni.md) ·
[#21](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/21) · [#55](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/55)

## Q-09 Negoziazione dell’appuntamento

Chiarita su #38 e realizzata con #398: il Banco invia la prima proposta,
l’altra parte dà l’assenso o la sostituisce con una nuova, una sola proposta
è corrente e la modalità segue l’assegnazione, anche a distanza. La conferma
resta del Banco (#52). Regole in
[Richiesta e accordo](regole-funzionali.md#richiesta-e-accordo).
[#38](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/38)

## Q-10 Priorità degli erogatori

**Chiusa il 13 dicembre 2026.** Il Product Owner (CapHello) ha confermato
le regole per la [scelta dell’erogatore](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/49)
e il [confronto dei carichi](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/662).

Il Banco sceglie chi contattare, un erogatore alla volta. Fra i candidati
compatibili si applicano prima le precedenze territoriali e di tipologia
descritte nelle [regole funzionali](regole-funzionali.md#richiesta-e-accordo).
Fra candidati equivalenti precede chi ha meno appuntamenti confermati.
A parità di carico si usa l’ordine alfabetico del nome visualizzato e,
a parità di nome, l’identificativo univoco. Questi ultimi due criteri
rendono stabile la lista e lasciano i candidati a pari merito.

- **Confermati.** Per ciascun erogatore si contano tutti gli appuntamenti
  confermati con inizio uguale o successivo all’istante corrente, senza
  limite futuro. L’appuntamento esce dal conteggio appena si supera l’ora
  di inizio o appena viene annullato.
- **Da fissare.** Ogni pratica assegnata in programmazione compare una
  volta, indipendentemente dalle proposte, e non influisce sull’ordine.
  Alla conferma passa fra i confermati. Il rifiuto della pratica o
  l’annullamento la escludono dal conteggio.

I due valori tornano a zero indipendentemente quando esce l’ultimo impegno
del rispettivo insieme. Il cambio di giorno non azzera il carico. Lo storico
resta invariato.

## Q-11 Account degli operatori

Gli operatori del Banco, interni ed esterni pagati dal Banco, hanno account
personali. La OPT risponde e riceve assegnazioni con il proprio account anche
quando affida il servizio a un professionista esterno. Queste attività
concorrono ai conteggi organizzativi descritti in
[Q-13](#q-13-dati-quantitativi-opt).
[#40](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/40) · [#45](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/45#issuecomment-6708235623)

## Q-12 Utenze del Banco

La #64 assegna al Banco la gestione delle utenze. Per coordinamento e
amministrazione si usa l'account Banco condiviso descritto in
[Q-21](#q-21-titolarità-dellaccount-del-banco). Gli operatori compilano la
scheda personale con il proprio account Operatore.
[#64](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/64) · [Regole comuni](regole-accessi.md#account-e-permessi)

## Q-13 Dati quantitativi OPT

Le OPT includono nei conteggi trimestrali le attività dei propri professionisti
esterni. L'attribuzione fra più OPT è fuori perimetro. Ogni numero è obbligatorio, anche quando vale zero. Il Banco può aprire una finestra di correzione.
L'eventuale identificazione dei professionisti è un quesito distinto.
[Decisione #41](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/41#issuecomment-7039387094) · [Quesito #185](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/185)

## Q-14 Conservazione delle schede

La decisione sulla conservazione riguarda anche le copie che rimangono in
PICUS dopo l'inserimento nel portale ministeriale. La decorrenza è la data
di revoca dell'utenza. Per durata, accesso allo storico e stato di attuazione
vedere [Q-05](#q-05-storico-dopo-revoca).

## Q-15 Riattivazione e manutenzione profili

Il CSV conserva lo stato revocato. Solo il Banco riattiva la stessa utenza OPT
o Operatore. L'email resta riservata a quell'account. Occorre un nuovo accesso.
Entro il periodo di conservazione l'OPT ritrova il profilo, alla scadenza
sede, foto e referente vengono svuotati alla riattivazione.
[Decisione #65](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/65#issuecomment-7039345336) · [Regole di riattivazione](regole-accessi.md#referente-email-di-accesso-e-riattivazione)

## Q-16 Credenziali e link

La #34 conferma password di almeno 12 caratteri, link di attivazione valido
72 ore, link di recupero valido 15 minuti e attesa di 60 secondi dopo cinque
accessi falliti in cinque minuti. Per i limiti ulteriori sui reinvii vedere le
[regole di accesso](regole-accessi.md). [Decisione #34](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/34#issuecomment-7039380056)

## Q-17 Indicazione del rifiuto

La #36 ha chiarito che basta il messaggio «Nessun erogatore disponibile»,
anche automatico. Il motivo dell’annullamento è trattato in
[Q-04](#q-04-confine-e-annullamento).
[#36](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/36)

## Q-18 Subentro nelle pratiche dopo revoca

La revoca dell'erogatore assegnato annulla automaticamente le sue richieste
In programmazione e Confermate. PICUS registra il motivo, avvisa i soggetti
coinvolti e conserva lo storico. La ricerca rimane chiusa.
[Decisione #67](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/67#issuecomment-7039390192)

## Q-19 Erogatore senza risposta

La #66 ha chiarito che il Banco ritira con un comando il contatto in attesa,
senza scadenza automatica, e la richiesta resta Presa in carico. L’erogatore
riceve un avviso di ritiro. Se prova a rispondere dopo, la risposta è respinta
e riceve un avviso di risposta tardiva. Per la stessa richiesta quell’erogatore
non viene più proposto né assegnato. L’annullamento della richiesta ritira allo
stesso modo i contatti rimasti aperti.
[#66](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/66)

## Q-20 Catalogo ritirato e attività pregresse

Il ritiro di un’offerta o la disattivazione di una misura lascia intatti i
riferimenti già registrati. Deciso il 10 dicembre 2026: le pratiche già aperte
su una misura poi disattivata proseguono, e il Banco può ancora cercare e
contattare gli erogatori abilitati. Resta da stabilire come rendicontare
l’attività già svolta.

## Q-21 Titolarità dell’account del Banco

Il Banco usa un solo account per il coordinamento e le funzioni del Banco,
gestito in autonomia dai suoi dipendenti. Nel registro l'attore è l'account
con cui è stato eseguito il comando. [Decisione #84](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/84#issuecomment-7039391635)

## Q-22 Ciclo di vita da confermare

Il codice segue già queste regole, che né l’[ADR-002](../adr/ADR-002-ciclo-di-vita-richiesta.md) né le
[regole funzionali](regole-funzionali.md) dichiarano. Il team deve confermarle o chiedere un cambiamento, che diventa
un intervento separato.

- L’erogatore assegnato conserva consultazione e annullamento anche quando la pratica è Rifiutata.
- Il rifiuto durante la trattativa non avvisa l’erogatore assegnato.
- L’assegnazione non manda un avviso dedicato all’erogatore.
- Una Confermata resta annullabile anche dopo la data dell’appuntamento.
- Alla chiusura le proposte di appuntamento ancora aperte non vengono segnate come superate.
- Nessuna regola per le pratiche aperte di una OPT titolare revocata (vedi [Q-18](#q-18-subentro-nelle-pratiche-dopo-revoca)).
- Lo storico delle transizioni registra stato e istante, non il comando che le ha causate.
