# ADR-013: Restare connessi sul dispositivo personale

- **Stato** Proposta
- **Data di registrazione** 2026-12-11
- **Riferimenti** [#532](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/532) · [#518](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/518) · [ADR-008](ADR-008-chiusura-sessioni-revoca-password.md) · [ADR-011](ADR-011-aggiornamenti-sse.md) · [OWASP Session Management](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html)

## Problema

La sessione (`JSESSIONID`) si chiude con il browser o l’app, dopo 30 minuti senza attività e comunque dopo 8 ore. Chi usa PICUS dal proprio telefono o computer deve rifare l’accesso a ogni riapertura (#518).

## Decisione

Ogni accesso riuscito, con password o con passkey, tiene connesso il dispositivo. Non c’è un’opzione da scegliere: la casella «Resta connesso su questo dispositivo», prima spenta per impostazione predefinita, è stata tolta su richiesta del PO (2026-12-11). Un nuovo accesso dallo stesso browser sostituisce il dispositivo con un nuovo segreto.

- Il dispositivo riceve un cookie dedicato, `PICUS_RESTA_CONNESSO` (`HttpOnly`, `Secure`, `SameSite=Lax`), con l’identificativo del dispositivo e un segreto casuale di 256 bit. Il server conserva solo l’impronta SHA-256 del segreto (tabella `utenze_accessi_persistenti`).
- Senza una sessione valida il server ripristina l’accesso dal cookie e apre una sessione ordinaria, con nuovo identificativo e nuovo token CSRF. La sessione ripristinata ha gli stessi limiti di quella del login.
- A ogni ripristino il segreto cambia e la scadenza si sposta a 30 giorni dall’ultimo utilizzo (`picus.utenze.resta-connesso.durata`). Un segreto non più valido fa dimenticare il dispositivo; quello appena sostituito vale ancora 30 secondi, per le schede riaperte insieme.
- Il ripristino riesce solo se l’account è attivo e ha la stessa versione delle credenziali dell’emissione (ADR-008). L’uscita dimentica il dispositivo e chiude tutte le sessioni legate a lui (ogni sessione aperta dal ripristino o dall’accesso ne conserva l’identificativo e, a ogni richiesta, verifica che sia ancora registrato). L’uscita dimentica anche il dispositivo legato alla sessione quando il browser non presenta più il cookie, e un nuovo accesso toglie il legame della sessione con il dispositivo di prima; la revoca dell’utenza dimentica tutti quelli dell’account; cambio o recupero della password, riattivazione e rimozione di una passkey da un altro dispositivo li rendono inutilizzabili. Chi toglie una passkey resta connesso sul dispositivo da cui l’ha tolta.
- Il flusso degli aggiornamenti e le riletture automatiche non ripristinano l’accesso: una pagina lasciata aperta non tiene connesso il dispositivo (ADR-011).
- Le operazioni sensibili mantengono i loro controlli: le impostazioni del Banco restano bloccate in ogni nuova sessione fino allo sblocco con password o passkey, e aggiungere o togliere una passkey chiede la password.
- Le app desktop e Android salvano i cookie sul disco prima di chiudersi o di passare in secondo piano.

## Conseguenze

Chi accede riapre PICUS nella propria area per 30 giorni dall’ultimo utilizzo. Su un dispositivo condiviso bisogna uscire quando si ha finito: lo ricordano il manuale e l’informativa sui cookie. Il server tiene una riga per dispositivo connesso; quelle scadute si eliminano ogni giorno.
