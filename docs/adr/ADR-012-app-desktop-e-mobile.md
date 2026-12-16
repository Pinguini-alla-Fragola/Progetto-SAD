# ADR-012 · App desktop e mobile che aprono il sito di PICUS

- **Stato** Proposta
- **Data di registrazione** 2026-12-09
- **Riferimenti** [App desktop e mobile](../app-desktop-e-mobile.md)

## Decisione

Le app installate aprono il sito di PICUS in una finestra dedicata. Windows,
macOS e Linux usano Electron (`app/desktop`). Android e iPhone usano Capacitor
(`app/mobile`), con `server.url` impostato sul sito. **Quando il team aggiorna
il sito, tutte le app ricevono le nuove pagine dal server.** Serve una connessione
a Internet anche dopo l’installazione.

Il team mantiene così un’unica interfaccia e distribuisce le app direttamente,
senza store né abbonamenti per la pubblicazione. Il progetto richiedeva programmi
installabili per i cinque sistemi. Una PWA avrebbe affidato l’installazione al
browser, Tauri avrebbe usato motori web diversi sui sistemi desktop e cinque
app native avrebbero duplicato l’interfaccia.

## Cosa cambia per chi usa l’app

| Piattaforma | Funzioni dell’app | Aggiornamento |
| --- | --- | --- |
| Windows e Linux | I link esterni si aprono nel browser predefinito. In assenza di rete compare «Riprova». | `electron-updater` scarica la versione da `app-ultima`. |
| macOS | Stesse funzioni desktop. La versione distribuita dal team usa la password per l’accesso. | L’app legge `versione.json` e propone il nuovo `.dmg`. La firma locale richiede una nuova conferma all’apertura. |
| Android | Passkey nella WebView, tasto Indietro, allegati nella cartella Download e notifiche tramite Firebase Cloud Messaging, anche ad app chiusa. | L’app legge `versione.json` e propone l’APK firmato con la stessa chiave del team. |
| iPhone | Gesto per tornare indietro e download tramite Condividi. La versione con Apple ID gratuito usa la password e non include le notifiche push. | Chi installa firma il file `.ipa` con il proprio Apple ID tramite Sideloadly, AltStore o Xcode. Con l’account gratuito la firma dura 7 giorni e il limite è di 3 iPhone per account. |

Su desktop PICUS usa i permessi per appunti, schermo intero e notifiche.
Quando l’app è aperta in secondo piano, i nuovi avvisi compaiono anche sul
computer. Le app conservano i cookie nel proprio profilo, secondo le regole
dell’[accesso persistente](ADR-013-resta-connesso-sul-dispositivo.md).

## Quando distribuire una nuova versione

Una modifica in `app/` richiede una nuova build. Vale anche per gli indirizzi
del sito e degli aggiornamenti in `app/configurazione.json`. Con il tag
`app-vX.Y.Z`, [GitHub Actions](../../.github/workflows/app.yml) allega i file
alla release della versione e aggiorna `app-ultima`. Windows può chiedere
conferma perché l’installer è privo di firma.

Su Android la chiave del team permette sia di aggiornare l’app già installata
sia di associare l’app al dominio PICUS. Il server pubblica pacchetto e impronta
del certificato (`PICUS_APP_ANDROID_IMPRONTE`) in `/.well-known/assetlinks.json`.
Per le passkey accetta anche l’origine `android:apk-key-hash:…` con lo stesso
identificativo di dominio (RP ID) del sito. Se cambia il dominio, occorrono
nuovi installer e la [registrazione delle passkey](ADR-020-accesso-con-passkey.md)
sul nuovo dominio.
