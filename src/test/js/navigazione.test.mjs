/*
 * Navigazione tra le sezioni della dashboard: un tocco mostra una sola sezione con il suo titolo e aggiunge al più una
 * voce alla cronologia; il ritorno indietro passa da hashchange senza aggiungerne altre; i clic con un tasto
 * modificatore restano del browser. Cronologia, indirizzo, finestra e misure del pannello sono finti.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { sostituisciGlobali } from './supporto/ambiente.mjs';
import { EVENTI } from '../../main/resources/static/js/eventi-area.js';
import { VOCI_MENU, collegaNavigazioneSezioni } from '../../main/resources/static/js/navigazione.js';

/** Voce del menu con il suo indirizzo, gli attributi e gli ascoltatori del clic. */
function voce(hash, etichetta) {
    const attributi = new Map();
    const ascoltatori = [];
    return {
        hash, attributi,
        querySelector: selettore => selettore === ':scope > span' ? { textContent: etichetta } : null,
        setAttribute: (nome, valore) => attributi.set(nome, valore),
        removeAttribute: nome => attributi.delete(nome),
        addEventListener: (tipo, fn) => { if (tipo === 'click') ascoltatori.push(fn); },
        tocca(modifica = {}) {
            const evento = { button: 0, metaKey: false, ctrlKey: false, shiftKey: false, altKey: false, impedito: false,
                preventDefault() { this.impedito = true; }, ...modifica };
            for (const fn of ascoltatori) fn(evento);
            return evento;
        }
    };
}

/** Pannello di una sezione: registra i focus e le misure lette, con la cima che il test decide. */
function pannello(id, registro) {
    const classi = new Set();
    return {
        id, hidden: true, cima: 0, dataset: {}, classi,
        classList: { add: nome => classi.add(nome) },
        focus: opzioni => registro.focus.push({ id, opzioni }),
        getBoundingClientRect() { registro.misure++; return { top: this.cima }; }
    };
}

/** Dashboard con Panoramica e Richieste, cronologia e finestra finte; parte dall'hash indicato. */
function dashboard(t, hashIniziale = '') {
    const registro = { focus: [], misure: 0, pushState: [], replaceState: [], scrollTo: [], mostrate: [] };
    const voci = [voce('#panoramica', 'Panoramica'), voce('#richieste', 'Richieste')];
    const pannelli = Object.fromEntries(['panoramica', 'richieste'].map(id => [id, pannello(id, registro)]));
    const titolo = { textContent: '' };
    const finestra = new EventTarget();
    finestra.scrollY = 0;
    finestra.scrollTo = (x, y) => registro.scrollTo.push(y === undefined ? x : [x, y]);
    const indirizzo = { hash: hashIniziale };
    const doc = Object.assign(new EventTarget(), {
        title: '',
        querySelectorAll: selettore => selettore === VOCI_MENU ? voci : [],
        querySelector: selettore => selettore === '.skip-link' ? { addEventListener() {} } : null,
        getElementById: id => pannelli[id] ?? (id === 'workspace-title' ? titolo : null)
    });
    doc.addEventListener(EVENTI.SEZIONE_MOSTRATA, evento => registro.mostrate.push(evento.detail.pannello.id));
    sostituisciGlobali(t, {
        window: finestra,
        location: indirizzo,
        history: {
            pushState: (_, __, hash) => { registro.pushState.push(hash); indirizzo.hash = hash; },
            replaceState: (_, __, hash) => { registro.replaceState.push(hash); indirizzo.hash = hash; }
        }
    });
    collegaNavigazioneSezioni(doc);
    /** Il tasto o il gesto Indietro: il browser cambia l'hash e lo dice con hashchange. */
    const indietro = hash => {
        indirizzo.hash = hash;
        finestra.dispatchEvent(new Event('hashchange'));
    };
    /**
     * Indietro o Avanti come li fa il browser con il ripristino automatico: popstate con la pagina ancora dov'era,
     * poi lo scorrimento della voce di cronologia rimesso dal browser, poi hashchange.
     */
    const cronologia = (hash, scorrimentoDelBrowser) => {
        indirizzo.hash = hash;
        finestra.dispatchEvent(new Event('popstate'));
        finestra.scrollY = scorrimentoDelBrowser;
        finestra.dispatchEvent(new Event('hashchange'));
    };
    const visibili = () => Object.values(pannelli).filter(p => !p.hidden).map(p => p.id);
    const corrente = () => voci.filter(v => v.attributi.get('aria-current') === 'location').map(v => v.hash);
    return { doc, voci, pannelli, titolo, registro, indietro, cronologia, visibili, corrente, finestra };
}

