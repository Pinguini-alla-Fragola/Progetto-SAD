# Contenuti del menu Aiuto

Il menu dell'account di ogni pagina dell'area riservata ha la voce «Aiuto»
con tre contenuti: il manuale d'uso, la cookie policy e la privacy policy
(storia #422).

| Contenuto | Indirizzo | Stato | Aggiornato il |
| --- | --- | --- | --- |
| Manuale d'uso | `/aiuto/manuale` | Pubblicato | 7 dicembre 2026 |
| Cookie policy | `/aiuto/cookie-policy` | In attesa di approvazione | [bozza](cookie-policy.md) |
| Privacy policy | `/aiuto/privacy-policy` | In attesa di approvazione | [bozza](privacy-policy.md) |

## Come funziona

- `ContenutoAiuto`, nel package `utenze.web`, elenca i contenuti con
  indirizzo, titolo e pubblicazione (data dell'ultimo aggiornamento). Il menu
  mostra un contenuto pubblicato come collegamento, senza numero di versione;
  uno senza pubblicazione resta testo con il segno «In arrivo», senza
  collegamento, e il suo indirizzo risponde 404. La pagina mostra la data
  dell'ultimo aggiornamento.
- Le pagine si aprono con un account di qualsiasi ruolo; senza sessione si
  torna all'accesso.
- Il manuale ha parti comuni (`templates/aiuto/manuale-comune.html`) e un
  capitolo per ruolo (`manuale-banco.html`, `manuale-opt.html`,
  `manuale-operatore.html`): ogni account legge solo i flussi che può usare.

## Aggiornare il manuale

1. Modifica il testo in `templates/aiuto/`. Descrivi solo funzioni attive, con
   le etichette che l'interfaccia mostra e con esempi inventati. Le funzioni
   «In arrivo» restano fuori.
2. Aggiorna la data in `ContenutoAiuto.MANUALE`.
3. Aggiorna la tabella qui sopra ed esegui i test del menu Aiuto.

## Pubblicare un'informativa

Il Product Owner raccoglie con il committente testo pubblicabile e data o versione
nella [task #423](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/423).
Il manuale ha un ciclo di pubblicazione indipendente.

Le informative si pubblicano solo nella versione approvata dal committente,
che è il titolare del trattamento. Quando arriva l'approvazione:

1. crea `templates/aiuto/cookie-policy.html` o `privacy-policy.html` con il
   testo approvato, sul modello di `manuale.html`;
2. in `ContenutoAiuto` assegna al contenuto la data dell'approvazione;
3. aggiorna la tabella, la bozza e i test che oggi verificano lo stato «In
   arrivo».
