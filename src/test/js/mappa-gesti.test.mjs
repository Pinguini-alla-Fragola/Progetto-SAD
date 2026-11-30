import test from 'node:test';
import assert from 'node:assert/strict';

import { collegaGestiMappa } from '../../main/resources/static/js/mappa-gesti.js';

/** Bersaglio minimo per gli eventi: registra gli ascoltatori e li richiama con l'evento indicato. */
function bersaglio() {
    const ascoltatori = new Map();
    return {
        catturati: [],
        classList: { add() {}, remove() {} },
        getBoundingClientRect: () => ({ left: 0, top: 0, width: 800, height: 600 }),
        setPointerCapture(id) { this.catturati.push(id); },
        addEventListener(tipo, funzione) {
            if (!ascoltatori.has(tipo)) ascoltatori.set(tipo, []);
            ascoltatori.get(tipo).push(funzione);
        },
        emetti(tipo, evento) {
            for (const funzione of ascoltatori.get(tipo) || []) funzione({ preventDefault() {}, ...evento });
        }
    };
}

function mappaDiProva() {
    const svg = bersaglio();
    let vista = { x: 0, y: 0, width: 800, height: 600 };
    const viste = [];
    let ignora = false;
    collegaGestiMappa(svg, {
        signal: new AbortController().signal,
        vista: () => vista,
        applicaViewBox: vb => { vista = vb; viste.push(vb); },
        scalaViewBox: () => {},
        fermaMovimento: () => {},
        impostaIgnoraClick: valore => { ignora = valore; }
    });
    return { svg, viste, vistaCorrente: () => vista, ignoraClick: () => ignora };
}

const tocco = (clientX, clientY, extra = {}) => ({ pointerId: 7, pointerType: 'touch', button: 0, clientX, clientY, ...extra });

test('un dito che parte da un comune sposta la mappa anche quando il comune perde la cattura', () => {
    const { svg, viste, vistaCorrente, ignoraClick } = mappaDiProva();
    const comune = { nome: 'comune' };

    svg.emetti('pointerdown', tocco(400, 300, { target: comune }));
    svg.emetti('pointermove', tocco(420, 300, { target: comune }));
    assert.deepEqual(svg.catturati, [7], 'la mappa prende la cattura del dito');
    // Il browser toglie la cattura implicita al comune toccato: l'evento risale alla mappa.
    svg.emetti('lostpointercapture', tocco(420, 300, { target: comune }));
    svg.emetti('pointermove', tocco(500, 340, { target: svg }));

    assert.equal(viste.length, 2, 'entrambi i movimenti spostano la vista');
    assert.equal(vistaCorrente().x, -100);
    assert.equal(vistaCorrente().y, -40);

    svg.emetti('pointerup', tocco(500, 340, { target: svg }));
    assert.equal(ignoraClick(), true, 'il tocco finale di un trascinamento non seleziona il comune');
});

test('un tocco fermo non sposta la mappa e resta un click', () => {
    const { svg, viste, ignoraClick } = mappaDiProva();

    svg.emetti('pointerdown', tocco(400, 300, { target: svg }));
    svg.emetti('pointermove', tocco(404, 303, { target: svg }));
    svg.emetti('pointerup', tocco(404, 303, { target: svg }));

    assert.equal(viste.length, 0);
    assert.equal(ignoraClick(), false);
});

test('la perdita della cattura da parte della mappa chiude il gesto', () => {
    const { svg, viste } = mappaDiProva();

    svg.emetti('pointerdown', tocco(400, 300, { target: svg }));
    svg.emetti('pointermove', tocco(430, 300, { target: svg }));
    svg.emetti('lostpointercapture', tocco(430, 300, { target: svg }));
    svg.emetti('pointermove', tocco(480, 300, { target: svg }));

    assert.equal(viste.length, 1, 'dopo la fine del gesto i movimenti non spostano più la vista');
});
