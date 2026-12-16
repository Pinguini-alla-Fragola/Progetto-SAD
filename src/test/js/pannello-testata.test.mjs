/**
 * Pannello della testata (menu dell'account, #378 criterio 1): all'apertura si aggancia sotto il cerchio che lo apre,
 * su telefono, tablet e computer; mentre è aperto segue scorrimento e ridimensionamento della finestra, una volta per
 * fotogramma; si chiude quando si sceglie un collegamento.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { collegaPannelloTestata } from '../../main/resources/static/js/pannello-testata.js';

/** Finestra con ascoltatori e fotogrammi che il test esegue quando vuole. */
function finestraFinta(larghezza) {
    const ascoltatori = {};
    const fotogrammi = [];
    return {
        innerWidth: larghezza,
        ascoltatori,
        fotogrammi,
        addEventListener: (tipo, fn) => { (ascoltatori[tipo] ??= new Set()).add(fn); },
        removeEventListener: (tipo, fn) => { ascoltatori[tipo]?.delete(fn); },
        requestAnimationFrame: fn => { fotogrammi.push(fn); return fotogrammi.length; },
        eseguiFotogrammi() { fotogrammi.splice(0).forEach(fn => fn()); },
        avvisa(tipo) { for (const fn of ascoltatori[tipo]) fn(); }
    };
}

/** Il pannello del menu con il cerchio che lo apre, nella posizione data. */
function pannelloAgganciato(riquadro) {
    const pulsante = new NodoFinto('button');
    pulsante.getBoundingClientRect = () => riquadro;
    const pannello = new NodoFinto('div', { id: 'menu-account' });
    pannello.ownerDocument = {
        querySelector: selettore => (selettore === '[popovertarget="menu-account"]' ? pulsante : null)
    };
    const stile = new Map();
    pannello.style = { setProperty: (nome, valore) => stile.set(nome, valore) };
    let chiusure = 0;
    pannello.hidePopover = () => { chiusure += 1; };
    return { pannello, pulsante, stile, chiusure: () => chiusure };
}

const apri = pannello => pannello.dispatchEvent({ type: 'beforetoggle', newState: 'open' });

for (const [dispositivo, larghezza, riquadro] of [
    ['telefono', 390, { bottom: 56.4, right: 382 }],
    ['tablet', 768, { bottom: 64, right: 752.6 }],
    ['computer', 1440, { bottom: 72, right: 1416 }]
]) {
    test(`su ${dispositivo} all’apertura si aggancia sotto il cerchio, allineato al bordo destro`, () => {
        const { pannello, stile } = pannelloAgganciato(riquadro);
        collegaPannelloTestata(pannello, finestraFinta(larghezza));

        apri(pannello);

        assert.equal(stile.get('--pannello-sopra'), `${Math.round(riquadro.bottom)}px`);
        assert.equal(stile.get('--pannello-destra'), `${Math.round(larghezza - riquadro.right)}px`);
    });
}

test('mentre è aperto segue scorrimento e ridimensionamento, una volta per fotogramma', () => {
    const finestra = finestraFinta(800);
    const { pannello, pulsante, stile } = pannelloAgganciato({ bottom: 60, right: 780 });
    collegaPannelloTestata(pannello, finestra);
    apri(pannello);

    pulsante.getBoundingClientRect = () => ({ bottom: 40, right: 500 });
    finestra.innerWidth = 520;
    finestra.avvisa('scroll');
    finestra.avvisa('resize');
    finestra.avvisa('scroll');

    assert.equal(finestra.fotogrammi.length, 1, 'più eventi nello stesso fotogramma: un solo ricalcolo');
    finestra.eseguiFotogrammi();
    assert.equal(stile.get('--pannello-sopra'), '40px');
    assert.equal(stile.get('--pannello-destra'), '20px');
});

test('chiuso smette di ascoltare la finestra', () => {
    const finestra = finestraFinta(800);
    const { pannello } = pannelloAgganciato({ bottom: 60, right: 780 });
    collegaPannelloTestata(pannello, finestra);

    apri(pannello);
    assert.equal(finestra.ascoltatori.scroll.size, 1);
    assert.equal(finestra.ascoltatori.resize.size, 1);
    pannello.dispatchEvent({ type: 'beforetoggle', newState: 'closed' });
    assert.equal(finestra.ascoltatori.scroll.size, 0);
    assert.equal(finestra.ascoltatori.resize.size, 0);
});

test('scegliere un collegamento lo chiude, un clic su tema, aspetto o testo no', () => {
    const { pannello, chiusure } = pannelloAgganciato({ bottom: 60, right: 780 });
    collegaPannelloTestata(pannello, finestraFinta(800));

    pannello.dispatchEvent({ type: 'click', target: { closest: selettore => (selettore === 'a[href]' ? {} : null) } });
    assert.equal(chiusure(), 1);
    pannello.dispatchEvent({ type: 'click', target: { closest: () => null } });
    pannello.dispatchEvent({ type: 'click', target: {} });
    assert.equal(chiusure(), 1);
});

test('il pannello resta sopra la pagina mentre il collegamento trattiene il doppio tocco', () => {
    const { pannello, chiusure } = pannelloAgganciato({ bottom: 60, right: 780 });
    collegaPannelloTestata(pannello, finestraFinta(800));
    const target = { closest: () => ({}) };
    for (let i = 0; i < 2; i++) pannello.dispatchEvent({ type: 'click', target, defaultPrevented: true });
    assert.equal(chiusure(), 0);
});

test('senza il pulsante che lo apre non si collega e non fallisce', () => {
    const pannello = new NodoFinto('div', { id: 'menu-account' });
    pannello.ownerDocument = { querySelector: () => null };

    assert.doesNotThrow(() => collegaPannelloTestata(pannello, finestraFinta(800)));
    assert.equal(pannello.eventi.beforetoggle, undefined);
});
