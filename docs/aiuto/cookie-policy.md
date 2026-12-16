# Cookie, memoria del dispositivo e link nelle email

**Analisi del 13 dicembre 2026** sulla base `252aad410` di PICUS.
[Testo mostrato nell’app](../../src/main/resources/templates/aiuto/cookie-policy.html)
· [Trattamento dei dati personali](privacy-policy.md).

## Esito per la revisione

La sessione e l’accesso persistente svolgono compiti diversi. La seconda
funzione opera automaticamente dopo ogni login. È il punto prioritario da
risolvere prima dell’esercizio. L’avviso al login rende il comportamento
visibile senza cambiare la scelta di prodotto descritta in
[ADR-013](../adr/ADR-013-resta-connesso-sul-dispositivo.md).
L’avviso e l’uscita successiva non raccolgono un consenso preventivo.
Login, manuale e informative mostrano la durata configurata in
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
| `picus.lista.…` · [elenchi](../../src/main/resources/static/js/elenco-paginato.js) | Account ed elenco, testo cercato, date, filtri, ordinamento e pagina nella scheda. | Documentare la necessità per la navigazione richiesta. Evitare ricerche nominative persistenti e valutare pulizia all’uscita. |
| `picus.lista.….ritorno` · [ritorno alla pratica](../../src/main/resources/static/js/ritorno-richiesta.js) | Quando si apre una pratica, la scheda memorizza in `sessionStorage` il suo identificativo e la posizione della riga, separati per account ed elenco. | Al ritorno PICUS può riportare la riga nella posizione precedente. Alla rilettura imposta il valore a `null`. |
| `picus:invio-pendente:…` e `picus:invio-da-verificare:…` · [invio](../../src/main/resources/static/js/nuova-richiesta.js) | Riferimenti, impronte e stato dei tentativi per account nella scheda. La verifica può lasciare riferimenti inattivi. | Funzione di integrità a tutela dall’invio doppio. Evitare di cancellare alla cieca un tentativo irrisolto. Predisporre riconciliazione prima del cambio di utente. |
| `picus.pagina-aggiornata` e `picus.ricaricaVersione` · [ripresa](../../src/main/resources/static/js/pagina-aggiornata.js) e [ricarica](../../src/main/resources/static/js/ricarica-versione.js) | URL, focus e ora per la ripresa, rimossi alla lettura. Istante dell’ultimo tentativo per evitare ricariche cicliche. Finestre di 10 e 60 secondi in `sessionStorage`. | Uso funzionale breve. La finestra di validità non garantisce la rimozione fisica. Evitare URL che includano riferimenti a pratiche se basta un percorso ridotto. |
| Cache HTTP · [risorse](../../src/main/java/it/unina/picus/shared/ConfigurazioneRisorseStatiche.java) e foto OPT in `PosizioniErogatoriController` | Riutilizzo fino a 7 giorni per la cartografia e 365 per JS, CSS e foto OPT versionati. Cache privata per la foto. | La freschezza della cache non garantisce la cancellazione. Valutare una durata più breve o riconvalida per le immagini su postazioni condivise. |

Il browser applica `HttpOnly` e `SameSite=Lax` ai due cookie. In esercizio
mantenere HTTPS e `Secure`. L’impostazione `PICUS_COOKIE_SECURE=false` è per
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

**Clic sul pulsante dell’avviso.** Il link «Leggi la comunicazione» porta un codice casuale per
destinatario (`?da-email=`), lo stesso per tentativi e solleciti. PICUS registra la data del primo clic
solo quando l’account destinatario ha già fatto l’accesso, poi reindirizza all’indirizzo senza codice
([servizio](../../src/main/java/it/unina/picus/comunicazioni/interno/applicazione/ServizioLetturaComunicazioni.java)).
Un link aperto da filtri antispam, anteprime o da un’altra persona non conta. Il Banco vede, per
comunicazione, quante persone hanno ricevuto un’email con il pulsante e quante l’hanno aperta da lì, senza nomi
([riepilogo](../../src/main/java/it/unina/picus/comunicazioni/interno/persistenza/RiepilogoLetturaJdbc.java)).
Le email spedite prima della V92 non avevano il codice: conservano la data di consegna ma restano fuori dal
conteggio, e una comunicazione senza email con il pulsante risulta «Non misurabile». Il clic non conferma la
lettura e il Banco non vede chi l’ha fatto. Non si usano cookie né memorie del dispositivo.

**Verifica prima dell’esercizio.** La data del primo clic è un dato per destinatario, conservato con
l’avviso. In una comunicazione con pochi destinatari il totale può far capire chi ha cliccato. Il
titolare valuti base giuridica e obblighi di informazione (art. 13 GDPR) per questo conteggio.

## Verifica su ogni ambiente

1. Usare un profilo pulito. Osservare richieste e memorie prima e dopo login,
   ripristino, scadenza, cambio di utente e uscita, sia con password sia con
   passkey. Escludere dai verbali credenziali, valori di cookie e URL con codici.
2. Controllare che la richiesta dello stato ometta le credenziali. Verificare
   separatamente aggiornamenti GitHub, preferenze dell’app installata, WebView,
   permessi, inizializzazione del software Firebase, token e anteprime di sistema.
   Il permesso di mostrare notifiche non equivale a consenso generale al trattamento.
3. Per la posta provare impostazione iniziale, esclusione, riattivazione, spegnimento,
   testo semplice, soglia e scadenza. Ispezionare anche eventuali tracce nel
   proxy, nel sistema di invio e nei backup. Il fatto che la tabella delle
   metriche non registri IP e programma di posta non esclude altri log.
