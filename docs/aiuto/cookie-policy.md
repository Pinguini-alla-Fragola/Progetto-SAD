# Cookie, memoria del dispositivo e link nelle email

**Informativa del 14 dicembre 2026**. Verifica del login del 16 dicembre 2026 su `87a3a481f`.
[Testo mostrato nell’app](../../src/main/resources/templates/aiuto/cookie-policy.html)
· [Trattamento dei dati personali](privacy-policy.md).

## Esito per la revisione

La sessione e l’accesso persistente svolgono compiti diversi. La seconda
funzione opera automaticamente dopo ogni login. È il punto prioritario da
risolvere prima dell’esercizio (vedi [ADR-013](../adr/ADR-013-resta-connesso-sul-dispositivo.md)).
In demo il [login](../../src/main/resources/templates/login.html) rimanda alle
due informative senza indicare la durata dell’accesso. Il testo sotto i
pulsanti non offre una scelta separata sull’accesso persistente.
Il manuale e le due informative mostrano la durata configurata in
`picus.utenze.resta-connesso.durata`, la stessa usata per il cookie.
I 30 giorni riportati nell’analisi sono il valore predefinito.

La verifica ha riguardato il codice, la configurazione standard e il flusso
web locale. Non copre i cookie eventualmente aggiunti a monte da accesso alla
demo, proxy, protezioni antiabuso, strumenti di assistenza o piattaforme
di distribuzione. Ogni installazione richiede un controllo proprio.

## Due verifiche giuridiche distinte

