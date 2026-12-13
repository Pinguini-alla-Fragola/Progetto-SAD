# Manuale e informative di PICUS

Il menu **Account → Aiuto** è disponibile a Banco, OPT e operatori
([#422](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/422)).
I testi correnti sono nei template. Le analisi per la revisione tecnica e
giuridica sono separate, così non si mantengono due copie delle informative.

| Pagina | Accesso | Versione | Materiale di revisione |
| --- | --- | --- | --- |
| [Manuale d’uso](../../src/main/resources/templates/aiuto/manuale.html) · `/aiuto/manuale` | Riservato, per ruolo | 7 dicembre 2026 | Parti comuni e capitolo del proprio ruolo |
| [Cookie policy](../../src/main/resources/templates/aiuto/cookie-policy.html) · `/aiuto/cookie-policy` | Anche senza account | 13 dicembre 2026, prova | [Cookie, memoria locale e pixel](cookie-policy.md) |
| [Privacy policy](../../src/main/resources/templates/aiuto/privacy-policy.html) · `/aiuto/privacy-policy` | Anche senza account | 13 dicembre 2026, prova | [Trattamenti, basi giuridiche e rischi](privacy-policy.md) |

## Ambito della proposta

Le due pagine sono consultabili per il **collaudo con dati sintetici**. Il
progetto prevede l’approvazione dei testi d’esercizio da parte del committente
con il PO ([#423](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/423)).
Questa PR propone di rendere visibili già i testi di prova, con lo stesso
avviso di stato delle pagine legali di prova. È una scelta da validare in
review rispetto al criterio «In arrivo» della #422. Nessuna approvazione
ufficiale o autorizzazione all’uso di dati reali è implicita nel merge.

Le pagine sono raggiungibili anche da accesso, attivazione, recupero password
e dai due testi legali. Leggerle non registra consensi. Termini e informativa
specifica sulle aperture mantengono i propri identificativi in
[`TestoLegale`](../../src/main/java/it/unina/picus/utenze/interno/dominio/TestoLegale.java).
Le richieste di modifica alla misurazione delle email sono trattate nella
[verifica sui pixel](cookie-policy.md#aperture-delle-email).

## Prima di autorizzare l’esercizio

| Decisione o prova necessaria | Chi deve fornirla |
| --- | --- |
| Identificare il gestore della demo anche per IP e log. Confermare denominazione, ruoli, recapiti e RPD per il servizio in Campania. | Gestore della demo e Banco |
| Fissare una base per ogni finalità e rapporto, verificare gli obblighi sul lavoro, le condizioni per dati particolari e la necessità della valutazione d’impatto. | Titolare con referente legale ed eventuale RPD |
| Risolvere l’accesso persistente automatico, verificare preferenze locali, pixel e rifiuto, controllare i log effettivi. | PO, sviluppo e gestore |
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
3. Controllare le due eccezioni GET in `RegoleHttpUtenze` e l’eventuale accesso
   preliminare imposto dal proxy. Verificare anche la consegna dell’informativa
   nell’invito iniziale e tramite i canali delle OPT per i referenti esterni.
4. Eseguire `./mvnw verify` con Java 25 e Docker. Per un controllo mirato
   usare `./mvnw "-Dtest=ContenutoAiutoTest,PagineAiutoTest,AiutoIntegrazioneTest,ConsensiAccountTest,FirmaMenuLateraleTest" test`.
   Su Windows usare `.\mvnw.cmd`. Provare le pagine con e senza sessione,
   da tastiera e su schermo piccolo, compreso il ritorno alla dashboard.
   Controllare che il manuale anonimo rimandi al login.
