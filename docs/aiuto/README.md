# Manuale e informative di PICUS

Il menu **Account → Aiuto** è disponibile a Banco, OPT e operatori
([#422](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/422)).
I testi correnti sono nei template. Le analisi per la revisione tecnica e
giuridica sono separate, così non si mantengono due copie delle informative.

| Pagina | Accesso | Versione | Materiale di revisione |
| --- | --- | --- | --- |
| [Manuale d’uso](../../src/main/resources/templates/aiuto/manuale.html) · `/aiuto/manuale` | Riservato, per ruolo | 14 dicembre 2026 | Indice per ruolo, esempi e mappa interattiva del Banco |
| [Cookie policy](../../src/main/resources/templates/aiuto/cookie-policy.html) · `/aiuto/cookie-policy` | Solo in demo, anche senza account | 14 dicembre 2026, prova | [Cookie, memoria locale e link nelle email](cookie-policy.md) |
| [Privacy policy](../../src/main/resources/templates/aiuto/privacy-policy.html) · `/aiuto/privacy-policy` | Solo in demo, anche senza account | 14 dicembre 2026, prova | [Trattamenti, basi giuridiche e rischi](privacy-policy.md) |

## Manuale d’uso

Il ruolo della sessione determina i capitoli resi sul server. L’indice,
il selettore mobile e i collegamenti precedente/successivo usano le stesse
ancore. Senza JavaScript i capitoli restano leggibili in sequenza.

La mappa didattica illustra una richiesta di sostegno scolastico a Pozzuoli
con un’OPT di esempio e due operatori esterni a Quarto. Non legge pratiche
o posizioni degli utenti. Il disegno usa i [confini ISTAT 2026](../../src/main/resources/static/dati/comuni-campania-istat-2026.json)
rielaborati in proiezione di Mercatore ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/))
e la posizione del [municipio](../../src/main/resources/static/dati/municipi-campania.json)
(© [OpenStreetMap contributors](https://www.openstreetmap.org/copyright), ODbL).

## Disponibilità delle informative

Solo il profilo Spring `demo` espone i testi per il **collaudo con dati sintetici**.
Fuori dalla demo il menu mostra «In arrivo» per entrambe le voci e le altre
pagine omettono i collegamenti. Un accesso diretto senza sessione rimanda
al login. Per chi ha effettuato l’accesso il server risponde 404.
Per pubblicare i testi in esercizio occorre acquisire la versione approvata
dal committente con il PO ([#423](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/423))
e aggiornare la regola di pubblicazione. Il profilo `demo` crea account di
prova e va mantenuto fuori dall’esercizio.

In demo le pagine sono raggiungibili anche da accesso, attivazione, recupero
password e dai due testi legali. Una sessione scaduta o revocata viene chiusa
prima di servire le informative senza dati personali dell’account.
Leggerle non registra consensi. I Termini mantengono il proprio identificativo in
[`TestoLegale`](../../src/main/java/it/unina/picus/utenze/interno/dominio/TestoLegale.java).
Il conteggio dei clic sul pulsante delle email è descritto nella
[verifica sui link](cookie-policy.md#aperture-delle-email).

## Prima di autorizzare l’esercizio

| Decisione o prova necessaria | Chi deve fornirla |
| --- | --- |
| Identificare il gestore della demo anche per IP e log. Confermare denominazione, ruoli, recapiti e RPD per il servizio in Campania. | Gestore della demo e Banco |
| Fissare una base per ogni finalità e rapporto, verificare gli obblighi sul lavoro, le condizioni per dati particolari e la necessità della valutazione d’impatto. | Titolare con referente legale ed eventuale RPD |
| Risolvere l’accesso persistente automatico, verificare preferenze locali e conteggio dei clic nelle email, controllare i log effettivi. | PO, sviluppo e gestore |
| Censire fornitori, Paesi e garanzie. Approvare e collaudare tempi, cancellazioni e ripristini su entrambe le basi dati. | Banco e gestore |
| Informare anche chi non ha account. Approvare, datare e archiviare ogni testo, con prova della decisione e relativa configurazione. | Banco e PO |

## Manutenzione e collaudo

1. Aggiornare il testo in [`templates/aiuto`](../../src/main/resources/templates/aiuto/).
   Il manuale usa `manuale-comune.html` e un capitolo per ruolo. Le informative
   usano la pagina comune `informativa.html`, con testata personale solo in
   presenza dell’account verificato. Mantenere indice, titoli e ancore coerenti.
2. Aggiornare la data in [`ContenutoAiuto`](../../src/main/java/it/unina/picus/utenze/web/ContenutoAiuto.java),
   la tabella e i test. Rimuovere l’avviso di prova soltanto sui testi
   approvati. Conservare traccia della versione comunicata agli interessati.
3. Controllare i due GET di [InformativeAiuto](../../src/main/java/it/unina/picus/utenze/web/InformativeAiuto.java),
   condivisi da `RegoleHttpUtenze` e `VerificaSessioneFilter`, e l’eventuale accesso
   preliminare imposto dal proxy. Verificare anche la consegna dell’informativa
   nell’invito iniziale e tramite i canali delle OPT per i referenti esterni.
4. Eseguire `./mvnw verify` con Java 25 e Docker. Per un controllo mirato
   usare `./mvnw "-Dtest=ContenutoAiutoTest,PagineAiutoTest,AiutoIntegrazioneTest,AiutoEsercizioIntegrazioneTest,FirmaMenuLateraleTest,VerificaSessioneFilterTest,DurataAccessoPersistenteTest" test`.
   Su Windows usare `.\mvnw.cmd`. Provare le pagine con e senza sessione,
   da tastiera e su schermo piccolo, compreso il ritorno alla dashboard.
   Controllare che il manuale anonimo rimandi al login.
5. Aprire con la tastiera i dettagli tecnici in «Cosa resta sul dispositivo».
   Verificare che scadenze, scelte e istruzioni per uscire siano leggibili
   anche a sezione chiusa. Nel PDF di collaudo includere la sezione aperta,
   controllare la durata impostata nella demo e riportare la stessa data
   delle informative sulla scheda di validazione.
