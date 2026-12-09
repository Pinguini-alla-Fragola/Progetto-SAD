import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const { destinazione, piuRecente, chiaveFile, indirizzoDownload } = createRequire(import.meta.url)('../src/regole.js');

const PICUS = 'https://picus.esempio.it/';

describe('destinazione dei collegamenti', () => {
    it('resta nella finestra sulla stessa origine di PICUS', () => {
        assert.equal(destinazione('https://picus.esempio.it/banco/dashboard#coda', PICUS), 'interna');
    });

    it('apre nel browser gli altri siti, la posta e il telefono', () => {
        assert.equal(destinazione('https://www.openstreetmap.org/', PICUS), 'esterna');
        assert.equal(destinazione('http://picus.esempio.it/', PICUS), 'esterna');
        assert.equal(destinazione('https://picus.esempio.it.altro.it/', PICUS), 'esterna');
        assert.equal(destinazione('mailto:banco@esempio.it', PICUS), 'esterna');
        assert.equal(destinazione('tel:+390811234567', PICUS), 'esterna');
    });

    it('ignora schemi locali o pericolosi e indirizzi non validi', () => {
        assert.equal(destinazione('file:///etc/passwd', PICUS), 'ignora');
        assert.equal(destinazione('javascript:alert(1)', PICUS), 'ignora');
        assert.equal(destinazione('non è un indirizzo', PICUS), 'ignora');
        assert.equal(destinazione('https://picus.esempio.it/', 'non valido'), 'ignora');
    });
});

describe('confronto delle versioni', () => {
    it('riconosce una versione più recente parte per parte', () => {
        assert.equal(piuRecente('1.2.0', '1.1.9'), true);
        assert.equal(piuRecente('1.10.0', '1.9.3'), true);
        assert.equal(piuRecente('2.0.0', '1.99.99'), true);
    });

    it('non propone la stessa versione né una più vecchia', () => {
        assert.equal(piuRecente('1.0.0', '1.0.0'), false);
        assert.equal(piuRecente('1.0', '1.0.1'), false);
        assert.equal(piuRecente('', '1.0.0'), false);
        assert.equal(piuRecente(undefined, '1.0.0'), false);
    });
});

describe('file da scaricare per il Mac', () => {
    const descrizione = {
        versione: '1.2.0',
        file: { 'mac-arm64': 'PICUS-1.2.0-mac-arm64.dmg', 'mac-x64': 'PICUS-1.2.0-mac-x64.dmg' },
    };
    const base = 'https://github.com/org/repo/releases/download/app-ultima/';

    it('sceglie il file per il processore del computer', () => {
        assert.equal(chiaveFile('darwin', 'arm64'), 'mac-arm64');
        assert.equal(chiaveFile('darwin', 'x64'), 'mac-x64');
        assert.equal(indirizzoDownload(descrizione, base, 'darwin', 'arm64'),
            'https://github.com/org/repo/releases/download/app-ultima/PICUS-1.2.0-mac-arm64.dmg');
    });

    it('non costruisce indirizzi da nomi mancanti o con percorsi', () => {
        assert.equal(indirizzoDownload(descrizione, base, 'win32', 'x64'), null);
        assert.equal(indirizzoDownload({ file: { 'mac-x64': '../altro.dmg' } }, base, 'darwin', 'x64'), null);
        assert.equal(indirizzoDownload(null, base, 'darwin', 'x64'), null);
    });
});
