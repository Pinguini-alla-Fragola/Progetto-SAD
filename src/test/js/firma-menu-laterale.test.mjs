/*
 * La firma «Designed by PinguiniAllaFragola» sta in fondo al menu laterale ed è un collegamento esterno, senza hash:
 * gli script del menu (navigazione.js, avvio-menu.js, prima-vista.js) la saltano e non la trattano come una sezione.
 * avvio-menu.js e prima-vista.js sono script classici: girano in vm con un documento finto, col percorso del file
 * come nome perché la copertura li conti.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import vm from 'node:vm';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { sostituisciGlobali } from './supporto/ambiente.mjs';
import { VOCI_MENU, collegaNavigazioneSezioni } from '../../main/resources/static/js/navigazione.js';

const RADICE = fileURLToPath(new URL('../../main/resources/static/js/', import.meta.url));
const AVVIO_MENU = path.join(RADICE, 'avvio-menu.js');
const PRIMA_VISTA = path.join(RADICE, 'prima-vista.js');

/** Esegue uno script classico nel contesto dato, col suo percorso come nome del file. */
const esegui = (file, contesto) => vm.runInNewContext(fs.readFileSync(file, 'utf8'), contesto, { filename: file });

/** avvio-menu.js con l'indirizzo che ha il frammento dato, su schermo largo e senza preferenze salvate. */
const avviaMenu = (documento, hash) => esegui(AVVIO_MENU, {
    document: documento,
    location: { hash },
    matchMedia: () => ({ matches: false }),
    localStorage: { getItem: () => null }
});

/** prima-vista.js con l'indirizzo senza parametri. */
const mostraPrimaVista = documento =>
    esegui(PRIMA_VISTA, { document: documento, location: { search: '' }, URLSearchParams });

const SEZIONI = [['panoramica', 'Panoramica'], ['richieste', 'Richieste'], ['comunicazioni', 'Comunicazioni']];

/** Dashboard finta: menu laterale con le voci delle sezioni e, in fondo, la firma; un pannello per sezione. */
function dashboard() {
    const body = new NodoFinto('body');
    const menu = new NodoFinto('nav', { id: 'workspace-sidebar', classe: 'area-nav' });
    const voci = SEZIONI.map(([id, nome]) => {
        const voce = new NodoFinto('a');
        voce.hash = '#' + id;
        const etichetta = new NodoFinto('span');
        etichetta.textContent = nome;
        voce.append(etichetta);
        return voce;
    });
    // Come nel browser, un indirizzo senza frammento ha hash vuoto.
    const firma = new NodoFinto('a', { classe: 'area-nav-firma' });
    firma.hash = '';
    firma.append(Object.assign(new NodoFinto('span'), { textContent: 'Designed by PinguiniAllaFragola' }));
    menu.append(...voci, new NodoFinto('span', { classe: 'area-nav-separatore' }), firma);
    const pannelli = SEZIONI.map(([id]) => new NodoFinto('section', { id }));
    const titolo = new NodoFinto('h1', { id: 'workspace-title' });
    body.append(new NodoFinto('a', { classe: 'skip-link' }), new NodoFinto('main', { id: 'contenuto' }), menu, titolo,
        ...pannelli);
    const documento = {
        body,
        documentElement: new NodoFinto('html'),
        title: '',
        getElementById: id => (id ? body.discendenti().find(nodo => nodo.id === id) ?? null : null),
        querySelectorAll: selettore => body.querySelectorAll(selettore),
        querySelector: selettore => body.querySelector(selettore)
    };
    return { documento, menu, voci, firma, pannelli, titolo };
}

const aperta = voci => voci.filter(voce => voce.hasAttribute('aria-current'));

test('le voci del menu sono le sezioni: la firma in fondo resta fuori', () => {
    const { documento, voci } = dashboard();
    assert.equal(VOCI_MENU, '.area-nav a:not(.area-nav-firma)');
    assert.deepEqual(documento.querySelectorAll(VOCI_MENU), voci);
});

test('navigazione: senza hash si apre la prima sezione e la firma non diventa mai la voce corrente', t => {
    const { documento, voci, firma, pannelli, titolo } = dashboard();
    sostituisciGlobali(t, {
        window: { addEventListener() {}, scrollTo() {} },
        location: { hash: '' },
        history: { pushState() {} }
    });

    collegaNavigazioneSezioni(documento);

    assert.deepEqual(aperta(voci), [voci[0]], 'senza hash è aperta la prima sezione, non la firma');
    assert.equal(firma.hasAttribute('aria-current'), false);
    assert.deepEqual(pannelli.map(pannello => pannello.hidden), [false, true, true]);
    assert.equal(titolo.textContent, 'Panoramica');
    assert.equal(firma.eventi.click, undefined, 'il clic sulla firma apre il sito, non una sezione');
});

test('avvio-menu: senza hash segna la prima sezione, non la firma che ha anch’essa hash vuoto', () => {
    const { documento, voci, firma } = dashboard();
    avviaMenu(documento, '');

    assert.deepEqual(aperta(voci), [voci[0]]);
    assert.equal(firma.hasAttribute('aria-current'), false);
    assert.ok(documento.documentElement.classList.contains('menu-pronto'));
});

test('prima-vista: mostra la sezione segnata senza cercare un pannello per la firma', () => {
    const { documento, voci, pannelli, titolo } = dashboard();
    voci[2].setAttribute('aria-current', 'location');
    documento.documentElement.classList.add('in-avvio');

    mostraPrimaVista(documento);

    assert.deepEqual(pannelli.map(pannello => pannello.hidden), [true, true, false]);
    assert.equal(titolo.textContent, 'Comunicazioni');
    assert.equal(documento.documentElement.classList.contains('in-avvio'), false);
});

test('avvio con l’hash di un’altra sezione: avvio-menu e prima-vista aprono quella, la firma resta fuori', () => {
    const { documento, voci, firma, pannelli, titolo } = dashboard();
    documento.documentElement.classList.add('in-avvio');

    avviaMenu(documento, '#richieste');
    mostraPrimaVista(documento);

    assert.deepEqual(aperta(voci), [voci[1]]);
    assert.equal(firma.hasAttribute('aria-current'), false);
    assert.deepEqual(pannelli.map(pannello => pannello.hidden), [true, false, true]);
    assert.equal(titolo.textContent, 'Richieste');
    assert.equal(documento.documentElement.classList.contains('in-avvio'), false);
});
