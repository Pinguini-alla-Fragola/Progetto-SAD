import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import { createRequire } from 'node:module';

const { destinazione, piuRecente, chiaveFile, indirizzoDownload } = createRequire(import.meta.url)('../src/regole.js');

const PICUS = 'https://picus.esempio.it/';

describe('destinazione dei collegamenti', () => {
    const casi = [
        ['stessa origine di PICUS', 'https://picus.esempio.it/banco/dashboard#coda', PICUS, 'interna'],
        ['altro sito', 'https://www.openstreetmap.org/', PICUS, 'esterna'],
        ['PICUS senza HTTPS', 'http://picus.esempio.it/', PICUS, 'esterna'],
        ['dominio che inizia come quello di PICUS', 'https://picus.esempio.it.altro.it/', PICUS, 'esterna'],
        ['posta', 'mailto:banco@esempio.it', PICUS, 'esterna'],
        ['telefono', 'tel:+390811234567', PICUS, 'esterna'],
        ['file locale', 'file:///etc/passwd', PICUS, 'ignora'],
        ['javascript', 'javascript:alert(1)', PICUS, 'ignora'],
        ['indirizzo non valido', 'non è un indirizzo', PICUS, 'ignora'],
        ['indirizzo di PICUS non valido', 'https://picus.esempio.it/', 'non valido', 'ignora'],
    ];

    for (const [caso, indirizzo, base, attesa] of casi) {
        it(`${caso}: ${attesa}`, () => {
            assert.equal(destinazione(indirizzo, base), attesa);
        });
    }
});

describe('confronto delle versioni', () => {
    const casi = [
        ['minore più alta', '1.2.0', '1.1.9', true],
        ['numeri a due cifre', '1.10.0', '1.9.3', true],
        ['maggiore più alta', '2.0.0', '1.99.99', true],
        ['stessa versione', '1.0.0', '1.0.0', false],
        ['versione più vecchia e più corta', '1.0', '1.0.1', false],
        ['versione vuota', '', '1.0.0', false],
        ['versione assente', undefined, '1.0.0', false],
    ];

    for (const [caso, candidata, installata, attesa] of casi) {
        it(`${caso}: ${candidata} rispetto a ${installata} è ${attesa ? '' : 'non '}più recente`, () => {
            assert.equal(piuRecente(candidata, installata), attesa);
        });
    }
});

describe('file da scaricare per il Mac', () => {
    const descrizione = {
        versione: '1.2.0',
        file: { 'mac-arm64': 'PICUS-1.2.0-mac-arm64.dmg', 'mac-x64': 'PICUS-1.2.0-mac-x64.dmg' },
    };
    const base = 'https://github.com/org/repo/releases/download/app-ultima/';

    it('sceglie la chiave del file per il processore del computer', () => {
        assert.deepEqual([chiaveFile('darwin', 'arm64'), chiaveFile('darwin', 'x64')], ['mac-arm64', 'mac-x64']);
    });

    it('costruisce l\'indirizzo del file nella release', () => {
        assert.equal(indirizzoDownload(descrizione, base, 'darwin', 'arm64'), `${base}PICUS-1.2.0-mac-arm64.dmg`);
    });

    const senzaIndirizzo = [
        ['sistema senza file', descrizione, 'win32', 'x64'],
        ['nome con un percorso', { file: { 'mac-x64': '../altro.dmg' } }, 'darwin', 'x64'],
        ['descrizione assente', null, 'darwin', 'x64'],
    ];

    for (const [caso, dati, piattaforma, processore] of senzaIndirizzo) {
        it(`nessun indirizzo: ${caso}`, () => {
            assert.equal(indirizzoDownload(dati, base, piattaforma, processore), null);
        });
    }
});
