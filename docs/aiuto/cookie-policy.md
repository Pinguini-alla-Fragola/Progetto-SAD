# Cookie policy di PICUS (bozza 0.1)

> Bozza da concordare con il committente, non pubblicata: nel menu Aiuto la
> voce resta «In arrivo». I punti aperti sono in fondo. La descrizione tecnica
> vale per la versione corrente di PICUS.

## Cosa usa PICUS

PICUS usa cookie tecnici e di prima parte: quello della sessione e, solo se
l'utente lo sceglie all'accesso, quello per restare connessi sul dispositivo.
Usa anche la memoria del browser per alcune preferenze dell'interfaccia. Non usa cookie di profilazione, di
statistica o di terze parti: caratteri, icone, mappe e script sono serviti
dall'installazione stessa.

## Cookie

| Nome | Scopo | Durata | Attributi |
| --- | --- | --- | --- |
| `JSESSIONID` | Tiene aperta la sessione dopo l'accesso e protegge i moduli dalle richieste contraffatte, compreso il modulo di accesso | Fino alla chiusura del browser. La sessione si chiude dopo 30 minuti senza attività e comunque 8 ore dopo l'accesso | `HttpOnly`, `Secure`, `SameSite=Lax` |
| `PICUS_RESTA_CONNESSO` | Solo se all'accesso si sceglie «Resta connesso su questo dispositivo»: riapre la propria area senza ripetere l'accesso | 30 giorni dall'ultimo utilizzo. Si cancella all'uscita; cambio della password e revoca dell'account lo rendono inutilizzabile | `HttpOnly`, `Secure`, `SameSite=Lax` |

I cookie non contengono dati personali: `JSESSIONID` è un identificativo
casuale della sessione, che resta sul server; `PICUS_RESTA_CONNESSO` contiene
l'identificativo del dispositivo e un codice casuale che cambia a ogni
riapertura, di cui il server conserva solo un'impronta. Su un dispositivo
condiviso conviene lasciare l'opzione spenta, oppure uscire quando si ha
finito.

## Memoria del browser

| Chiave | Tipo | Scopo | Durata |
| --- | --- | --- | --- |
| `picus.sidebar` | `localStorage` | Ricorda se il menu laterale dell'area di lavoro è aperto o chiuso | Finché l'utente non la cancella dal browser |
| `picus.lista.…` | `sessionStorage` | Ricorda filtri e pagina degli elenchi delle richieste | Fino alla chiusura della scheda |
| `picus:invio-pendente:…`, `picus:invio-da-verificare:…` | `sessionStorage` | Evitano di registrare due volte la stessa richiesta se l'invio va ripetuto: contengono un riferimento casuale e un'impronta, mai la descrizione | Fino alla chiusura della scheda |

Tema dell'interfaccia e stato di lettura delle notifiche sono salvati
sull'account, non nel browser.

## Consenso

Cookie e memoria del browser servono solo a far funzionare il servizio
richiesto dall'utente: per questo PICUS non mostra un banner e non chiede
il consenso (art. 122 del Codice privacy e linee guida del Garante del
10 giugno 2021).

## Come gestirli

Le impostazioni del browser permettono di vedere e cancellare cookie e
memoria del sito. Bloccare `JSESSIONID` impedisce l'accesso a PICUS;
cancellare `PICUS_RESTA_CONNESSO` fa solo chiedere di nuovo l'accesso alla
prossima apertura; cancellare le altre chiavi riporta solo l'interfaccia alle
scelte predefinite.

## Punti aperti per il committente

- Titolare del trattamento e contatti da riportare nell'informativa.
- Conferma che l'installazione in esercizio non aggiunge strumenti di terze
  parti, per esempio statistiche o contenuti esterni nel reverse proxy.
- Conferma del riferimento normativo e della data di pubblicazione.
