/*
 * Nell'app per iPhone la barra delle sezioni resta sopra la barretta per tornare alla Home anche quando WebKit non
 * la dichiara al CSS: margine-app.js la deduce dalla zona in alto e la scrive in --app-margine-basso. Il browser è
 * simulato con vm.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import vm from 'node:vm';

const RADICE = fileURLToPath(new URL('../../main/resources/', import.meta.url));
const CODICE = fs.readFileSync(path.join(RADICE, 'static/js/margine-app.js'), 'utf8');

const APP_IPHONE = 'Mozilla/5.0 (iPhone; CPU iPhone OS 26_1 like Mac OS X) AppleWebKit/605.1.15 PICUS-App/1.0.3 (iOS)';
const APP_ANDROID = 'Mozilla/5.0 (Linux; Android 15) Chrome/140 Mobile Safari/537.36 PICUS-App/1.0.3 (Android)';
const SAFARI = 'Mozilla/5.0 (iPhone; CPU iPhone OS 26_1 like Mac OS X) AppleWebKit/605.1.15 Version/26.1 Safari/604.1';

/** Esegue lo script in una finestra finta: schermo, altezza della pagina e orientamento si cambiano dopo. */
function finestra({ agente = APP_IPHONE, schermo = [393, 852], altezza = 793, verticale = true } = {}) {
    const valori = new Map();
    const ascolta = {};
    const stato = { schermo, altezza, verticale };
    const contesto = {
        navigator: { userAgent: agente },
        get screen() { return { width: stato.schermo[0], height: stato.schermo[1] }; },
        get innerHeight() { return stato.altezza; },
        matchMedia: query => ({ matches: query === '(orientation: portrait)' && stato.verticale }),
        document: { documentElement: { style: { setProperty: (nome, valore) => valori.set(nome, valore) } } },
        addEventListener: (nome, fn) => { ascolta[nome] = fn; }
    };
    vm.runInNewContext(CODICE, contesto);
    return {
        margine: () => valori.get('--app-margine-basso'),
        ruota(altro) {
            Object.assign(stato, altro);
            ascolta.resize?.();
        }
    };
}

test('in verticale, sotto la Dynamic Island o la tacca, lascia libera la barretta in basso', () => {
    assert.equal(finestra().margine(), '34px', 'iPhone 15: 59 px in alto');
    assert.equal(finestra({ schermo: [390, 844], altezza: 797 }).margine(), '34px', 'iPhone 13: 47 px in alto');
});

test('se WebKit toglie già la zona in basso, o l’iPhone ha il tasto Home, non aggiunge margine', () => {
    assert.equal(finestra({ altezza: 759 }).margine(), '0px', 'mancano 93 px: in basso ci pensa WebKit');
    assert.equal(finestra({ schermo: [375, 667], altezza: 647 }).margine(), '0px', 'iPhone SE: 20 px in alto');
});

test('girando il telefono il margine si ricalcola', () => {
    const pagina = finestra();
    pagina.ruota({ verticale: false, altezza: 372 });
    assert.equal(pagina.margine(), '0px', 'in orizzontale la barra non c’è');
    pagina.ruota({ verticale: true, altezza: 793 });
    assert.equal(pagina.margine(), '34px');
});

test('nel browser e nell’app per Android non fa nulla', () => {
    for (const agente of [SAFARI, APP_ANDROID]) {
        const pagina = finestra({ agente });
        assert.equal(pagina.margine(), undefined, agente);
    }
});