test('un tocco su Richieste mostra una sola sezione, con il suo titolo e una sola voce nella cronologia', t => {
    const d = dashboard(t);
    assert.deepEqual(d.visibili(), ['panoramica']);
    d.registro.mostrate.length = 0;

    const evento = d.voci[1].tocca();
    assert.equal(evento.impedito, true);
    assert.deepEqual(d.registro.pushState, ['#richieste']);
    assert.deepEqual(d.visibili(), ['richieste']);
    assert.deepEqual(d.corrente(), ['#richieste']);
    assert.equal(d.titolo.textContent, 'Richieste');
    assert.equal(d.doc.title, 'Richieste · PICUS');
    assert.deepEqual(d.registro.mostrate, ['richieste']);
    assert.deepEqual(d.registro.focus, [{ id: 'richieste', opzioni: { preventScroll: true } }]);
    assert.equal(d.registro.misure, 1, 'una sola misura del pannello per tocco');
    assert.deepEqual(d.registro.scrollTo, [], 'il pannello è già in vista: la pagina non si sposta');
});

for (const [sezione, titolo] of [['panoramica', 'Panoramica'], ['richieste', 'Richieste']]) {
    test(`#684 ingresso con #${sezione}, un altro tocco aggiorna la sezione senza riscrivere la cronologia`, t => {
        const hash = '#' + sezione;
        const d = dashboard(t, hash);
        d.registro.mostrate.length = 0;

        d.voci.find(voce => voce.hash === hash).tocca();

        assert.deepEqual(d.registro.pushState, [], 'nessuna voce in più');
        assert.deepEqual(d.registro.replaceState, [], 'il frammento era già corretto');
        assert.deepEqual(d.visibili(), [sezione], 'un solo pannello');
        assert.deepEqual(d.corrente(), [hash], 'voce attiva');
        assert.equal(d.doc.title, titolo + ' · PICUS', 'titolo della pagina');
        assert.deepEqual(d.registro.focus.map(({ id }) => id), [sezione], 'focus sul pannello');
        assert.deepEqual(d.registro.mostrate, [sezione], 'una sola rilettura intenzionale');
    });
}

test('tocchi rapidi A → B → A: resta A, con focus, voce aperta e cronologia coerenti', t => {
    const d = dashboard(t);
    d.voci[1].tocca();
    d.voci[0].tocca();
    assert.deepEqual(d.visibili(), ['panoramica']);
    assert.deepEqual(d.corrente(), ['#panoramica']);
    assert.equal(d.registro.focus.at(-1).id, 'panoramica');
    assert.deepEqual(d.registro.pushState, ['#richieste', '#panoramica']);
});

test('Indietro passa da hashchange: mostra la sezione precedente senza nuove voci nella cronologia né focus', t => {
    const d = dashboard(t);
    d.voci[1].tocca();
    const focusPrima = d.registro.focus.length;
    d.indietro('');
    assert.deepEqual(d.visibili(), ['panoramica']);
    assert.deepEqual(d.corrente(), ['#panoramica']);
    assert.deepEqual(d.registro.pushState, ['#richieste']);
    assert.equal(d.registro.focus.length, focusPrima, 'il ritorno non sposta il focus');
});

test('un pannello che parte sopra lo schermo riporta la pagina in cima', t => {
    const d = dashboard(t);
    d.pannelli.richieste.cima = -120;
    d.voci[1].tocca();
    assert.deepEqual(d.registro.scrollTo, [[0, 0]]);
});

test('con un tasto modificatore o un pulsante diverso dal principale il collegamento resta del browser', t => {
    for (const modifica of [{ ctrlKey: true }, { metaKey: true }, { shiftKey: true }, { altKey: true }, { button: 1 }]) {
        const d = dashboard(t);
        const evento = d.voci[1].tocca(modifica);
        assert.equal(evento.impedito, false, JSON.stringify(modifica));
        assert.deepEqual(d.registro.pushState, []);
        assert.deepEqual(d.visibili(), ['panoramica']);
    }
});

test('entrati senza frammento, un tocco sulla sezione già mostrata non aggiunge una voce per la stessa schermata', t => {
    const d = dashboard(t, '');
    const evento = d.voci[0].tocca();
    assert.equal(evento.impedito, true);
    assert.deepEqual(d.registro.pushState, [], 'Indietro non deve riportare alla stessa Panoramica');
    assert.deepEqual(d.registro.replaceState, ['#panoramica'], 'l\'indirizzo dice comunque la sezione mostrata');
    assert.deepEqual(d.visibili(), ['panoramica']);
});

