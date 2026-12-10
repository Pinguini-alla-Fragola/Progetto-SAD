import test from 'node:test';
import assert from 'node:assert/strict';

globalThis.document ??= { querySelectorAll: () => [], getElementById: () => null, querySelector: () => null };
const { creaMisuraConCodice, prossimoCodice } = await import('../../main/resources/static/js/catalogo-banco.js');

const misura = codice => ({ dati: { codice } });

test('il codice segue il più alto della serie e ignora gli altri formati', () => {
    assert.equal(prossimoCodice([]), 'M01');
    assert.equal(prossimoCodice([misura('M01'), misura('m12'), misura('M03'), misura('EXTRA'), misura('M99-B')]), 'M13');
    assert.equal(prossimoCodice([misura('M99')]), 'M100');
});

test('il codice resta entro i 10 caratteri ammessi anche dopo M999999999 (#488)', () => {
    assert.equal(prossimoCodice([misura('M999999998')]), 'M999999999');
    assert.equal(prossimoCodice([misura('M01'), misura('M999999999')]), 'M02', 'il primo della serie ancora libero');
    assert.equal(prossimoCodice([misura('m01'), misura('M02'), misura('M999999999')]), 'M03', 'senza badare alle maiuscole');
    assert.equal(prossimoCodice([misura('M999999999')]), 'M01');
    for (const codice of [prossimoCodice([misura('M999999999')]), prossimoCodice([misura('M999999998')])]) {
        assert.ok(codice.length <= 10, codice);
    }
});

test('se il codice è appena stato usato, rilegge il catalogo e prova il successivo', async () => {
    const catalogo = [misura('M12')];
    const inviati = [];
    const creata = await creaMisuraConCodice({ nome: 'Prova' }, async (url, opzioni) => {
        if (!opzioni) return [...catalogo];
        inviati.push(opzioni.body.codice);
        if (inviati.length === 1) {
            catalogo.push(misura('M13'));
            throw Object.assign(new Error('Conflitto'), { stato: 409 });
        }
        return { dati: opzioni.body };
    });
    assert.deepEqual(inviati, ['M13', 'M14']);
    assert.deepEqual(creata.dati, { codice: 'M14', nome: 'Prova' });
});

test('gli altri errori e i conflitti ripetuti arrivano a chi sta creando la misura', async () => {
    for (const [stato, attesi] of [[400, 1], [409, 3]]) {
        let invii = 0;
        await assert.rejects(creaMisuraConCodice({ nome: 'Prova' }, async (url, opzioni) => {
            if (!opzioni) return [];
            invii++;
            throw Object.assign(new Error('Errore'), { stato });
        }), { stato });
        assert.equal(invii, attesi);
    }
});
