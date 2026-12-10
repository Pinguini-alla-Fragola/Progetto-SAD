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
        for (const indirizzo of ['https://www.openstreetmap.org/', 'http://picus.esempio.it/',
            'https://picus.esempio.it.altro.it/', 'mailto:banco@esempio.it', 'tel:+390811234567']) {
            assert.equal(destinazione(indirizzo, PICUS), 'esterna', indirizzo);
        }
    });

    it('ignora schemi locali o pericolosi e indirizzi non validi', () => {
        for (const indirizzo of ['file:///etc/passwd', 'javascript:alert(1)', 'non è un indirizzo']) {
            assert.equal(destinazione(indirizzo, PICUS), 'ignora', indirizzo);
        }
        assert.equal(destinazione('https://picus.esempio.it/', 'non valido'), 'ignora', 'origine di PICUS non valida');
    });
});

describe('confronto delle versioni', () => {
    it('riconosce una versione più recente parte per parte', () => {
        for (const [nuova, attuale] of [['1.2.0', '1.1.9'], ['1.10.0', '1.9.3'], ['2.0.0', '1.99.99']]) {
            assert.equal(piuRecente(nuova, attuale), true, `${nuova} dopo ${attuale}`);
        }
    });

    it('non propone la stessa versione né una più vecchia', () => {
        for (const [nuova, attuale] of [['1.0.0', '1.0.0'], ['1.0', '1.0.1'], ['', '1.0.0'], [undefined, '1.0.0']]) {
            assert.equal(piuRecente(nuova, attuale), false, `${nuova} rispetto a ${attuale}`);
        }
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
        assert.equal(indirizzoDownload(descrizione, base, 'win32', 'x64'), null, 'nessun file per Windows');
        assert.equal(indirizzoDownload({ file: { 'mac-x64': '../altro.dmg' } }, base, 'darwin', 'x64'), null,
            'nome con percorso');
        assert.equal(indirizzoDownload(null, base, 'darwin', 'x64'), null, 'descrizione mancante');
    });
});
