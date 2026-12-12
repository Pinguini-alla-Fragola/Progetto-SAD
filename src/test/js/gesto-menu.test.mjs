/** Scorrimento dal bordo sinistro: apre il menu solo nelle app per telefono e solo con un gesto orizzontale dal bordo. */
import test from 'node:test';
import assert from 'node:assert/strict';
import {
    chiudiPassandoAllaBarra, collegaGestoMenu, sezioniInBasso
} from '../../main/resources/static/js/gesto-menu.js';
import { SCHERMO_TELEFONO } from '../../main/resources/static/js/barra-schede.js';

const IPHONE = 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 PICUS-App/1.0.2 (iOS)';
const ANDROID = 'Mozilla/5.0 (Linux; Android 15) Chrome/140 Mobile Safari/537.36 PICUS-App/1.0.2 (Android)';
const SAFARI = 'Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 Version/18.0 Safari/604.1';
const DESKTOP = 'Mozilla/5.0 (Macintosh) AppleWebKit/537.36 Chrome/140 Safari/537.36 PICUS-App/1.0.2 (macOS)';

function pagina({ dialogAperto = false } = {}) {
    const ascoltatori = {};
    return {
        ascoltatori,
        addEventListener(tipo, fn, opzioni) {
            assert.equal(opzioni?.passive, true, `${tipo} deve essere passivo: non blocca lo scorrimento`);
            (ascoltatori[tipo] ??= []).push(fn);
        },
        querySelector: selettore => (selettore === 'dialog[open]' && dialogAperto ? {} : null),
        invia(tipo, evento) { for (const fn of ascoltatori[tipo] ?? []) fn(evento); }
    };
}

function elemento({ classi = [], scrollLeft = 0, genitore = null } = {}) {
    return {
        scrollLeft,
        parentElement: genitore,
        closest(selettore) {
            const cercate = selettore.split(',').map(parte => parte.trim().slice(1));
            for (let nodo = this; nodo; nodo = nodo.parentElement) {
                if (cercate.some(classe => nodo.classi?.includes(classe))) return nodo;
            }
            return null;
        },
        classi
    };
}

/** Un dito (o due) da `da` ad `a` in quattro passi, poi lo solleva o il sistema annulla il tocco. */
function scorri(radice, { da = [5, 300], a = [120, 310], target = elemento(), fine = 'touchend', dita = 1 } = {}) {
    const altro = { clientX: 200, clientY: 200 };
    const tocchi = (x, y) => [{ clientX: x, clientY: y }, ...(dita > 1 ? [altro] : [])];
    radice.invia('touchstart', { touches: tocchi(...da), target });
    const passi = 4;
    for (let i = 1; i <= passi; i++) {
        const x = da[0] + (a[0] - da[0]) * i / passi;
        const y = da[1] + (a[1] - da[1]) * i / passi;
        radice.invia('touchmove', { touches: tocchi(x, y), target });
    }
    radice.invia(fine, { touches: [], changedTouches: [{ clientX: a[0], clientY: a[1] }], target });
}

function collega(agente, opzioni) {
    const radice = pagina(opzioni);
    const conteggio = { aperture: 0 };
    const barraInBasso = opzioni?.barraInBasso ?? (() => false);
    collegaGestoMenu(() => { conteggio.aperture++; }, { radice, agente, barraInBasso });
    return { radice, conteggio };
}

test('nelle app per iPhone e Android lo scorrimento dal bordo apre il menu, una volta sola', () => {
    for (const agente of [IPHONE, ANDROID]) {
        const { radice, conteggio } = collega(agente);
        scorri(radice);
        assert.equal(conteggio.aperture, 1, agente);
    }
});

test('nel browser e nelle app per computer il gesto non è collegato', () => {
    for (const agente of [SAFARI, DESKTOP]) {
        const { radice, conteggio } = collega(agente);
        assert.deepEqual(radice.ascoltatori, {});
        assert.equal(conteggio.aperture, 0);
    }
});

test('un tocco che parte lontano dal bordo non apre il menu', () => {
    const { radice, conteggio } = collega(IPHONE);
    scorri(radice, { da: [40, 300], a: [200, 300] });
    assert.equal(conteggio.aperture, 0);
});

test('uno spostamento corto o in verticale non apre il menu', () => {
    const { radice, conteggio } = collega(IPHONE);
    scorri(radice, { a: [50, 300] });
    scorri(radice, { a: [60, 420] });
    scorri(radice, { a: [80, 200] });
    assert.equal(conteggio.aperture, 0);
});

