/*
 * Pagina aperta prima di un rilascio: un modulo della sua versione che non si carica la fa ricaricare, al più una
 * volta al minuto. Ogni pagina con moduli carica la guardia prima dei suoi moduli. Il browser è simulato con vm.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import vm from 'node:vm';

const RADICE = fileURLToPath(new URL('../../main/resources/', import.meta.url));
const CODICE = fs.readFileSync(path.join(RADICE, 'static/js/ricarica-versione.js'), 'utf8');

class ScriptFinto {
    constructor(type) {
        this.type = type;
    }
}

/** Esegue la guardia in una finestra finta e restituisce come generare errori e quante ricariche ha chiesto. */
function finestra({ adesso = () => 1_000_000, memoria = new Map(), memoriaRotta = false } = {}) {
    const ascolta = {};
    const stato = { ricariche: 0 };
    const sessionStorage = {
        getItem: chiave => { if (memoriaRotta) throw new Error('negato'); return memoria.get(chiave) ?? null; },
        setItem: (chiave, valore) => { if (memoriaRotta) throw new Error('negato'); memoria.set(chiave, valore); }
    };
    const contesto = {
        HTMLScriptElement: ScriptFinto,
        sessionStorage,
        Date: { now: adesso },
        Number,
        String,
        TypeError,
        location: { reload: () => { stato.ricariche += 1; } },
        addEventListener: (nome, fn, cattura) => {
            if (nome === 'error') assert.equal(cattura, true, 'gli errori dei caricamenti non risalgono: serve la cattura');
            ascolta[nome] = fn;
        }
    };
    vm.runInNewContext(CODICE, contesto);
    stato.errore = target => ascolta.error({ target });
    stato.rifiuto = reason => ascolta.unhandledrejection({ reason });
    stato.gestito = detail => ascolta['picus:errore-gestito']({ detail });
    return stato;
}

test('un modulo che non si carica fa ricaricare la pagina, una volta al minuto', () => {
    let ora = 1_000_000;
    const memoria = new Map();
    const pagina = finestra({ adesso: () => ora, memoria });
    pagina.errore(new ScriptFinto('module'));
    assert.equal(pagina.ricariche, 1);

    const dopo = finestra({ adesso: () => ora + 30_000, memoria });
    dopo.errore(new ScriptFinto('module'));
    assert.equal(dopo.ricariche, 0, 'la pagina ricaricata che fallisce ancora non riparte subito');

    ora += 61_000;
    const piuTardi = finestra({ adesso: () => ora, memoria });
    piuTardi.errore(new ScriptFinto('module'));
    assert.equal(piuTardi.ricariche, 1);
});

test('un import() senza gestione dell’errore che non trova il modulo ricarica; gli altri rifiuti no', () => {
    const pagina = finestra();
    pagina.rifiuto(new Error('Failed to fetch dynamically imported module: /js/0000000000/x.js'));
    pagina.rifiuto(new TypeError('NetworkError when attempting to fetch resource.'));
    pagina.rifiuto(undefined);
    assert.equal(pagina.ricariche, 0);
    pagina.rifiuto(new TypeError('Failed to fetch dynamically imported module: /js/0000000000/x.js'));
    assert.equal(pagina.ricariche, 1);
    for (const testo of ['error loading dynamically imported module', 'Importing a module script failed.']) {
        const altra = finestra();
        altra.rifiuto(new TypeError(testo));
        assert.equal(altra.ricariche, 1, testo);
    }
});

test('un import() il cui errore è gestito e annunciato ricarica se non trova il modulo; gli altri errori gestiti no', () => {
    const pagina = finestra();
    pagina.gestito(new Error('contenuto assente'));
    pagina.gestito(new TypeError('Failed to fetch'));
    pagina.gestito(undefined);
    assert.equal(pagina.ricariche, 0, 'gli errori effettivi di inizializzazione restano segnalati, senza ricaricare');
    pagina.gestito(new TypeError('Failed to fetch dynamically imported module: /js/0000000000/archivio-esiti.js'));
    assert.equal(pagina.ricariche, 1);
});

test('gli altri errori non ricaricano, e senza memoria della scheda nemmeno i moduli', () => {
    const pagina = finestra();
    pagina.errore(new ScriptFinto(''));
    pagina.errore({ tagName: 'IMG' });
    pagina.errore(null);
    assert.equal(pagina.ricariche, 0);

    const senzaMemoria = finestra({ memoriaRotta: true });
    senzaMemoria.errore(new ScriptFinto('module'));
    assert.equal(senzaMemoria.ricariche, 0, 'senza un limite non si rischia di ricaricare all’infinito');
});

test('ogni pagina con moduli carica la guardia prima del primo modulo', () => {
    const cartella = path.join(RADICE, 'templates');
    const pagine = fs.readdirSync(cartella, { recursive: true }).filter(nome => nome.endsWith('.html')
        && !nome.startsWith('fragments'));
    let controllate = 0;
    for (const nome of pagine) {
        const html = fs.readFileSync(path.join(cartella, nome), 'utf8');
        const modulo = html.search(/<script[^>]*type="module"/);
        if (modulo < 0) continue;
        controllate += 1;
        const guardia = html.indexOf('@{/js/ricarica-versione.js}');
        assert.ok(guardia >= 0 && guardia < modulo, nome + ': la guardia deve precedere i moduli');
    }
    assert.ok(controllate >= 13, 'pagine controllate: ' + controllate);
});
