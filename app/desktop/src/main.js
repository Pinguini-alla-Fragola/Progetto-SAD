'use strict';

const { app, BrowserWindow, Menu, clipboard, dialog, nativeTheme, session, shell } = require('electron');
const path = require('node:path');
const { leggiConfigurazione } = require('./configurazione');
const { destinazione } = require('./regole');
const { creaMenu } = require('./menu');
const { avviaAggiornamenti } = require('./aggiornamenti');

const NAVIGAZIONE_ANNULLATA = -3;
const ATTESA_MASSIMA_MS = 3000;
const PERMESSI_CONSENTITI = new Set(['clipboard-sanitized-write', 'fullscreen', 'notifications']);
const PIATTAFORME = { win32: 'Windows', darwin: 'macOS', linux: 'Linux' };

if (app.requestSingleInstanceLock()) {
    avvia();
} else {
    app.quit();
}

function avvia() {
    const configurazione = leggiConfigurazione(app.isPackaged);
    let finestra = null;

    const mostra = () => {
        if (!finestra) {
            finestra = apriFinestra(configurazione);
            finestra.on('closed', () => {
                finestra = null;
            });
        }
        if (finestra.isMinimized()) {
            finestra.restore();
        }
        finestra.focus();
    };
    const contenuti = () => finestra?.webContents;

    app.setAppUserModelId('it.unina.picus.app');
    app.setAboutPanelOptions({ applicationName: 'PICUS', applicationVersion: app.getVersion() });
    app.on('second-instance', mostra);
    app.on('web-contents-created', (_evento, nuovi) => proteggi(nuovi, configurazione));
    // Accesso persistente: Chromium scrive i cookie sul disco ogni tanto, non a ogni modifica.
    // Prima di uscire si salvano, così il cookie del dispositivo appena ricevuto o ruotato c'è alla riapertura.
    let salvataggioInCorso = false;
    /** Trattiene anche le uscite successive fino alla fine dell'unica scrittura. */
    async function primaDiUscire(evento) {
        evento.preventDefault();
        if (salvataggioInCorso) return;
        salvataggioInCorso = true;
        try {
            await session.defaultSession.cookies.flushStore();
        } catch {
            // Un errore del disco non deve impedire di chiudere l'app.
        } finally {
            app.off('before-quit', primaDiUscire);
            app.quit();
        }
    }
    app.on('before-quit', primaDiUscire);
    app.on('window-all-closed', () => {
        if (process.platform !== 'darwin') {
            app.quit();
        }
    });

    app.whenReady().then(() => {
        preparaSessione(configurazione);
        Menu.setApplicationMenu(creaMenu({
            paginaIniziale: () => contenuti()?.loadURL(configurazione.indirizzo),
            indietro: () => contenuti()?.navigationHistory.canGoBack() && contenuti().navigationHistory.goBack(),
            avanti: () => contenuti()?.navigationHistory.canGoForward() && contenuti().navigationHistory.goForward(),
            informazioni: () => dialog.showMessageBox(finestra, {
                type: 'info',
                title: 'Informazioni su PICUS',
                message: `PICUS ${app.getVersion()}`,
                detail: `App desktop di PICUS. Apre ${configurazione.indirizzo}`,
            }),
        }));
        mostra();
        app.on('activate', mostra);
        avviaAggiornamenti(() => finestra, configurazione);
    });
}

function preparaSessione({ indirizzo }) {
    const sessione = session.defaultSession;
    // PICUS riconosce l'app dal browser, per esempio per le statistiche d'uso o per notifiche dedicate.
    sessione.setUserAgent(`${sessione.getUserAgent()} PICUS-App/${app.getVersion()} (${PIATTAFORME[process.platform] ?? process.platform})`);
    const consentito = (permesso, origine) => PERMESSI_CONSENTITI.has(permesso) && destinazione(origine, indirizzo) === 'interna';
    sessione.setPermissionRequestHandler((richiedente, permesso, rispondi, dettagli) => {
        rispondi(consentito(permesso, dettagli.requestingUrl ?? richiedente.getURL()));
    });
    sessione.setPermissionCheckHandler((_richiedente, permesso, origine) => consentito(permesso, origine));
}