test('se il sistema prende il gesto la pagina riceve touchcancel e il menu resta chiuso', () => {
    const { radice, conteggio } = collega(IPHONE);
    radice.invia('touchstart', { touches: [{ clientX: 5, clientY: 300 }], target: elemento() });
    radice.invia('touchmove', { touches: [{ clientX: 20, clientY: 300 }], target: elemento() });
    radice.invia('touchcancel', { touches: [], changedTouches: [] });
    radice.invia('touchmove', { touches: [{ clientX: 120, clientY: 300 }], target: elemento() });
    assert.equal(conteggio.aperture, 0);
});

test('con due dita, una finestra aperta, la mappa o un elenco scorso il menu resta chiuso', () => {
    let { radice, conteggio } = collega(IPHONE);
    scorri(radice, { dita: 2 });
    assert.equal(conteggio.aperture, 0, 'due dita');

    ({ radice, conteggio } = collega(IPHONE, { dialogAperto: true }));
    scorri(radice);
    assert.equal(conteggio.aperture, 0, 'finestra di dialogo aperta');

    ({ radice, conteggio } = collega(IPHONE));
    const mappa = elemento({ classi: ['mappa-svg'] });
    scorri(radice, { target: elemento({ genitore: mappa }) });
    assert.equal(conteggio.aperture, 0, 'mappa');

    const elenco = elemento({ scrollLeft: 30 });
    scorri(radice, { target: elemento({ genitore: elenco }) });
    assert.equal(conteggio.aperture, 0, 'elenco scorso in orizzontale');

    scorri(radice, { target: elemento({ genitore: elemento({ classi: ['pannello-testa'] }) }) });
    assert.equal(conteggio.aperture, 0, 'testa del pannello laterale');

    scorri(radice);
    assert.equal(conteggio.aperture, 1, 'subito dopo, dal bordo libero, si apre');
});

test('sul telefono in verticale le sezioni sono nella barra in basso: il gesto non apre niente', () => {
    let barra = true;
    const { radice, conteggio } = collega(IPHONE, { barraInBasso: () => barra });
    scorri(radice);
    assert.equal(conteggio.aperture, 0);
    // Ruotando il telefono la barra lascia il posto al menu laterale: la larghezza si rilegge a ogni tocco.
    barra = false;
    scorri(radice);
    assert.equal(conteggio.aperture, 1);
});

test('le sezioni sono in basso solo se il server ha messo la barra e lo schermo è quello del telefono', t => {
    let stretto = true;
    const prima = Object.getOwnPropertyDescriptor(globalThis, 'matchMedia');
    globalThis.matchMedia = query => ({ matches: query === SCHERMO_TELEFONO && stretto });
    t.after(() => {
        if (prima) Object.defineProperty(globalThis, 'matchMedia', prima);
        else delete globalThis.matchMedia;
    });
    const conBarra = { querySelector: selettore => (selettore === '.barra-schede' ? {} : null) };
    const senzaBarra = { querySelector: () => null };

    assert.equal(sezioniInBasso(conBarra), true, 'app sul telefono in verticale');
    assert.equal(sezioniInBasso(senzaBarra), false, 'browser del telefono: resta il menu laterale');
    stretto = false;
    assert.equal(sezioniInBasso(conBarra), false, 'schermo largo, come l’iPad o il telefono in orizzontale');
});

test('passando alla barra in basso il menu laterale aperto si chiude e non blocca lo scorrimento', t => {
    const schermo = {
        matches: false,
        ascoltatori: [],
        addEventListener(tipo, fn) { if (tipo === 'change') this.ascoltatori.push(fn); }
    };
    const prima = Object.getOwnPropertyDescriptor(globalThis, 'matchMedia');
    globalThis.matchMedia = query => (query === SCHERMO_TELEFONO ? schermo : { matches: false });
    t.after(() => {
        if (prima) Object.defineProperty(globalThis, 'matchMedia', prima);
        else delete globalThis.matchMedia;
    });
    const ruota = stretto => {
        schermo.matches = stretto;
        for (const fn of schermo.ascoltatori) fn();
    };
    let chiusure = 0;
    chiudiPassandoAllaBarra(() => { chiusure++; }, { querySelector: () => ({}) });
    let chiusureBrowser = 0;
    chiudiPassandoAllaBarra(() => { chiusureBrowser++; }, { querySelector: () => null });

    ruota(true);
    assert.equal(chiusure, 1, 'da 844 a 390 px nell’app: la barra prende il posto del menu');
    ruota(false);
    assert.equal(chiusure, 1, 'tornando largo il menu resta come l’ha lasciato chi lo usa');
    assert.equal(chiusureBrowser, 0, 'nel browser del telefono il menu laterale resta l’unica navigazione');
});
