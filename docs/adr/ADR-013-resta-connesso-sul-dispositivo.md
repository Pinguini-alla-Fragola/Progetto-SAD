# ADR-013 · Restare connessi sul dispositivo personale

- **Stato** Proposta
- **Data di registrazione** 2026-12-11
- **Riferimenti** [#532](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/532) · [#518](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/518) · [ADR-008](ADR-008-chiusura-sessioni-revoca-password.md) · [ADR-011](ADR-011-aggiornamenti-sse.md) · [OWASP Session Management](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html)

## Decisione

**Dopo il primo accesso con password o passkey, PICUS riconosce il dispositivo
per 30 giorni.** Ogni ripristino rinnova questo periodo. Su un dispositivo
condiviso è quindi importante usare «Esci» prima di lasciarlo a un’altra persona.
Chiudere la finestra può lasciare disponibile l’accesso automatico.

L’11 dicembre 2026 il Product Owner ha chiesto di applicare questa regola a
ogni accesso. Prima l’utente doveva selezionare «Resta connesso su questo
dispositivo». La casella è stata rimossa.

## Sessione e dispositivo

| Cosa riconosce PICUS | Come funziona | Quanto dura |
| --- | --- | --- |
| Sessione corrente | Il cookie `JSESSIONID` identifica la sessione aperta nel browser o nell’app. | Scade dopo 30 minuti di inattività e comunque dopo 8 ore. |
| Dispositivo | Il cookie `PICUS_RESTA_CONNESSO` permette di aprire una nuova sessione quando manca quella precedente. | 30 giorni dall’accesso o dall’ultimo ripristino, configurabili con `picus.utenze.resta-connesso.durata`. |

Il cookie persistente contiene l’identificativo del dispositivo e un segreto
casuale di 256 bit. In esercizio usa `HttpOnly`, `Secure` e `SameSite=Lax`.
Il server conserva in `utenze_accessi_persistenti` solo l’impronta SHA-256
del segreto. Ogni giorno elimina le registrazioni scadute.

1. Al ritorno dell’utente, PICUS controlla scadenza, segreto, stato dell’account
   e versione delle credenziali.
2. Se il controllo riesce, apre una sessione con un nuovo identificativo e un
   nuovo token CSRF. Le impostazioni del Banco restano bloccate fino allo
   sblocco con password o passkey. Aggiungere o rimuovere una passkey richiede
   comunque la password.
3. Il server cambia il segreto. Per 30 secondi accetta anche quello appena
   sostituito, così due schede possono riaprirsi insieme. Un segreto diverso
   da entrambi invalida la registrazione del dispositivo.

I flussi SSE e le letture automatiche non ripristinano l’accesso. L’app desktop
salva i cookie prima di chiudersi e Android quando passa in secondo piano.
Su iPhone li conserva la WebView.

## Quando si interrompe l’accesso

Ogni richiesta verifica che il dispositivo legato alla sessione sia ancora
registrato. Un nuovo accesso dallo stesso browser sostituisce la registrazione
precedente e assegna un nuovo segreto.

- **Uscita.** PICUS dimentica il dispositivo anche se il browser ha perso il
  cookie persistente. Le sessioni associate smettono di funzionare.
- **Revoca dell’account.** PICUS dimentica tutti i dispositivi dell’account.
  Anche cambio o recupero della password e riattivazione invalidano gli accessi
  precedenti.
- **Rimozione di una passkey.** Il dispositivo usato per rimuoverla resta
  connesso. Gli altri devono ripetere l’accesso.
