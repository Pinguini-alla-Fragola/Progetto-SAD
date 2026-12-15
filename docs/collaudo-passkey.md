# Collaudo delle passkey

Collaudo della User Story #259 (accesso con passkey), task #318. Il backend
collaudato è quello della PR #349 (`/api/auth/passkey/*` e
`/api/utenze/passkey/*`).

## Test automatici con autenticatore virtuale

I test di regressione usano `AutenticatoreVirtuale`, un autenticatore software
che fa la parte del dispositivo: crea passkey ES256 rilevabili con attestazione
`none` e firma le sfide, come l'autenticatore virtuale di Chrome. Le risposte
passano dalla libreria WebAuthn del server senza scorciatoie, con PostgreSQL e
la catena di Spring Security reali. Tutti i dati sono sintetici.

| Criterio della #259 | Casi | Classe |
| --- | --- | --- |
| CA-1 Registrazione con password verificata; annullata o fallita non aggiunge nulla | tre ruoli, nome obbligatorio, password errata o vuota, annullamento, verifica utente assente, origine o dominio diversi, frame di un'altra origine, dati della credenziale assenti, sfida superata o ripetuta, passkey già registrata, CSRF | `PasskeyRegistrazioneRimozionePostgresTest` |
| CA-2 Accesso con passkey e area del ruolo | tre ruoli, sessione nuova, accessi ripetuti e contatore, flag di backup BE e BS salvati alla registrazione e aggiornati all'accesso, ripresa della pagina chiesta prima dell'accesso (link di un avviso email) solo se è di PICUS | `PasskeyAccessoPostgresTest` |
| CA-3 Passkey non valida o account revocato | passkey sconosciuta, firma alterata, vuota o illeggibile, verifica utente assente, origine o dominio diversi, frame di un'altra origine, user handle altrui, sfida monouso, copia con contatore indietro, richieste non valide divise per esito (corpo non JSON: 400 di formato; JSON senza oggetto `credenziale`: 400 su `campi.credenziale`, difforme dalla #349; credenziale non valida: 401 generico; corpo oltre 32 KB: 413), account revocato, revoca del Banco | `PasskeyAccessoPostgresTest` |
| CA-4 Ritorno a email e password | cerimonia annullata, passkey respinta, login con password e richiesta di recupero; recupero completato che elimina tutte le passkey (decisione del PO) | `PasskeyAccessoPostgresTest` |
| CA-5 Rimozione | passkey persa rimossa da una sessione con password, rimozione dalla sessione della stessa passkey, password errata, passkey altrui o inesistente | `PasskeyRegistrazioneRimozionePostgresTest` |
| CA-6 Solo la credenziale pubblica | colonne della tabella, compresi i flag di backup BE e BS; chiave privata e risposte del dispositivo assenti dal database, dai log e dai corpi di tutte le risposte HTTP della prova (opzioni, conferme, accessi, elenco); conferma ed elenco con i soli campi `id`, `etichetta`, `creataIl`, `ultimoUsoIl` | `PasskeyAccessoPostgresTest` |

Esecuzione, con Docker avviato:

```bash
bash ./mvnw test -Dtest='Passkey*PostgresTest'
```

Su Windows, in PowerShell: `.\mvnw.cmd test "-Dtest=Passkey*PostgresTest"`.

### Decisione del PO sul recupero della password

Decisione confermata nella PR #349: quando l'utente completa il recupero della
password si eliminano tutte le passkey dell'account, mentre il cambio della
password da una sessione autenticata le conserva.

- Recupero completato: coperto da `recuperoCompletatoEliminaLePasskey`. Dopo
  la conferma della nuova password le passkey dell'account sono zero, nessuna
  apre più una sessione, la sessione aperta con una passkey si chiude, vale solo
  la nuova password e una passkey registrata dopo il recupero funziona.
- Cambio della password da una sessione autenticata: non collaudabile oggi,
  perché PICUS non ha ancora questa funzione e la password si cambia solo dal
  link di recupero. Va collaudato quando la funzione esisterà.
