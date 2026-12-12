'use strict';

const { app, dialog, net, shell } = require('electron');
const { readFile, writeFile } = require('node:fs/promises');
const path = require('node:path');
const { piuRecente, indirizzoDownload } = require('./regole');

const RITARDO_INIZIALE_MS = 15 * 1000;
const INTERVALLO_MS = 6 * 60 * 60 * 1000;
const RINVIO_MS = 24 * 60 * 60 * 1000;

/**
 * Windows e Linux si aggiornano da soli con electron-updater, dalla release «app-ultima».
 * Il Mac non firmato non può farlo: lì PICUS avvisa e apre il download del nuovo .dmg.
 */
function avviaAggiornamenti(finestraCorrente, configurazione) {
    if (!app.isPackaged) {
        return;
    }
    const controlla = process.platform === 'darwin'
        ? avvisoMac(finestraCorrente, configurazione)
        : aggiornamentoAutomatico(finestraCorrente);
    setTimeout(controlla, RITARDO_INIZIALE_MS);
    setInterval(controlla, INTERVALLO_MS);
}

function aggiornamentoAutomatico(finestraCorrente) {
    const { autoUpdater } = require('electron-updater');
    autoUpdater.autoDownload = true;
    autoUpdater.autoInstallOnAppQuit = true;
    let proposto = false;
    autoUpdater.on('error', (errore) => console.warn('Aggiornamento non riuscito:', errore?.message));
    autoUpdater.on('update-downloaded', async (informazioni) => {
        if (proposto) {
            return;
        }
        proposto = true;
        const scelta = await chiedi(finestraCorrente(), {
            title: 'Aggiornamento pronto',
            message: 'È pronta una nuova versione di PICUS',
            detail: `La versione ${informazioni.version} si installa al riavvio. `
                + 'Se scegli «Più tardi», si installa quando chiudi PICUS.',
            buttons: ['Riavvia ora', 'Più tardi'],
        });
        if (scelta === 0) {
            autoUpdater.quitAndInstall();
        }
    });
    return () => {
        autoUpdater.checkForUpdates().catch((errore) => console.warn('Controllo aggiornamenti non riuscito:', errore?.message));
    };
}

function avvisoMac(finestraCorrente, { aggiornamenti }) {
    let inCorso = false;
    return async () => {
        if (inCorso) {
            return;
        }
        inCorso = true;
        try {
            const risposta = await net.fetch(`${aggiornamenti}/versione.json`, { cache: 'no-store' });
            if (!risposta.ok) {
                return;
            }
            const descrizione = await risposta.json();
            const versione = String(descrizione?.versione ?? '');
            const download = indirizzoDownload(descrizione, aggiornamenti, process.platform, process.arch);
            if (!download || !piuRecente(versione, app.getVersion()) || await rinviata(versione)) {
                return;
            }
            const scelta = await chiedi(finestraCorrente(), {
                title: 'Aggiornamento disponibile',
                message: 'È disponibile una nuova versione di PICUS',
                detail: `Scarica la versione ${versione}, apri il file .dmg e trascina PICUS in Applicazioni `
                    + 'al posto di quella attuale. L\'accesso e le impostazioni restano.',
                buttons: ['Scarica', 'Più tardi'],
            });
            if (scelta === 0) {
                await shell.openExternal(download);
            } else {
                await rinvia(versione);
            }
        } catch (errore) {
            console.warn('Controllo della versione non riuscito:', errore?.message);
        } finally {
            inCorso = false;
        }
    };
}

async function chiedi(finestra, opzioni) {
    const completo = { type: 'info', defaultId: 0, cancelId: 1, noLink: true, ...opzioni };
    const { response } = finestra && !finestra.isDestroyed()
        ? await dialog.showMessageBox(finestra, completo)
        : await dialog.showMessageBox(completo);
    return response;
}

const fileRinvio = () => path.join(app.getPath('userData'), 'aggiornamento-rinviato.json');

async function rinviata(versione) {
    try {
        const rinvio = JSON.parse(await readFile(fileRinvio(), 'utf8'));
        return rinvio.versione === versione && Date.now() - rinvio.il < RINVIO_MS;
    } catch {
        return false;
    }
}

async function rinvia(versione) {
    await writeFile(fileRinvio(), JSON.stringify({ versione, il: Date.now() }));
}

module.exports = { avviaAggiornamenti };