test('con un frammento sconosciuto la sezione predefinita è già mostrata: il tocco corregge l\'indirizzo senza nuove voci', t => {
    const d = dashboard(t, '#sconosciuta');
    d.voci[0].tocca();
    assert.deepEqual(d.registro.pushState, []);
    assert.deepEqual(d.registro.replaceState, ['#panoramica']);
    d.voci[1].tocca();
    assert.deepEqual(d.registro.pushState, ['#richieste']);
});
test('ogni sezione ritrova lo scorrimento a cui era stata lasciata', t => {
    const d = dashboard(t);
    d.finestra.scrollY = 640;
    d.voci[1].tocca();
    assert.deepEqual(d.registro.scrollTo, [], 'Richieste non era mai stata aperta: si parte da dove si è');
    d.finestra.scrollY = 90;
    d.voci[0].tocca();
    assert.deepEqual(d.registro.scrollTo, [[0, 640]]);
    d.voci[1].tocca();
    assert.deepEqual(d.registro.scrollTo, [[0, 640], [0, 90]]);
});

test('anche Indietro ritrova lo scorrimento della sezione a cui si torna', t => {
    const d = dashboard(t);
    d.finestra.scrollY = 300;
    d.voci[1].tocca();
    d.indietro('');
    assert.deepEqual(d.registro.scrollTo, [[0, 300]]);
});

test('un altro tocco sulla sezione aperta e già scorsa riporta in cima scivolando', t => {
    const d = dashboard(t, '#richieste');
    d.pannelli.richieste.cima = -400;
    d.voci[1].tocca();
    assert.deepEqual(d.registro.scrollTo, [{ top: 0, behavior: 'smooth' }]);
});

test('con meno movimento richiesto, il ritorno in cima salta senza scivolare', t => {
    sostituisciGlobali(t, { matchMedia: () => ({ matches: true }) });
    const d = dashboard(t, '#richieste');
    d.pannelli.richieste.cima = -400;
    d.voci[1].tocca();
    assert.deepEqual(d.registro.scrollTo, [{ top: 0, behavior: 'auto' }]);
});

test('il pannello che arriva entra dal lato della voce scelta, ma non all\u2019apertura della pagina', t => {
    const d = dashboard(t);
    assert.equal(d.pannelli.panoramica.classi.size, 0, 'la prima sezione compare senza passaggio');
    d.voci[1].tocca();
    assert.ok(d.pannelli.richieste.classi.has('sezione-entra'));
    assert.equal(d.pannelli.richieste.dataset.verso, 'avanti');
    d.voci[0].tocca();
    assert.ok(d.pannelli.panoramica.classi.has('sezione-entra'));
    assert.equal(d.pannelli.panoramica.dataset.verso, 'indietro');
});

test('con il ripristino del browser, Indietro e Avanti ricordano lo scorrimento della sezione uscente, non quello già rimesso', t => {
    const d = dashboard(t);
    d.finestra.scrollY = 850;
    d.voci[1].tocca();
    d.finestra.scrollY = 1320;
    d.cronologia('', 850);
    assert.deepEqual(d.visibili(), ['panoramica']);
    assert.deepEqual(d.registro.scrollTo.at(-1), [0, 850]);
    d.voci[1].tocca();
    assert.deepEqual(d.registro.scrollTo.at(-1), [0, 1320], 'Richieste era rimasta a 1320');

    d.finestra.scrollY = 1320;
    d.cronologia('', 850);
    d.finestra.scrollY = 600;
    d.cronologia('#richieste', 1320);
    assert.deepEqual(d.visibili(), ['richieste']);
    assert.deepEqual(d.registro.scrollTo.at(-1), [0, 1320], 'Avanti ritrova Richieste');
    d.voci[0].tocca();
    assert.deepEqual(d.registro.scrollTo.at(-1), [0, 600], 'e Panoramica quella lasciata prima di Avanti');
});

test('tornando con Indietro a una sezione lasciata in cima, la pagina torna in cima', t => {
    const d = dashboard(t);
    d.finestra.scrollY = 0;
    d.voci[1].tocca();
    d.finestra.scrollY = 900;
    d.cronologia('', 900);
    assert.deepEqual(d.registro.scrollTo.at(-1), [0, 0]);
});
