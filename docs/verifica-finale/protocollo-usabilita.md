# Prove di usabilità da smartphone

Schede per [QS-04A](../quality-scenarios/QS-04A-invio-richiesta-smartphone.md), [QS-04B](../quality-scenarios/QS-04B-dettagli-appuntamento-smartphone.md) e [QS-04C](../quality-scenarios/QS-04C-risposta-disponibilita-smartphone.md). Compilare una copia per ogni versione provata. Le celle vuote indicano dati ancora da acquisire.

## Prima della sessione

- Registrare data e ora, versione e SHA del frontend effettivamente servito, SHA del backend, ambiente, rete, tema e orientamento. Per ogni configurazione assegnare un codice dispositivo, ad esempio D1. Indicare modello, sistema, browser o WebView, versione dell’app se installata e area visibile in pixel CSS.
- Predisporre account e pratiche sintetici. Verificare che il servizio e la rete funzionino. Annotare in anticipo gli esiti corretti su una scheda del facilitatore. Ripristinare le condizioni iniziali per ogni persona.
- Coinvolgere cinque referenti OPT per ciascuna prova A e B e cinque operatori per C. Se gli stessi referenti partecipano ad A e B, registrare l’ordine e alternarlo per limitare l’effetto dell’apprendimento. I codici identificano i tentativi nel verbale. Omettere nomi, recapiti, account e dati personali.
- Leggere la consegna senza indicare il percorso. Una spiegazione sul pulsante o sul passaggio da compiere vale come aiuto. In caso di rinuncia annotare «interrotto» e il tempo trascorso. Distinguere una difficoltà del partecipante da un guasto esterno che invalida la sessione. Conservare traccia di ogni ripetizione e della motivazione.

| Data e ora, fuso | SHA frontend e backend | Ambiente e rete | Dispositivo, sistema e versione | Browser o app e WebView | Pixel CSS, orientamento, tema |
| --- | --- | --- | --- | --- | --- |
| | | | D1 | | |
| | | | D2 | | |

## QS-04A · Inviare una richiesta

**Consegna al referente OPT** — «Accedi con l’utenza di prova e invia al Banco una richiesta per la misura [nome della misura], nel comune di [comune], per [una persona o un nucleo]. Dimmi quando l’invio è confermato».

Partire dalla schermata di accesso con credenziali valide e misura disponibile. Cronometrare dalla prima interazione con la schermata fino alla comparsa della conferma. Confrontare i tre dati salvati con la consegna. Per un successo occorrono invio corretto, conferma, nessun aiuto e **tempo ≤ 120 s**.

| Tentativo | Dispositivo e ordine | Secondi | Misura, comune e tipo corretti? | Conferma? | Aiuto? | Successo? | Difficoltà o riferimento |
| --- | --- | ---: | --- | --- | --- | --- | --- |
| A1 | | | | | | | |
| A2 | | | | | | | |
| A3 | | | | | | | |
| A4 | | | | | | | |
| A5 | | | | | | | |

## QS-04B · Ritrovare un appuntamento

**Consegna al referente OPT** — «Per la pratica [riferimento], indicami quando e dove si terrà l’appuntamento».

Partire dalla pagina iniziale dopo l’accesso. Predisporre più pratiche della stessa OPT, fra cui quella *Confermata* con incontro in presenza. Conservare separatamente la soluzione attesa. Cronometrare dall’inizio della ricerca alla comunicazione di tutti e tre i dati. Per un successo occorrono pratica, data, ora e luogo corretti, nessun aiuto e **tempo ≤ 60 s**.

| Tentativo | Dispositivo e ordine | Secondi | Pratica giusta? | Data, ora e luogo corretti? | Aiuto? | Successo? | Difficoltà o riferimento |
| --- | --- | ---: | --- | --- | --- | --- | --- |
| B1 | | | | | | | |
| B2 | | | | | | | |
| B3 | | | | | | | |
| B4 | | | | | | | |
| B5 | | | | | | | |

## QS-04C · Rispondere a una richiesta di disponibilità

**Consegna all’operatore** — «Per la misura della notifica sei [disponibile o indisponibile]. Comunica al Banco la tua risposta e dimmi quando viene registrata».

Usare un operatore interno o esterno pagato dal Banco, già autenticato. Preparare una pratica *Presa in carico* con notifica presente nell’app. Cronometrare dall’apertura della notifica alla conferma. Per un successo occorrono risposta prevista registrata, conferma, nessun aiuto e **tempo ≤ 60 s**.

| Tentativo | Dispositivo | Secondi | Risposta attesa e registrata | Conferma? | Aiuto? | Successo? | Difficoltà o riferimento |
| --- | --- | ---: | --- | --- | --- | --- | --- |
| C1 | | | | | | | |
| C2 | | | | | | | |
| C3 | | | | | | | |
| C4 | | | | | | | |
| C5 | | | | | | | |

## Controllo dell’interfaccia e decisione

Verificare separatamente a **360 × 800 pixel CSS** che campi, etichette e comandi di ogni percorso siano raggiungibili senza scorrimento orizzontale. Specificare se questo controllo è svolto in emulazione. Le sessioni con le persone si svolgono su smartphone. Registrare eventuali ostacoli e collegare la relativa issue.

| Scenario | Schermate controllate | Dispositivo o emulazione | Tutto raggiungibile senza scorrimento orizzontale? | Evidenza o issue |
| --- | --- | --- | --- | --- |
| QS-04A | Accesso, modulo, conferma | | | |
| QS-04B | Inizio, elenco, dettaglio | | | |
| QS-04C | Notifica, risposta, conferma | | | |

La soglia è **almeno 4 successi su 5 per ciascuno scenario**. Contare un solo tentativo valido per persona e per scenario. Un aiuto, un errore, una rinuncia o il superamento del limite di tempo escludono il successo. Con meno di cinque prove valide lo scenario resta da verificare. Riportare separatamente il controllo del layout ed eventuali difformità. Evitare medie fra gruppi o tempi che nascondano esiti individuali.

| Scenario | Prove valide | Successi su 5 | Con aiuto | Oltre il limite | Esito rispetto alla soglia | Collegamento al verbale compilato |
| --- | ---: | ---: | ---: | ---: | --- | --- |
| QS-04A | | | | | | |
| QS-04B | | | | | | |
| QS-04C | | | | | | |

Riportare i tre esiti nel [registro degli scenari](scenari-qualita.md). La [prova di fluidità #682](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/682) ha metriche tecniche e un campione di dispositivi propri. Tenerne separati i risultati.
