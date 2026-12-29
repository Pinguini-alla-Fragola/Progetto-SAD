# App desktop e mobile

PICUS ha un’app per Windows, macOS, Linux, Android e iPhone. Ogni app apre il
sito di PICUS in una finestra propria: le pagine arrivano sempre dal server,
quindi ogni aggiornamento di PICUS vale subito anche nelle app. Le app non
sono negli store: si scaricano dalla release
[app-ultima](https://github.com/Pinguini-alla-Fragola/Progetto-SAD/releases/tag/app-ultima).
La scelta è descritta in [ADR-012](../adr/ADR-012-app-desktop-e-mobile.md).

| Sistema | File | Aggiornamento dell’app |
| --- | --- | --- |
| Windows 10 e 11 | `PICUS-X.Y.Z-windows-x64.exe` | Automatico |
| macOS (chip Apple) | `PICUS-X.Y.Z-mac-arm64.dmg` | Avviso con il pulsante «Scarica» |
| macOS (Intel) | `PICUS-X.Y.Z-mac-x64.dmg` | Avviso con il pulsante «Scarica» |
| Linux | `PICUS-X.Y.Z-linux-x86_64.AppImage` o `PICUS-X.Y.Z-linux-amd64.deb` | Automatico |
| Android 8 o successivo | `PICUS-X.Y.Z-android.apk` | Avviso con il pulsante «Scarica» |
| iPhone (iOS 16 o successivo) | `PICUS-X.Y.Z-ios-non-firmata.ipa` | Si reinstalla ogni 7 giorni |

## Installare

Gli installer non sono firmati con certificati a pagamento, quindi il sistema
chiede una conferma alla prima apertura.

### Windows

Apri il file `.exe`. Se compare «Windows ha protetto il PC», scegli
«Ulteriori informazioni» e poi «Esegui comunque». L’app si aggiorna da sola:
scarica la nuova versione in background e la installa al riavvio.

### macOS

Apri il `.dmg`, trascina PICUS in Applicazioni e aprilo da lì. Al primo avvio
macOS lo blocca perché l’app non è firmata da uno sviluppatore registrato da
Apple: apri Impostazioni di Sistema, Privacy e sicurezza, e scegli «Apri
comunque» accanto al messaggio su PICUS. La versione 1.0.0 per Mac non era
firmata e macOS la dice danneggiata: spostala nel Cestino e installa al suo
posto il `.dmg` di una versione più recente dalla release `app-ultima`.

Quando esce una nuova versione, PICUS lo dice e apre il download del nuovo
`.dmg`: si installa come la prima volta e chiede di nuovo «Apri comunque».
Nell’app per Mac si entra con la password: le passkey richiederebbero
l’account Apple Developer a pagamento.

### Linux

L’AppImage si avvia dopo averla resa eseguibile e si aggiorna da sola.

```bash
chmod +x PICUS-*-linux-x86_64.AppImage
./PICUS-*-linux-x86_64.AppImage
```

Il pacchetto `.deb` si installa con `sudo apt install ./PICUS-X.Y.Z-linux-amd64.deb`
e si aggiorna da solo alla chiusura dell’app, chiedendo la password di
amministratore.

### Android

Scarica l’APK dal telefono e aprilo. Android chiede di consentire
l’installazione dal browser usato per il download; Play Protect può chiedere
una conferma, perché l’app non viene dal Play Store. Quando esce una nuova
versione, l’app propone di scaricarla: si installa sopra quella attuale e
l’accesso resta. Le passkey funzionano se il server ha l’impronta della chiave
dell’app (vedi [Chiave dell’app Android](#chiave-dellapp-android)). I file
scaricati finiscono nella cartella Download; su Android 8 e 9, al primo
download, l’app chiede il permesso di accesso alla memoria.

### iPhone

L’`.ipa` non è firmato: lo firma chi lo installa, con il proprio Apple ID
gratuito, usando [Sideloadly](https://sideloadly.io/) o Xcode da un computer.
Su Windows Sideloadly chiede iTunes e iCloud nelle versioni del sito Apple.

1. Collega l’iPhone al computer, apri Sideloadly, scegli l’`.ipa` e accedi con
   il tuo Apple ID.
2. Sull’iPhone apri Impostazioni, Generali, VPN e gestione dispositivi, e
   autorizza il tuo Apple ID.
3. Attiva la modalità sviluppatore in Impostazioni, Privacy e sicurezza, e
   riavvia l’iPhone quando lo chiede.

Con un Apple ID gratuito l’app vale 7 giorni: poi si reinstalla allo stesso
modo, gratis, e l’accesso resta. Ogni Apple ID la installa su al massimo 3
iPhone. Sull’iPhone si entra con la password: le passkey e le notifiche push
richiederebbero l’account Apple Developer a pagamento.

## Pubblicare una nuova versione delle app

Serve solo quando cambia il codice in `app/`: le modifiche a PICUS arrivano
alle app senza nuovi installer. Pubblica un tag `app-vX.Y.Z`, con numeri da 0
a 99, su un commit di `main`:

```bash
git tag app-v1.1.0
git push origin app-v1.1.0
```

Se il commit del tag non è integrato in `main` il workflow si ferma subito. La
firma dell’APK, la release e il canale `app-ultima` usano l’environment
`app-release` di GitHub: l’esecuzione resta in attesa finché un revisore non la
approva da Actions, controllando che il tag sia quello previsto. L’approvazione
può essere chiesta fino a tre volte, una per ciascun passaggio. La
configurazione è in [Attivazione della configurazione GitHub](../../.github/SETUP.md#rilascio-delle-app).

Il workflow «App desktop e mobile» costruisce gli installer, li allega alla
release `app-v1.1.0` e aggiorna la release `app-ultima`, con `versione.json` che
dice alle app quale file scaricare. `app-ultima` cambia una versione alla volta
e mai all’indietro: se due tag finiscono in ordine inverso resta la versione
più alta. Se il rilascio si interrompe basta rieseguire il workflow sullo
stesso tag: le release già create, anche rimaste in bozza, vengono riusate e
pubblicate, e `app-ultima` mantiene i file precedenti finché i nuovi non sono
caricati. Se GitHub non risponde mentre si legge la versione sul canale, il job
si ferma senza toccare `app-ultima`: va rieseguito più tardi. Si ferma anche
se `app-ultima` è pubblica ma ha perso `versione.json` o ne ha uno non
leggibile, per esempio per un caricamento interrotto: l’errore indica i comandi
per ripristinarlo dalla release della versione giusta prima di rieseguire. Alla
fine il workflow controlla che le release siano pubblicate con tutti i file e che le
app leggano la nuova versione dall’indirizzo pubblico. Il workflow non chiede di
segnare le release delle app come «Latest», ma finché le release dello sprint
sono pre-release GitHub mostra comunque come «Latest» l’ultima release delle app.

Nelle pull request che toccano `app/` lo stesso workflow costruisce gli
installer di prova e li lascia tra gli artefatti dell’esecuzione. L’APK di
prova è firmato con una chiave nuova a ogni esecuzione, quindi le passkey non
funzionano: per provarle prima del rilascio si costruisce l’APK di release in
locale (`npm run sincronizza` in `app/mobile`, poi `./gradlew assembleRelease`
in `app/mobile/android`) con la chiave del team nelle variabili
`PICUS_ANDROID_KEYSTORE` (percorso del `.jks`),
`PICUS_ANDROID_KEYSTORE_PASSWORD`, `PICUS_ANDROID_KEY_ALIAS` e
`PICUS_ANDROID_KEY_PASSWORD`. Sul Mac il workflow controlla anche che l’app sia
firmata ad hoc e che si avvii.

## Chiave dell’app Android

Android aggiorna un’app solo se il nuovo APK ha la stessa firma: la chiave va
creata una volta e conservata fuori dal repository, per esempio nel gestore
di password del team.

```bash
keytool -genkeypair -v -keystore picus-android.jks -alias picus -keyalg RSA -keysize 4096 -validity 10000
keytool -list -v -keystore picus-android.jks -alias picus
```

Un amministratore del repository la salva nei secret dell’environment
`app-release`, non fra quelli del repository, così la riceve solo un rilascio
approvato:
`ANDROID_KEYSTORE_BASE64` (il file `.jks` in Base64), `ANDROID_KEYSTORE_PASSWORD`,
`ANDROID_KEY_ALIAS` e `ANDROID_KEY_PASSWORD`. Su Windows il Base64 si ottiene
con PowerShell:

```powershell
[Convert]::ToBase64String([IO.File]::ReadAllBytes("picus-android.jks"))
```

L’impronta SHA-256 mostrata da `keytool -list -v`, che il workflow riporta
anche nel riepilogo dell’esecuzione, va nel file `.env` del server come
`PICUS_APP_ANDROID_IMPRONTE`. PICUS pubblica allora
`/.well-known/assetlinks.json` e accetta le passkey create dall’app (vedi
[Esercizio e trattamento dei dati](esercizio-e-privacy.md#app-desktop-e-mobile)).

## Indirizzo di PICUS

L’indirizzo aperto dalle app e quello degli aggiornamenti stanno in
`app/configurazione.json`. Cambiarli richiede nuovi installer, e le passkey
valgono solo sul dominio esatto: con un dominio nuovo vanno registrate di
nuovo.

## Restare connessi

Le app restano connesse dopo l’accesso come il browser
([ADR-013](../adr/ADR-013-resta-connesso-sul-dispositivo.md)): il cookie del
dispositivo resta nel profilo dell’app anche dopo la chiusura completa. L’app
desktop salva i cookie sul disco prima di uscire, l’app Android ogni volta che
va in secondo piano; su iPhone li conserva la WebView di sistema. Disinstallare
l’app, o cancellarne i dati, fa chiedere di nuovo l’accesso.

## Notifiche sul telefono e sul computer

Le notifiche della campanella arrivano anche fuori da PICUS:

- **Android**: anche ad app chiusa, con Firebase Cloud Messaging. Al primo
  accesso l’app chiede il permesso delle notifiche e registra sul server il
  token del telefono (`PUT /api/account/dispositivo/notifiche`). Il token è
  legato al dispositivo di «Resta connesso»: uscita, revoca, cambio delle
  credenziali o scadenza lo tolgono. L’avviso ha per titolo il tipo della
  notifica, per esempio «Nuova proposta di appuntamento», e nel testo i
  dettagli che non riguardano persone e che nessuno scrive a mano: misura della
  richiesta, con un’etichetta fissa per le misure del progetto, comune, data e
  ora dell’appuntamento, numero di allegati della comunicazione, trimestre delle
  schede. Una misura nuova o rinominata dal Banco non ha etichetta: l’avviso dice
  solo il comune («Richiesta da Pozzuoli»). Nomi, recapiti, descrizioni, motivi,
  oggetto e testo delle comunicazioni restano in PICUS, perché l’avviso passa da
  Google. Senza dettagli l’avviso dice «Tocca per aprire PICUS.». Il tocco apre
  la pagina della notifica e la segna come letta. Android mostra gli avvisi nel
  canale «Notifiche di PICUS», che l’utente può regolare dalle impostazioni
  dell’app.
- **Computer**: mentre l’app desktop è aperta e la finestra è in secondo piano,
  una notifica nuova diventa un avviso del sistema.
- **iPhone**: no. Le notifiche push su iOS richiedono l’account sviluppatore
  Apple a pagamento; con l’Apple ID gratuito l’app non include il plugin.

Servono due file del progetto Firebase (console Firebase, piano gratuito):

1. **`google-services.json`** dell’app Android `it.unina.picus.app`
   (Impostazioni progetto, Le tue app). Non è un segreto, ma resta fuori dal
   repository: un amministratore lo salva nel secret di GitHub Actions
   `PICUS_GOOGLE_SERVICES_JSON`, incollandone il contenuto. Il rilascio senza il
   secret si ferma; l’APK di prova si costruisce lo stesso, senza notifiche push.
2. **Chiave dell’account di servizio** (Impostazioni progetto, Account di
   servizio, «Genera nuova chiave privata»). È un segreto: resta solo sul
   server, leggibile dall’utente del container (uid 10001), e il suo percorso va
   in `PICUS_FIREBASE_CREDENZIALI`. Senza la variabile, o con un file che non si
   legge, PICUS parte lo stesso e non invia avvisi. Il server deve raggiungere
   `fcm.googleapis.com` e `oauth2.googleapis.com`.

Il server invia ogni notifica una volta sola, dopo il commit. Una notifica già
letta, o più vecchia di un’ora (per esempio dopo un fermo), resta solo nella
campanella; Firebase riceve la stessa scadenza (`android.ttl`) e non consegna
l’avviso a un telefono che si riaccende dopo. Il server dimentica un token solo
quando Firebase risponde `UNREGISTERED` o «token di registrazione non valido».

## Sviluppo

Le app si provano in locale con Node.js 24:

```bash
cd app/desktop
npm ci
npm test
PICUS_INDIRIZZO=http://localhost:8080 npm run avvia
```

`PICUS_INDIRIZZO` vale solo per l’app non impacchettata. Per l’app mobile,
`npm ci` e `npm run sincronizza` in `app/mobile` preparano i progetti nativi;
`npm run android` li apre in Android Studio e `npm run ios` in Xcode (solo su
Mac).

Senza rete le app mostrano una pagina con «Riprova», che riapre PICUS appena
la connessione torna. I collegamenti ad altri siti si aprono nel browser.
