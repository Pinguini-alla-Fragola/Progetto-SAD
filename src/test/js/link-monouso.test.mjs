import test from 'node:test';
import assert from 'node:assert/strict';

import { leggiTokenDelLink, messaggiDelLink } from '../../main/resources/static/js/link-monouso.js';

// Lettura del token dei link monouso (attivazione e recupero della password) e pulizia dell'indirizzo.

function indirizzo({ pathname = '/recupera', search = '', hash = '' } = {}) {
    return { pathname, search, hash };
}

function cronologia() {
    const sostituzioni = [];
    return { sostituzioni, replaceState: (stato, titolo, url) => sostituzioni.push([stato, titolo, url]) };
}

test('token nel frammento: lo restituisce e ripulisce l’indirizzo dalla cronologia', () => {
    const storia = cronologia();

    assert.equal(leggiTokenDelLink(indirizzo({ hash: '#token=abc_DEF-123' }), storia), 'abc_DEF-123');
    assert.deepEqual(storia.sostituzioni, [[null, '', '/recupera']]);
});

test('token codificato nel frammento: lo restituisce decodificato, come lo ha emesso il server', () => {
    assert.equal(leggiTokenDelLink(indirizzo({ hash: '#token=a%2Bb%2Fc%3D' }), cronologia()), 'a+b/c=');
});

test('token nella query string: non vale, ma l’indirizzo viene ripulito', () => {
    const storia = cronologia();

    assert.equal(leggiTokenDelLink(indirizzo({ pathname: '/attiva', search: '?token=vecchio' }), storia), null);
    assert.deepEqual(storia.sostituzioni, [[null, '', '/attiva']]);
});

test('frammento e query string insieme: vale il frammento', () => {
    assert.equal(leggiTokenDelLink(indirizzo({ search: '?token=vecchio', hash: '#token=nuovo' }), cronologia()), 'nuovo');
});

test('indirizzo senza frammento né query string: nessun token e cronologia intatta', () => {
    const storia = cronologia();

    assert.equal(leggiTokenDelLink(indirizzo(), storia), null);
    assert.deepEqual(storia.sostituzioni, []);
});

test('token vuoto, fatto di spazi o assente: nessun token, ma l’indirizzo è comunque ripulito', () => {
    for (const hash of ['#token=', '#token=%20%20', '#altro=1', '#']) {
        const storia = cronologia();
        assert.equal(leggiTokenDelLink(indirizzo({ hash }), storia), null, hash);
        assert.deepEqual(storia.sostituzioni, [[null, '', '/recupera']], hash);
    }
});

test('messaggi del link: il limite ha il suo testo, la richiesta non partita lo dice senza dettagli', () => {
    const { descriviErrore, descriviRichiestaNonInviata } = messaggiDelLink('hai chiesto troppi link per questo indirizzo');

    assert.equal(descriviErrore({ stato: 429 }), 'Hai chiesto troppi link per questo indirizzo. Riprova tra qualche minuto.');
    assert.equal(descriviRichiestaNonInviata({ stato: 429 }),
        'Richiesta non inviata: hai chiesto troppi link per questo indirizzo. Riprova tra qualche minuto.');
    assert.equal(descriviRichiestaNonInviata({ stato: 503 }), 'Richiesta non inviata. Riprova tra qualche minuto.');
    assert.equal(descriviRichiestaNonInviata(new TypeError('Failed to fetch')),
        'Richiesta non inviata. Riprova tra qualche minuto.');
});
