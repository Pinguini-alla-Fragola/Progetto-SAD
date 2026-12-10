# ADR-012: App desktop e mobile che aprono il sito di PICUS

- **Stato** Proposta
- **Data di registrazione** 2026-12-09
- **Riferimenti** [App desktop e mobile](../app-desktop-e-mobile.md)

## Problema

Il team vuole PICUS come applicazione installabile su Windows, macOS, Linux,
Android e iPhone, non solo come sito. Ogni modifica a PICUS deve arrivare
subito anche alle app, senza ripubblicarle. Le app restano private: niente
App Store, niente Play Store. È un progetto universitario, quindi niente
costi fissi, come l’account Apple Developer da 99 dollari l’anno.

## Decisione

Le app sono gusci nativi che caricano il sito di PICUS. Le pagine arrivano
sempre dal server, quindi un aggiornamento di PICUS vale subito per tutte le
app. I gusci si ricostruiscono solo quando cambia il codice in `app/`.

- **Desktop**: Electron (`app/desktop`). Una finestra apre PICUS; i collegamenti
  ad altri siti vanno nel browser predefinito e i permessi del browser restano
  quelli che servono (appunti, schermo intero, notifiche). Senza rete si vede
  una pagina con «Riprova», che riapre PICUS appena la connessione torna.
- **Mobile**: Capacitor (`app/mobile`) con `server.url` sull’indirizzo di
  PICUS. Su Android l’app aggiunge le passkey (WebAuthn della WebView), i
  download degli allegati e il tasto Indietro; su iPhone il gesto per tornare
  indietro e i download dal foglio Condividi.
- **Un solo indirizzo**: `app/configurazione.json` contiene l’indirizzo di
  PICUS e quello degli aggiornamenti, letti da entrambe le app.
- **Installer**: li costruisce GitHub Actions (`.github/workflows/app.yml`)
  quando si pubblica un tag `app-vX.Y.Z`, e li allega alla release omonima e
  alla release fissa `app-ultima`.
- **Aggiornamenti dei gusci**: Windows e Linux si aggiornano da soli con
  electron-updater dalla release `app-ultima`. Il Mac non firmato non può:
  l’app legge `versione.json` e propone di scaricare il nuovo `.dmg`. Anche
  Android legge `versione.json` e apre il download del nuovo APK, firmato
  sempre con la chiave del team.
- **iPhone**: un `.ipa` non firmato, che chi lo installa firma con il proprio
  Apple ID gratuito (Sideloadly, AltStore o Xcode). Vale 7 giorni e poi si
  reinstalla, su al massimo 3 iPhone per Apple ID.
- **Passkey sull’app Android**: PICUS pubblica `/.well-known/assetlinks.json`
  con il pacchetto e l’impronta del certificato dell’app
  (`PICUS_APP_ANDROID_IMPRONTE`) e accetta l’origine
  `android:apk-key-hash:...` accanto a quella del sito, con lo stesso rp-id.

Alternative scartate: una PWA, che il team non considera un’app vera da
installare; Tauri, che usa il motore web di ciascun sistema e quindi si
comporta in modo diverso su Windows, Mac e Linux; app native riscritte, che
duplicherebbero tutta l’interfaccia; gli store, esclusi dal team e a pagamento
per Apple.

## Conseguenze

Le app funzionano solo online e mostrano esattamente il sito, con le sue
regole di accesso e di sicurezza: non conservano dati propri. Gli installer non
sono firmati: Windows SmartScreen chiede «Esegui comunque» e il Mac richiede
«Apri comunque» in Privacy e sicurezza, anche dopo ogni aggiornamento. Sul Mac
e sull’iPhone con Apple ID gratuito non ci sono passkey: si entra con la
password. Le notifiche push sono un passo successivo. La chiave di firma
Android va conservata con cura: con un’altra chiave Android non installa
l’aggiornamento sopra l’app esistente. L’indirizzo per le passkey è quello
esatto in `configurazione.json`: se PICUS cambia dominio, servono nuovi
installer.