1. **Scrittura o lettura del terminale.** L’art. 122 del
   [Codice privacy](https://www.garanteprivacy.it/documents/10160/0/Codice%2Bin%2Bmateria%2Bdi%2Bprotezione%2Bdei%2Bdati%2Bpersonali%2B%28Testo%2Bcoordinato%29)
   attua la disciplina ePrivacy. Valutare ogni operazione, anche se riguarda
   informazioni prive di nome, memoria diversa dai cookie o un’app. L’esenzione
   riguarda la sola trasmissione o quanto è strettamente necessario al servizio
   espressamente richiesto. Per gli altri usi serve una scelta preventiva
   informata, libera, specifica e inequivocabile. Durata, soggetti che
   accedono e finalità contano anche per gli strumenti propri.
   [Garante, linee guida del 10 giugno 2021](https://www.garanteprivacy.it/home/docweb/-/docweb-display/docweb/9677876)
   e [EDPB 2/2023, versione finale](https://www.edpb.europa.eu/documents/guideline/guidelines-22023-on-technical-scope-of-art-53-of-eprivacy-directive_en).
2. **Uso dei dati personali.** Codici di sessione, riferimenti di dispositivo,
   token e impronte possono essere ricondotti a un account. Per queste
   operazioni documentare anche base, minimizzazione, accessi, scadenze e
   diritti ai sensi del [GDPR, considerando 26 e 30 e artt. 4–7, 13 e 25](https://eur-lex.europa.eu/legal-content/IT/TXT/?uri=CELEX%3A32016R0679).
   L’interesse legittimo non supplisce al consenso quando l’art. 122 lo esige.

## Inventario e valutazione

| Meccanismo ed evidenza | Contenuto e durata standard | Valutazione e intervento |
| --- | --- | --- |
| `JSESSIONID` · [configurazione](../../src/main/resources/application.yml) e [controllo della sessione](../../src/main/java/it/unina/picus/utenze/web/VerificaSessioneFilter.java) | Sessione e protezione dei moduli già al login. Cookie di sessione. Inattività 30 minuti, limite assoluto della sessione autenticata 8 ore. | Esenzione tecnica sostenibile per la sessione richiesta. Informare anche prima dell’accesso. Verificare che non abbia altri usi. |
| `PICUS_RESTA_CONNESSO` · [emissione e ripristino](../../src/main/java/it/unina/picus/utenze/web/RestaConnessoFilter.java) e [archivio logico](../../src/main/java/it/unina/picus/utenze/interno/applicazione/ServizioAccessiPersistenti.java) | ID dispositivo e segreto casuale, impronta lato server. Login password e passkey. Scadenza mobile di 30 giorni dal ripristino, rotazione del segreto, pulizia giornaliera dei dispositivi scaduti. | Rischio elevato sui dispositivi condivisi. La navigazione ordinaria funziona con la sola sessione. Rendere la persistenza facoltativa prima dell’emissione. |
| `picus.sidebar` · [menu](../../src/main/resources/static/js/workspace.js) | Preferenza di interfaccia in `localStorage`, condivisa nello stesso profilo del browser fino a sostituzione o rimozione. | Il clic richiede di aprire o chiudere il menu. Per memorizzarlo oltre la sessione chiarire la scelta, limitare la durata o passare alla sola scheda. |
| `picus:bozza-comunicazione:…` · [editor](../../src/main/resources/static/js/editor-visuale.js) e [uscita](../../src/main/resources/static/js/area-client.js) | Oggetto e testo di una comunicazione non inviata del Banco, per account, in `localStorage`. Mai allegati o destinatari. Rimossa con l’invio, con «Scarta la bozza» e con «Esci». Oltre 7 giorni dall’ultima modifica si scarta alla lettura. | Funzione richiesta da chi scrive, utile dopo una chiusura involontaria. La scadenza vale alla lettura: se l’editor non si riapre il testo resta fino a «Esci» o alla pulizia del browser. |
| `picus.lista.…` · [elenchi](../../src/main/resources/static/js/elenco-paginato.js) | Account ed elenco, testo cercato, date, filtri, ordinamento e pagina nella scheda. | Documentare la necessità per la navigazione richiesta. Evitare ricerche nominative persistenti e valutare pulizia all’uscita. |
| `picus.lista.….ritorno` · [ritorno alla pratica](../../src/main/resources/static/js/ritorno-richiesta.js) | Quando si apre una pratica, la scheda memorizza in `sessionStorage` il suo identificativo e la posizione della riga, separati per account ed elenco. | Al ritorno PICUS può riportare la riga nella posizione precedente. Alla rilettura imposta il valore a `null`. |
| `picus:invio-pendente:…` e `picus:invio-da-verificare:…` · [invio](../../src/main/resources/static/js/nuova-richiesta.js) | Riferimenti, impronte e stato dei tentativi per account nella scheda. La verifica può lasciare riferimenti inattivi. | Funzione di integrità a tutela dall’invio doppio. Evitare di cancellare alla cieca un tentativo irrisolto. Predisporre riconciliazione prima del cambio di utente. |
| `picus.pagina-aggiornata` e `picus.ricaricaVersione` · [ripresa](../../src/main/resources/static/js/pagina-aggiornata.js) e [ricarica](../../src/main/resources/static/js/ricarica-versione.js) | URL, focus e ora per la ripresa, rimossi alla lettura. Istante dell’ultimo tentativo per evitare ricariche cicliche. Finestre di 10 e 60 secondi in `sessionStorage`. | Uso funzionale breve. La finestra di validità non garantisce la rimozione fisica. Evitare URL che includano riferimenti a pratiche se basta un percorso ridotto. |
| Cache HTTP · [risorse](../../src/main/java/it/unina/picus/shared/ConfigurazioneRisorseStatiche.java) e foto OPT in `PosizioniErogatoriController` | Riutilizzo fino a 7 giorni per la cartografia e 365 per JS, CSS e foto OPT versionati. Cache privata per la foto. | La freschezza della cache non garantisce la cancellazione. Valutare una durata più breve o riconvalida per le immagini su postazioni condivise. |

La sezione espandibile dell’informativa riunisce i nomi dei cookie e delle
chiavi di memoria. Le impostazioni per la verifica tecnica sono comuni ai
due cookie. `HttpOnly` ne impedisce la lettura dagli script della pagina,
`SameSite=Lax` ne limita l’invio nelle richieste provenienti da altri siti
e `Secure` ne limita la trasmissione a HTTPS. In esercizio mantenere HTTPS
e `Secure`. L’impostazione `PICUS_COOKIE_SECURE=false` è per
sviluppo locale. Il cambio password e la revoca rendono inutilizzabile il
ripristino precedente. Le letture automatiche e il flusso di aggiornamento
non prolungano da soli la sessione. «Esci» invalida il dispositivo corrente.
Memoria della scheda, cache e file esportati hanno cicli di vita separati.

### Scelta consigliata per il prossimo rilascio

Il [parere 04/2012 del Gruppo Articolo 29, §§ 3.2 e 3.6](https://ec.europa.eu/justice/article-29/documentation/opinion-recommendation/files/2012/wp194_en.pdf)
distingue l’autenticazione di sessione dal mantenimento dell’accesso tra
sessioni e valuta anche la persistenza delle preferenze. È un criterio
interpretativo da applicare alla configurazione effettiva.

- Offrire «Resta connesso su questo dispositivo per 30 giorni» inizialmente
  disattivato, indicando il rinnovo e il rischio su dispositivi condivisi.
  Permettere password e passkey alle stesse condizioni anche in caso di rifiuto.
- Applicare la scelta sul server a tutti i canali, comprese API e app.
  Gestire i dispositivi già registrati nella transizione. Prevedere revoca
  semplice e prova della scelta, limitata alla finalità e al periodo necessari.
- Se si mantengono soltanto operazioni esenti, resta l’obbligo di informare.
  Evitare un banner generico che non impedisca preventivamente gli usi
  facoltativi. Per qualunque uso soggetto a consenso, niente caselle preselezionate
  né consenso desunto dalla prosecuzione. [Corte di giustizia, Planet49, C‑673/17](https://curia.europa.eu/site/upload/docs/application/pdf/2019-10/cp190125it.pdf).

## Aperture delle email

Gli avvisi email non contengono più immagini di misurazione ([#262](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/262)):
il conteggio con il pixel è stato tolto con la migrazione
[V92](../../src/main/resources/db/migration/V92__clic_email_comunicazioni.sql), insieme alle preferenze
di esclusione e all’informativa specifica.

**Clic sul pulsante dell’avviso.** I link «Leggi la comunicazione» e «Leggi il promemoria» portano
un codice casuale per destinatario e comunicazione (`?da-email=`), lo stesso per tentativi e solleciti.
PICUS registra data e ora del primo clic solo dopo l’accesso con l’account destinatario,
poi reindirizza all’indirizzo senza codice
([servizio](../../src/main/java/it/unina/picus/comunicazioni/interno/applicazione/ServizioLetturaComunicazioni.java)).
Anteprime e filtri senza sessione del destinatario, altri account e clic successivi non contano.
Il Banco vede, per comunicazione, a quanti destinatari PICUS ha inviato un’email con il link
e quanti lo hanno usato, senza nomi
([riepilogo](../../src/main/java/it/unina/picus/comunicazioni/interno/persistenza/RiepilogoLetturaJdbc.java)).
La [coda degli avvisi](../../src/main/java/it/unina/picus/comunicazioni/interno/persistenza/CodaAvvisiEmailJdbc.java)
registra il passaggio al server di posta, che non prova l’arrivo nella casella. Un clic valido
conferma inoltre che il link è stato inviato. Le email precedenti alla V92 non avevano il codice.
Il destinatario entra nel conteggio solo con un nuovo invio riuscito che include il link, anche
un sollecito, o con un clic valido. Se manca qualunque invio con il link, la comunicazione
risulta «Non misurabile». Il clic e la conferma di
lettura sono dati separati. Aprire il contenuto in PICUS può confermare la lettura, a prescindere
dal canale usato per raggiungerlo. Il collegamento è presente anche nella
[versione in testo semplice](../../src/main/java/it/unina/picus/shared/ModelloEmailLink.java).

**Verifica prima dell’esercizio.** La data del primo clic è un dato per destinatario, conservato con
l’avviso. In una comunicazione con pochi destinatari il totale può far capire chi ha cliccato. Il
titolare deve definire la durata, valutare la necessità del dato individuale e indicare finalità,
base giuridica e diritti prima della raccolta.

Il conteggio non aggiunge cookie. Il codice nel link resta uno strumento di tracciamento.
Le [linee guida EDPB 2/2023, § 3.1, punti 49–51](https://www.edpb.europa.eu/system/files/documents/2024-10/edpb_guidelines_202302_technical_scope_art_53_eprivacydirective_v2_en_0.pdf#page=13)
includono nell’ambito dell’art. 5, par. 3 della direttiva ePrivacy sia l’invio di link con
identificatori sia la raccolta del codice restituito dal dispositivo. Prima dell’esercizio,
verificare separatamente l’art. 122 del Codice privacy. Distinguere l’accesso alla comunicazione
richiesta dall’analisi dell’utilità delle email. In assenza di un’esenzione documentata, usare
link privi del codice di conteggio fino al consenso preventivo. Il legittimo interesse ipotizzato
per il trattamento successivo non sostituisce questo passaggio.

## Verifica su ogni ambiente

1. Usare un profilo pulito. Osservare richieste e memorie prima e dopo login,
   ripristino, scadenza, cambio di utente e uscita, sia con password sia con
   passkey. Escludere dai verbali credenziali, valori di cookie e URL con codici.
2. Controllare che la richiesta dello stato ometta le credenziali. Verificare
   separatamente aggiornamenti GitHub, preferenze dell’app installata, WebView,
   permessi, inizializzazione del software Firebase, token e anteprime di sistema.
   Il permesso di mostrare notifiche non equivale a consenso generale al trattamento.
3. Provare l’avviso e il sollecito, in HTML e in testo semplice. Verificare che
   la sola apertura dell’email, un altro account e l’accesso diretto da PICUS
   non contino. Ripetere il clic con l’account destinatario anche dopo il login.
   Controllare che sia contato una sola volta e che l’indirizzo finale sia privo
   del codice. Verificare entrambe le modalità di conferma della lettura.
   Controllare che i codici dei link non finiscano in log, statistiche o segnalazioni.
