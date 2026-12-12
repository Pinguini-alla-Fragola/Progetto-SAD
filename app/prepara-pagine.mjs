// Copia la pagina «PICUS non raggiungibile» e la configurazione condivisa nella cartella di un'app.
// Uso: node ../prepara-pagine.mjs <cartella> [--in-linea]   (da app/desktop o da app/mobile)
//
// --in-linea (app mobile): con server.url, Capacitor su Android serve dai file dell'app solo la pagina
// d'errore e non i file che richiama, quindi stile, logo e script finiscono dentro la pagina.
import { createHash } from 'node:crypto';
import { copyFileSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const qui = dirname(fileURLToPath(import.meta.url));
const destinazione = process.argv[2];
const inLinea = process.argv.includes('--in-linea');
if (!destinazione) {
    console.error('Indica la cartella di destinazione, per esempio: node ../prepara-pagine.mjs www');
    process.exit(1);
}

const configurazione = JSON.parse(readFileSync(join(qui, 'configurazione.json'), 'utf8'));
for (const chiave of ['indirizzo', 'aggiornamenti']) {
    const valore = new URL(configurazione[chiave]);
    if (valore.protocol !== 'https:') {
        console.error(`configurazione.json: ${chiave} deve essere un indirizzo https`);
        process.exit(1);
    }
}

const cartella = resolve(destinazione);
mkdirSync(cartella, { recursive: true });
const sorgente = join(qui, 'non-raggiungibile');
for (const file of ['non-raggiungibile.html', 'non-raggiungibile.css', 'non-raggiungibile.js', 'picus.svg']) {
    copyFileSync(join(sorgente, file), join(cartella, file));
}
const impostazioni = `window.PICUS_INDIRIZZO = ${JSON.stringify(configurazione.indirizzo)};\n`;
writeFileSync(join(cartella, 'configurazione.js'), impostazioni);
if (inLinea) {
    writeFileSync(join(cartella, 'non-raggiungibile.html'), paginaInLinea());
}
// Capacitor vuole un index.html nella cartella web: non si vede mai, perché l'app apre subito PICUS.
copyFileSync(join(cartella, 'non-raggiungibile.html'), join(cartella, 'index.html'));
writeFileSync(join(cartella, 'configurazione.json'), `${JSON.stringify(configurazione, null, 2)}\n`);
console.log(`Pagine pronte in ${cartella} per ${configurazione.indirizzo}`);

function paginaInLinea() {
    // Su Windows git può dare i file con CRLF: il browser calcola gli hash della CSP sul testo con soli LF.
    const leggi = (file) => readFileSync(join(sorgente, file), 'utf8').replaceAll(/\r\n?/g, '\n');
    const impronta = (testo) => `'sha256-${createHash('sha256').update(testo).digest('base64')}'`;
    const stile = leggi('non-raggiungibile.css');
    const script = `${impostazioni}window.PICUS_CONTROLLA_RETE = true;\n${leggi('non-raggiungibile.js')}`;
    if (/<\/(script|style)/i.test(script + stile)) {
        console.error('Lo script o lo stile della pagina contengono un tag di chiusura: non si possono mettere in linea.');
        process.exit(1);
    }
    const logo = `data:image/svg+xml;base64,${Buffer.from(leggi('picus.svg')).toString('base64')}`;
    const sicurezza = `default-src 'none'; script-src ${impronta(script)}; style-src ${impronta(stile)}; `
        + `img-src data:; connect-src ${new URL(configurazione.indirizzo).origin}`;
    const sostituzioni = [
        [`content="default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self'"`, `content="${sicurezza}"`],
        ['<link rel="stylesheet" href="non-raggiungibile.css">', `<style>${stile}</style>`],
        ['src="picus.svg"', `src="${logo}"`],
        ['<script src="configurazione.js"></script>\n<script src="non-raggiungibile.js"></script>', `<script>${script}</script>`],
    ];
    let pagina = leggi('non-raggiungibile.html');
    for (const [vecchio, nuovo] of sostituzioni) {
        if (pagina.split(vecchio).length !== 2) {
            console.error(`non-raggiungibile.html: non trovo una sola volta ${vecchio}`);
            process.exit(1);
        }
        pagina = pagina.replace(vecchio, () => nuovo);
    }
    return pagina;
}
