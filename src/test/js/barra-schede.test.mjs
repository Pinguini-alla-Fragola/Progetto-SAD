/** Barra delle sezioni del telefono: voce aperta, «Gestione» per Utenze e Catalogo, tocchi passati al menu laterale. */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { SCHERMO_TELEFONO, collegaBarraSchede, segnaSezioneAperta } from '../../main/resources/static/js/barra-schede.js';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';

/** Collegamento finto con indirizzo, data-sezioni, attributi e ascoltatori del clic. */
function link(hash, { sezioni, gruppo = 'barra', etichetta = hash.slice(1) } = {}) {
    const attributi = new Map();
    const ascoltatori = [];
    return {
        hash, gruppo, clic: 0,
        dataset: sezioni ? { sezioni } : {},
        querySelector: selettore => (['.etichetta', ':scope > span'].includes(selettore) ? { textContent: etichetta } : null),
        setAttribute: (nome, valore) => attributi.set(nome, valore),
        removeAttribute: nome => attributi.delete(nome),
        getAttribute: nome => attributi.get(nome) ?? null,
        addEventListener: (tipo, fn) => { if (tipo === 'click') ascoltatori.push(fn); },
        click() { this.clic++; },
        tocca(modifica = {}) {
            const evento = { button: 0, metaKey: false, ctrlKey: false, shiftKey: false, altKey: false, impedito: false,
                preventDefault() { this.impedito = true; }, ...modifica };
            for (const fn of ascoltatori) fn(evento);
            return evento;
        }
    };
}

function pagina({ dashboard = true, ritorno = null, telefono = true } = {}) {
    const titolo = { textContent: '' };
    const schermo = Object.assign(new EventTarget(), { matches: telefono });
    /** Ruota il telefono: la media query cambia e lo dice con l'evento change. */
    const ruota = barraInBasso => {
        schermo.matches = barraInBasso;
        schermo.dispatchEvent(new Event('change'));
    };
    const barra = [link('#panoramica'), link('#utenze', { sezioni: 'utenze catalogo', etichetta: 'Gestione' }), link('#richieste')];
    const scelta = [link('#utenze', { gruppo: 'scelta' }), link('#catalogo', { gruppo: 'scelta' })];
    const menu = [['#panoramica', 'Panoramica'], ['#richieste', 'Richieste'], ['#utenze', 'Utenze'], ['#catalogo', 'Catalogo']]
        .map(([hash, etichetta]) => link(hash, { gruppo: 'menu', etichetta }));
    /** La sezione aperta nel menu laterale, come la segna navigazione.js. */
    const apri = hash => {
        for (const voce of menu) {
            if (voce.hash === hash) voce.setAttribute('aria-current', 'location');
            else voce.removeAttribute('aria-current');
        }
    };
    const destinatari = new EventTarget();
    const doc = {
        barra, scelta, menu, apri,
        querySelectorAll: selettore => {
            assert.equal(selettore, '.barra-schede a, .gestione-scelta a');
            return [...barra, ...scelta];
        },
        getElementById: id => {
            if (id === 'workspace-title') return titolo;
            return dashboard && id === 'workspace-sidebar' ? {
                querySelectorAll: () => menu,
                querySelector: () => menu.find(voce => voce.getAttribute('aria-current')) ?? null
            } : null;
        },
        querySelector: selettore => {
            if (selettore === '.testata-destra a.nav-link') return ritorno;
            if (selettore === '.barra-schede a[aria-current="page"][data-sezioni]') {
                return barra.find(voce => voce.dataset.sezioni && voce.getAttribute('aria-current') === 'page') ?? null;
            }
            return null;
        },
        defaultView: { matchMedia: () => schermo },
        titolo, title: '', ruota,
        addEventListener: (...argomenti) => destinatari.addEventListener(...argomenti),
        dispatchEvent: evento => destinatari.dispatchEvent(evento)
    };
    return doc;
}

const aperte = voci => voci.filter(voce => voce.getAttribute('aria-current') === 'page').map(voce => voce.hash);

test('#684 la barra dell’app termina a 660 px inclusi, a 661 px torna il menu laterale', () => {
    // Su Windows il checkout può avere CRLF: si confrontano le righe, non le terminazioni.
    const css = readFileSync(new URL('../../main/resources/static/css/scrivania.css', import.meta.url), 'utf8')
        .replace(/\r\n/g, '\n');
    assert.equal(SCHERMO_TELEFONO, '(max-width: 660px)', 'soglia inclusiva della barra');
    assert.ok(css.includes(`@media ${SCHERMO_TELEFONO} {\n    html:has(.barra-schede)`),
        'scrivania.css mostra la barra con la stessa media query di SCHERMO_TELEFONO');
});