- Avviso prima di confermare la nuova password nel recupero: è compito del
  front-end (#317) e si verifica nella prova su dispositivo (passo 7).

### Segnalazioni aperte

- Su `POST /api/auth/passkey/accesso` un oggetto JSON senza l'oggetto
  `credenziale` riceve 400 «Formato dei dati non valido» con l'errore su
  `campi.credenziale`, mentre il contratto della PR #349 indica 401 generico
  per qualsiasi errore. Non rivela lo stato dell'account, perché arriva prima
  di ogni verifica. Da concordare con il backend: il test
  `credenzialeNonOggetto` fissa l'esito attuale e va aggiornato se si sceglie
  il 401. Un corpo che non è un oggetto JSON riceve invece il 400 di formato
  comune a tutte le API.

## Prova reale su dispositivo

La #259 chiede almeno un percorso reale con verifica dell'utente sul
dispositivo. La procedura seguente usa i pulsanti del login e delle impostazioni account.

**Prerequisiti.** PICUS avviato in locale su `http://localhost:8080`
(`localhost` è un contesto sicuro per WebAuthn) oppure nell'ambiente pilota in
HTTPS con `PICUS_APP_BASE_URL` impostato sul dominio pubblico. Un account
sintetico per ruolo. Un dispositivo con verifica dell'utente: Windows Hello,
Touch ID, Face ID, impronta Android o chiave di sicurezza con PIN.

**Passi.**

1. Accedere con email e password, aprire le impostazioni dell'account e
   scegliere «Aggiungi una passkey». Inserire la password e completare la
   verifica sul dispositivo. La passkey compare nell'elenco.
2. Ripetere il punto 1 annullando la verifica sul dispositivo: l'elenco non
   cambia.
3. Uscire, scegliere «Accedi con passkey» e completare la verifica: si apre
   l'area del ruolo.
4. Ripetere il punto 3 annullando la verifica: resta possibile accedere con
   email e password.
5. Da una sessione aperta con email e password rimuovere la passkey,
   confermando con la password. Riprovare il punto 3: l'accesso è negato con il
   messaggio generico.
6. Facoltativo, con il Banco: revocare un account di prova con passkey e
   verificare che l'accesso con passkey sia negato con lo stesso messaggio.
7. Con una passkey registrata, completare il recupero della password dal link.
   Prima della conferma compare l'avviso che tutte le passkey dell'account
   verranno eliminate; dopo la conferma l'elenco è vuoto e l'accesso con la
   vecchia passkey è negato.

Non allegare foto o video del dispositivo che mostrino impronte o volti.

**Esito.**

| Data | Chi | Ambiente e indirizzo | Dispositivo e sistema | Browser | Metodo di verifica | Ruolo | Passi superati | Note |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 13/12/2026 | AlessandroFontana04 | Locale, `http://localhost:8080`, `main` (riferimento ricostruito [`252aad4`](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/252aad4107c83eb6bc6ca7bf46fe422b980fcf93)) | Dispositivo fisico con Windows 11 | Chrome | Verifica utente sul dispositivo | Banco, OPT, Operatore | 1, 2, 3, 4, 5, 7 | Passo 6 (facoltativo) non eseguito sul dispositivo |

Il 13 dicembre alle 21:30 (ora italiana), quando Alessandro ha pubblicato
le [prove fisiche nella #318](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/318#issuecomment-7679810508),
`main` era al commit `252aad4107c83eb6bc6ca7bf46fe422b980fcf93`.
Sei minuti dopo Alessandro ha indicato la stessa revisione nella
[#666](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/issues/666) per il difetto emerso durante il collaudo.
Le schermate non mostrano lo SHA della copia locale usata sul dispositivo.

### Esiti della prova su dispositivo fisico

| Caso | Ruoli | Esito |
| --- | --- | --- |
| Accesso con passkey e apertura dell'area del ruolo | Banco, OPT, Operatore | Superato |
| Annullamento della registrazione e dell'accesso | Banco, OPT, Operatore | Superato |
| Tentativo con account revocato | | Non eseguito sul dispositivo, coperto dal test automatico |

### Esiti con autenticatore virtuale

Le due classi `Passkey*PostgresTest` usano `AutenticatoreVirtuale` e
PostgreSQL, senza dispositivo fisico né browser.

| Data | Revisione | Esecuzione | Accesso | Registrazione e rimozione |
| --- | --- | --- | --- | --- |
| 13/12/2026 | `252aad4` | [Java CI su main](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/actions/runs/49148655084) | 48/48 | 24/24 |
| 15/12/2026 | `252aad4` | Ripetizione locale | 48/48 | 24/24 |
| 15/12/2026 | [`7b0abb5`](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/commit/7b0abb5f97819bc84733842693870e1c37b9f21a) | Ripetizione locale dopo la [#691](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/pull/691) | 48/48 | 24/24 |

Il test `credenzialeNonOggetto` sulla prima revisione rilevava il comportamento
segnalato nella #666 (HTTP 400). Dopo la correzione verifica che tutti e sei
i casi restituiscano HTTP 401 generico senza aprire una sessione.

| Caso | Test in `PasskeyAccessoPostgresTest` | Esito |
| --- | --- | --- |
| Accesso con passkey per ruolo | `accessoPerRuolo` | Superato |
| Annullamento e ritorno alla password | `annullataPoiPassword` | Superato |
| Account revocato | `accountRevocato` | Superato |
