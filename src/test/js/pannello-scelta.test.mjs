/**
 * Il pannello dei menu a tendina e dei calendari di PICUS si apre vicino al campo e resta tutto dentro la finestra:
 * sotto, sopra o, se non c'è posto né sotto né sopra, alzato quanto basta; in orizzontale allineato al campo.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { posizionePannello } from '../../main/resources/static/js/pannello-scelta.js';

const FINESTRA = { innerWidth: 1366, innerHeight: 768 };
const campo = (top, left, { altezza = 46, larghezza = 280 } = {}) =>
    ({ top, bottom: top + altezza, left, right: left + larghezza });
const pannello = (offsetHeight, offsetWidth = 280) => ({ offsetHeight, offsetWidth });

test('si apre sotto il campo, allineato al suo bordo sinistro, quando sotto c’è posto', () => {
    assert.deepEqual(posizionePannello(campo(100, 20), pannello(200), FINESTRA), { top: 152, left: 20 });
});

test('si apre sopra il campo quando sotto non c’è posto e sopra ce n’è di più', () => {
    assert.deepEqual(posizionePannello(campo(600, 20), pannello(300), FINESTRA), { top: 294, left: 20 });
});

test('se non entra né sotto né sopra sale quanto basta per restare tutto nella finestra', () => {
    const tablet = { innerWidth: 768, innerHeight: 1024 };
    const { top } = posizionePannello(campo(489, 200), pannello(490, 320), tablet);
    assert.equal(top, 1024 - 490 - 8, 'il fondo del calendario, con «Conferma», resta a 8 px dal bordo');
    assert.equal(posizionePannello(campo(300, 20), pannello(900), FINESTRA).top, 8, 'più alto della finestra: parte dall’alto');
});

test('vicino al bordo destro si allinea al bordo destro del campo, non oltre', () => {
    const tablet = { innerWidth: 768, innerHeight: 1024 };
    const stretto = campo(200, 600, { larghezza: 117 });
    assert.deepEqual(posizionePannello(stretto, pannello(200, 201), tablet), { top: 252, left: 717 - 201 });
    const largo = campo(200, 40, { larghezza: 117 });
    assert.equal(posizionePannello(largo, pannello(200, 900), tablet).left, 8, 'più largo della finestra: parte dal margine');
});