test('sul telefono nulla allarga la pagina oltre lo schermo, così la barra resta in basso e visibile', () => {
    const css = readFileSync(new URL('../../main/resources/static/css/scrivania.css', import.meta.url), 'utf8')
        .replace(/\r\n/g, '\n');
    const telefono = css.slice(css.indexOf(`@media ${SCHERMO_TELEFONO} {\n    .list-pills`));

    assert.match(css, /\n\.comune-origine \{[^}]*width: 1px; max-width: 1px;/,
        'il select nascosto del comune resta largo 1px anche fra i filtri degli elenchi');
    assert.match(telefono, /^@media[^{]*\{\n    \.list-pills \{[^}]*overflow-x: auto;[^}]*contain: inline-size;/,
        'la riga delle pillole scorre senza allargare il riquadro che la contiene');
});

test('«Gestione» risulta aperta sia in Utenze sia in Catalogo, e la scelta in cima segue la sezione', () => {
    const doc = pagina();
    segnaSezioneAperta(doc, 'catalogo');
    assert.deepEqual(aperte(doc.barra), ['#utenze']);
    assert.deepEqual(aperte(doc.scelta), ['#catalogo']);
    segnaSezioneAperta(doc, 'utenze');
    assert.deepEqual(aperte(doc.barra), ['#utenze']);
    assert.deepEqual(aperte(doc.scelta), ['#utenze']);
    segnaSezioneAperta(doc, 'richieste');
    assert.deepEqual(aperte(doc.barra), ['#richieste']);
    assert.deepEqual(aperte(doc.scelta), []);
});

test('nella dashboard la voce aperta segue la sezione mostrata, anche quella mostrata prima del collegamento', () => {
    const doc = pagina();
    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: { id: 'panoramica' } }, doc);
    collegaBarraSchede(doc);
    assert.deepEqual(aperte(doc.barra), ['#panoramica']);
    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: { id: 'catalogo' } }, doc);
    assert.deepEqual(aperte(doc.barra), ['#utenze']);
});

test('un tocco su una voce fa il clic della voce del menu laterale con lo stesso indirizzo', () => {
    const doc = pagina();
    collegaBarraSchede(doc);
    const evento = doc.barra[2].tocca();
    assert.equal(evento.impedito, true);
    assert.deepEqual(doc.menu.map(voce => voce.clic), [0, 1, 0, 0]);
    doc.scelta[1].tocca();
    assert.deepEqual(doc.menu.map(voce => voce.clic), [0, 1, 0, 1]);
});

test('con un tasto modificatore il collegamento resta del browser, per aprirlo in un’altra scheda', () => {
    const doc = pagina();
    collegaBarraSchede(doc);
    const evento = doc.barra[0].tocca({ metaKey: true });
    assert.equal(evento.impedito, false);
    assert.deepEqual(doc.menu.map(voce => voce.clic), [0, 0, 0, 0]);
});

test('fuori dalla dashboard risulta aperta la sezione a cui porta «indietro»', () => {
    const doc = pagina({ dashboard: false, ritorno: { hash: '#richieste' } });
    collegaBarraSchede(doc);
    assert.deepEqual(aperte(doc.barra), ['#richieste']);
    const evento = doc.barra[0].tocca();
    assert.equal(evento.impedito, false, 'le voci sono collegamenti normali alla dashboard');
});

test('fuori dalla dashboard, senza un ritorno a una sezione, nessuna voce risulta aperta', () => {
    const doc = pagina({ dashboard: false, ritorno: { hash: '' } });
    collegaBarraSchede(doc);
    assert.deepEqual(aperte(doc.barra), []);
});

test('sul telefono «Gestione» dà il titolo alla pagina di Utenze e di Catalogo; sugli schermi larghi resta quello della sezione', () => {
    const telefono = pagina();
    collegaBarraSchede(telefono);
    telefono.apri('#catalogo');
    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: { id: 'catalogo' } }, telefono);
    assert.equal(telefono.titolo.textContent, 'Gestione');
    assert.equal(telefono.title, 'Gestione · PICUS');

    const computer = pagina({ telefono: false });
    collegaBarraSchede(computer);
    computer.apri('#catalogo');
    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: { id: 'catalogo' } }, computer);
    assert.equal(computer.titolo.textContent, 'Catalogo');
});

test('ruotando il telefono il titolo segue la disposizione, nei due versi, senza cambiare sezione', () => {
    const doc = pagina();
    collegaBarraSchede(doc);
    doc.apri('#catalogo');
    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: { id: 'catalogo' } }, doc);
    assert.equal(doc.titolo.textContent, 'Gestione');

    doc.ruota(false);
    assert.equal(doc.titolo.textContent, 'Catalogo');
    assert.equal(doc.title, 'Catalogo · PICUS');

    doc.ruota(true);
    assert.equal(doc.titolo.textContent, 'Gestione');
    assert.equal(doc.title, 'Gestione · PICUS');

    // Fuori da Gestione la rotazione non cambia niente: il titolo è quello della sezione.
    doc.apri('#richieste');
    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: { id: 'richieste' } }, doc);
    doc.ruota(false);
    assert.equal(doc.titolo.textContent, 'Richieste');
});

test('con un ponte dell\u2019app che fallisce mentre controlla la vibrazione, il tocco apre comunque la sezione', t => {
    globalThis.Capacitor = { isPluginAvailable: () => { throw new Error('ponte non pronto'); } };
    t.after(() => { delete globalThis.Capacitor; });
    const doc = pagina();
    collegaBarraSchede(doc);
    doc.barra[2].tocca({ isTrusted: true });
    assert.deepEqual(doc.menu.map(voce => voce.clic), [0, 1, 0, 0]);
});