function apriFinestra(configurazione) {
    const finestra = new BrowserWindow({
        width: 1280,
        height: 820,
        minWidth: 360,
        minHeight: 480,
        show: false,
        title: 'PICUS',
        backgroundColor: nativeTheme.shouldUseDarkColors ? '#13232c' : '#fff9ef',
        autoHideMenuBar: true,
        icon: process.platform === 'linux' ? path.join(__dirname, '..', 'build', 'icon.png') : undefined,
        webPreferences: { contextIsolation: true, sandbox: true, nodeIntegration: false },
    });
    const mostra = () => {
        if (!finestra.isDestroyed() && !finestra.isVisible()) {
            finestra.show();
        }
    };
    finestra.once('ready-to-show', mostra);
    // Con una rete lenta la prima pagina può tardare: la finestra compare comunque.
    setTimeout(mostra, ATTESA_MASSIMA_MS);

    // La pagina senza rete torna all'indirizzo di PICUS: qui si riapre invece la pagina che non si era caricata.
    let daRiaprire = null;
    finestra.webContents.on('did-fail-load', (_evento, codice, _descrizione, indirizzo, principale) => {
        if (!principale || codice === NAVIGAZIONE_ANNULLATA) {
            return;
        }
        daRiaprire = destinazione(indirizzo, configurazione.indirizzo) === 'interna' ? indirizzo : configurazione.indirizzo;
        finestra.loadFile(configurazione.paginaNonRaggiungibile);
    });
    finestra.webContents.on('will-navigate', (evento) => {
        if (!finestra.webContents.getURL().startsWith('file:')) {
            return;
        }
        evento.preventDefault();
        const pagina = daRiaprire ?? configurazione.indirizzo;
        daRiaprire = null;
        finestra.loadURL(pagina);
    });
    finestra.webContents.on('render-process-gone', (_evento, dettagli) => {
        if (dettagli.reason !== 'clean-exit') {
            finestra.webContents.reload();
        }
    });
    finestra.loadURL(configurazione.indirizzo);
    return finestra;
}

/** Ogni pagina resta su PICUS: gli altri collegamenti si aprono nel browser predefinito. */
function proteggi(contenuti, { indirizzo }) {
    contenuti.on('will-attach-webview', (evento) => evento.preventDefault());
    contenuti.setWindowOpenHandler(({ url }) => {
        const dove = destinazione(url, indirizzo);
        if (dove === 'interna') {
            return { action: 'allow', overrideBrowserWindowOptions: { autoHideMenuBar: true } };
        }
        if (dove === 'esterna') {
            shell.openExternal(url);
        }
        return { action: 'deny' };
    });
    const filtra = (evento) => {
        const dove = destinazione(evento.url, indirizzo);
        if (dove === 'interna') {
            return;
        }
        evento.preventDefault();
        if (dove === 'esterna') {
            shell.openExternal(evento.url);
        }
    };
    contenuti.on('will-navigate', (evento) => {
        // Dalla pagina senza rete, che è locale, si torna solo a PICUS: lo decide la finestra principale.
        if (!contenuti.getURL().startsWith('file:')) {
            filtra(evento);
        }
    });
    // Un indirizzo di PICUS può rimandare altrove: will-navigate vede solo la partenza, qui si controlla l'arrivo.
    contenuti.on('will-redirect', (evento) => {
        if (evento.isMainFrame) {
            filtra(evento);
        }
    });
    contenuti.on('context-menu', (_evento, parametri) => {
        const voci = vociMenuContestuale(contenuti, parametri, indirizzo);
        if (voci.length > 0) {
            Menu.buildFromTemplate(voci).popup();
        }
    });
}

function vociMenuContestuale(contenuti, parametri, indirizzo) {
    const voci = parametri.dictionarySuggestions.slice(0, 4).map((parola) => ({
        label: parola,
        click: () => contenuti.replaceMisspelling(parola),
    }));
    if (voci.length > 0) {
        voci.push({ type: 'separator' });
    }
    if (parametri.isEditable) {
        voci.push(
            { role: 'cut', label: 'Taglia', enabled: parametri.editFlags.canCut },
            { role: 'copy', label: 'Copia', enabled: parametri.editFlags.canCopy },
            { role: 'paste', label: 'Incolla', enabled: parametri.editFlags.canPaste },
            { type: 'separator' },
            { role: 'selectAll', label: 'Seleziona tutto' },
        );
    } else if (parametri.selectionText.trim() !== '') {
        voci.push({ role: 'copy', label: 'Copia' });
    }
    if (parametri.linkURL && destinazione(parametri.linkURL, indirizzo) !== 'ignora') {
        voci.push({ label: 'Copia indirizzo del collegamento', click: () => clipboard.writeText(parametri.linkURL) });
    }
    return voci;
}
