'use strict';

// Regole senza Electron, così si provano con node --test.

const SCHEMI_ESTERNI = new Set(['https:', 'http:', 'mailto:', 'tel:']);

function analizza(indirizzo) {
    try {
        return new URL(indirizzo);
    } catch {
        return null;
    }
}

/** Dove va un collegamento: dentro la finestra (stessa origine di PICUS), nel browser o da nessuna parte. */
function destinazione(indirizzo, base) {
    const url = analizza(indirizzo);
    const picus = analizza(base);
    if (!url || !picus) {
        return 'ignora';
    }
    if (url.origin === picus.origin) {
        return 'interna';
    }
    return SCHEMI_ESTERNI.has(url.protocol) ? 'esterna' : 'ignora';
}

/** true se la versione candidata (1.2.3) è più recente di quella installata. */
function piuRecente(candidata, installata) {
    const parti = (versione) => String(versione ?? '').trim().split(/[.-]/).slice(0, 3)
        .map((pezzo) => Number.parseInt(pezzo, 10))
        .map((numero) => (Number.isFinite(numero) ? numero : 0));
    const a = parti(candidata);
    const b = parti(installata);
    for (let i = 0; i < 3; i += 1) {
        const x = a[i] ?? 0;
        const y = b[i] ?? 0;
        if (x !== y) {
            return x > y;
        }
    }
    return false;
}

/** Chiave del file giusto in versione.json per questo computer, per esempio «mac-arm64». */
function chiaveFile(piattaforma, architettura) {
    if (piattaforma === 'darwin') {
        return architettura === 'arm64' ? 'mac-arm64' : 'mac-x64';
    }
    if (piattaforma === 'win32') {
        return 'windows-x64';
    }
    return 'linux-x64-appimage';
}

/** Indirizzo da cui scaricare la nuova versione, o null se versione.json non la offre. */
function indirizzoDownload(descrizione, base, piattaforma, architettura) {
    const nome = descrizione?.file?.[chiaveFile(piattaforma, architettura)];
    if (typeof nome !== 'string' || nome === '' || nome.includes('/')) {
        return null;
    }
    return `${base.replace(/\/+$/, '')}/${encodeURIComponent(nome)}`;
}

module.exports = { destinazione, piuRecente, chiaveFile, indirizzoDownload };
