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
        querySelector: selettore => (selettore === '.etichetta' ? { textContent: etichetta } : null),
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
    const barra = [link('#panoramica'), link('#utenze', { sezioni: 'utenze catalogo', etichetta: 'Gestione' }), link('#richieste')];
    const scelta = [link('#utenze', { gruppo: 'scelta' }), link('#catalogo', { gruppo: 'scelta' })];
    const menu = ['#panoramica', '#richieste', '#utenze', '#catalogo'].map(hash => link(hash, { gruppo: 'menu' }));
    const destinatari = new EventTarget();
    const doc = {
        barra, scelta, menu,
        querySelectorAll: selettore => {
            assert.equal(selettore, '.barra-schede a, .gestione-scelta a');
            return [...barra, ...scelta];
        },
        getElementById: id => {
            if (id === 'workspace-title') return titolo;
            return dashboard && id === 'workspace-sidebar' ? { querySelectorAll: () => menu } : null;
        },
        querySelector: selettore => {
            if (selettore === '.testata-destra a.nav-link') return ritorno;
            if (selettore === '.barra-schede a[aria-current="page"][data-sezioni]') {
                return barra.find(voce => voce.dataset.sezioni && voce.getAttribute('aria-current') === 'page') ?? null;
            }
            return null;
        },
        defaultView: { matchMedia: () => ({ matches: telefono }) },
        titolo, title: '',
        addEventListener: (...argomenti) => destinatari.addEventListener(...argomenti),
        dispatchEvent: evento => destinatari.dispatchEvent(evento)
    };
    return doc;
}

const aperte = voci => voci.filter(voce => voce.getAttribute('aria-current') === 'page').map(voce => voce.hash);

test('la soglia del telefono è la stessa del CSS che mostra la barra', () => {
    const css = readFileSync(new URL('../../main/resources/static/css/scrivania.css', import.meta.url), 'utf8');
    assert.ok(css.includes(`@media ${SCHERMO_TELEFONO} {\n    body:has(.barra-schede)`),
        'scrivania.css mostra la barra con la stessa media query di SCHERMO_TELEFONO');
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
    telefono.titolo.textContent = 'Catalogo';
    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: { id: 'catalogo' } }, telefono);
    assert.equal(telefono.titolo.textContent, 'Gestione');
    assert.equal(telefono.title, 'Gestione · PICUS');

    const computer = pagina({ telefono: false });
    collegaBarraSchede(computer);
    computer.titolo.textContent = 'Catalogo';
    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: { id: 'catalogo' } }, computer);
    assert.equal(computer.titolo.textContent, 'Catalogo');
});
