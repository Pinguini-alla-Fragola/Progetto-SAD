import test from 'node:test';
import assert from 'node:assert/strict';

import { creaMisuraConCodice, prossimoCodice } from '../../main/resources/static/js/catalogo-banco.js';

const misura = codice => ({ dati: { codice } });
/** Lunghezza massima del codice di una misura accettata dal server. */
const LUNGHEZZA_MASSIMA = 10;
/** Tentativi di creazione prima di arrendersi a conflitti ripetuti. */
const TENTATIVI = 3;

test('il codice segue il più alto della serie e ignora gli altri formati', () => {
    assert.equal(prossimoCodice([]), 'M01', 'un catalogo vuoto parte da M01');
    assert.equal(prossimoCodice([misura('M01'), misura('m12'), misura('M03'), misura('EXTRA'), misura('M99-B')]), 'M13');
    assert.equal(prossimoCodice([misura('M99')]), 'M100', 'dopo due cifre se ne usa una terza');
});

test('il codice resta entro i 10 caratteri ammessi anche dopo M999999999 (#488)', () => {
    assert.equal(prossimoCodice([misura('M999999998')]), 'M999999999');
    assert.equal(prossimoCodice([misura('M01'), misura('M999999999')]), 'M02', 'il primo della serie ancora libero');
    assert.equal(prossimoCodice([misura('m01'), misura('M02'), misura('M999999999')]), 'M03', 'senza badare alle maiuscole');
    assert.equal(prossimoCodice([misura('M999999999')]), 'M01');
    for (const codice of [prossimoCodice([misura('M999999999')]), prossimoCodice([misura('M999999998')])]) {
        assert.ok(codice.length <= LUNGHEZZA_MASSIMA, codice);
    }
});

/** Server finto: restituisce il catalogo alle letture e risponde agli invii con {@code invia}. */
function server(invia, catalogo = []) {
    const inviati = [];
    const chiama = async (url, opzioni) => {
        if (!opzioni) return [...catalogo];
        inviati.push(opzioni.body.codice);
        return invia(opzioni, inviati.length);
    };
    return { chiama, inviati };
}

const errore = stato => Object.assign(new Error('Errore'), { stato });

test('se il codice è appena stato usato, rilegge il catalogo e prova il successivo', async () => {
    const catalogo = [misura('M12')];
    const { chiama, inviati } = server((opzioni, invio) => {
        if (invio > 1) return { dati: opzioni.body };
        catalogo.push(misura('M13'));
        throw errore(409);
    }, catalogo);

    const creata = await creaMisuraConCodice({ nome: 'Prova' }, chiama);

    assert.deepEqual(inviati, ['M13', 'M14']);
    assert.deepEqual(creata.dati, { codice: 'M14', nome: 'Prova' });
});

test('un errore diverso dal conflitto arriva subito a chi sta creando la misura', async () => {
    const { chiama, inviati } = server(() => { throw errore(400); });

    await assert.rejects(creaMisuraConCodice({ nome: 'Prova' }, chiama), { stato: 400 });

    assert.equal(inviati.length, 1, 'nessun nuovo tentativo');
});

test('conflitti ripetuti arrivano a chi sta creando la misura dopo i tentativi previsti', async () => {
    const { chiama, inviati } = server(() => { throw errore(409); });

    await assert.rejects(creaMisuraConCodice({ nome: 'Prova' }, chiama), { stato: 409 });

    assert.equal(inviati.length, TENTATIVI);
});
