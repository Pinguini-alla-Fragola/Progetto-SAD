// Copia la pagina «PICUS non raggiungibile» e la configurazione condivisa nella cartella di un'app.
// Uso: node ../prepara-pagine.mjs <cartella>   (da app/desktop o da app/mobile)
import { copyFileSync, mkdirSync, readFileSync, writeFileSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const qui = dirname(fileURLToPath(import.meta.url));
const destinazione = process.argv[2];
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
// Capacitor vuole un index.html nella cartella web: non si vede mai, perché l'app apre subito PICUS.
copyFileSync(join(sorgente, 'non-raggiungibile.html'), join(cartella, 'index.html'));
writeFileSync(join(cartella, 'configurazione.js'),
    `globalThis.PICUS_INDIRIZZO = ${JSON.stringify(configurazione.indirizzo)};\n`);
writeFileSync(join(cartella, 'configurazione.json'), `${JSON.stringify(configurazione, null, 2)}\n`);
console.log(`Pagine pronte in ${cartella} per ${configurazione.indirizzo}`);
