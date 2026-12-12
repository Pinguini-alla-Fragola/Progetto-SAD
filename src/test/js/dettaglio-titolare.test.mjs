/**
 * Pagina della OPT titolare (dettaglio-titolare.html): carica il modulo della pagina, mette «Annulla la richiesta» nel
 * menu ⋯ della testata condivisa e include una volta il dialog dell'annullamento. Accanto allo stato scrive «Inviata
 * oggi», «Inviata ieri», «Inviata 7 giorni fa», contando i giorni del calendario di Roma e non blocchi di 24 ore.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { descriviInvio } from '../../main/resources/static/js/dettaglio-richiesta.js';

const TEMPLATE = new URL('../../main/resources/templates/richieste/dettaglio-titolare.html', import.meta.url);

test('il template carica il modulo, usa la testata condivisa e include una volta il dialog dell\'annullamento', () => {
    const html = readFileSync(TEMPLATE, 'utf8');
    assert.match(html, /<script th:src="@\{\/js\/pagina-richiesta\.js\}" type="module"><\/script>/);
    assert.match(html, /<main id="contenuto"[^>]*data-richiesta-id=\$\{richiestaId\}/);
    assert.match(html, /dettaglio-parti :: testataPratica\(~\{:: fattiTitolare\}, ~\{:: vociTitolare\}\)/);
    assert.equal(html.match(/dettaglio-parti :: annullamento\}/g)?.length, 1);
    assert.match(html, /<button th:replace="~\{richieste\/dettaglio-parti :: ingressoAnnullamento\}"><\/button>/,
        'la voce del menu ⋯ che apre il dialog, dal frammento condiviso');
    assert.match(html, /<a class="btn btn-primary" href="\/richieste\/nuova">[\s\S]*?Invia nuova richiesta<\/a>/);
});

const ADESSO = new Date('2026-12-08T10:00:00Z');

test('oggi e ieri seguono la mezzanotte di Roma', () => {
    assert.equal(descriviInvio('2026-12-08T00:30:00Z', ADESSO), 'Inviata oggi');
    assert.equal(descriviInvio('2026-12-07T23:30:00Z', ADESSO), 'Inviata oggi', '00:30 a Roma è già l’8 dicembre');
    assert.equal(descriviInvio('2026-12-07T22:30:00Z', ADESSO), 'Inviata ieri');
});

test('dopo ieri conta i giorni', () => {
    assert.equal(descriviInvio('2026-12-06T10:00:00Z', ADESSO), 'Inviata l’altro ieri');
    assert.equal(descriviInvio('2026-12-01T09:31:00Z', ADESSO), 'Inviata 7 giorni fa');
});

test('il cambio dell’ora non sposta il conto dei giorni', () => {
    assert.equal(descriviInvio('2026-03-28T12:00:00Z', new Date('2026-03-29T12:00:00Z')), 'Inviata ieri');
    assert.equal(descriviInvio('2026-10-24T12:00:00Z', new Date('2026-10-25T12:00:00Z')), 'Inviata ieri');
});

test('un istante mancante o non valido non scrive nulla, uno nel futuro vale oggi', () => {
    assert.equal(descriviInvio(undefined, ADESSO), '');
    assert.equal(descriviInvio('non è una data', ADESSO), '');
    assert.equal(descriviInvio('2026-12-09T10:00:00Z', ADESSO), 'Inviata oggi');
});
