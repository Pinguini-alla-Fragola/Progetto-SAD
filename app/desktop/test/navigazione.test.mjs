import assert from 'node:assert/strict';
import { EventEmitter } from 'node:events';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import test from 'node:test';
import { runInNewContext } from 'node:vm';

const PICUS = 'https://picus.test/';
const regole = createRequire(import.meta.url)('../src/regole.js');

/** Contenuti di una finestra protetti da main.js, con gli indirizzi aperti nel browser predefinito. */
function contenutiProtetti(t, paginaAperta = PICUS) {
    const openExternal = t.mock.fn();
    const app = Object.assign(new EventEmitter(), {
        requestSingleInstanceLock: () => true, setAppUserModelId() {}, setAboutPanelOptions() {},
        getVersion: () => '1.0.0', whenReady: () => new Promise(() => {})
    });
    const moduli = {
        electron: { app, shell: { openExternal } },
        './configurazione': { leggiConfigurazione: () => ({ indirizzo: PICUS }) },
        './regole': regole
    };
    runInNewContext(readFileSync(new URL('../src/main.js', import.meta.url), 'utf8'), {
        require: nome => moduli[nome] ?? {}, process: { platform: 'win32' }, URL
    });
    const contenuti = Object.assign(new EventEmitter(), { setWindowOpenHandler() {}, getURL: () => paginaAperta });
    app.emit('web-contents-created', {}, contenuti);
    /** Emette l'evento e dice se è stato fermato e che cosa si è aperto fuori. */
    const prova = (nome, url, isMainFrame = true) => {
        const preventDefault = t.mock.fn();
        openExternal.mock.resetCalls();
        contenuti.emit(nome, { url, isMainFrame, preventDefault });
        return { fermato: preventDefault.mock.callCount() > 0, fuori: openExternal.mock.calls.map(c => c.arguments[0]) };
    };
    return prova;
}

for (const evento of ['will-navigate', 'will-redirect']) {
    test(`${evento}: verso un altro sito si apre il browser e la finestra resta su PICUS`, t => {
        const prova = contenutiProtetti(t);
        const ritorno = 'https://assistente.example/ritorno?code=sintetico';
        assert.deepEqual(prova(evento, ritorno), { fermato: true, fuori: [ritorno] });
        assert.deepEqual(prova(evento, 'javascript:alert(1)'), { fermato: true, fuori: [] });
        assert.deepEqual(prova(evento, PICUS + 'login'), { fermato: false, fuori: [] });
    });
}

test('il rimando di un riquadro interno alla pagina non apre il browser', t => {
    assert.deepEqual(contenutiProtetti(t)('will-redirect', 'https://altro.example/', false), { fermato: false, fuori: [] });
});

test('dalla pagina senza rete la navigazione la decide la finestra, ma un rimando esterno resta filtrato', t => {
    const prova = contenutiProtetti(t, 'file:///pagine/non-raggiungibile.html');
    assert.deepEqual(prova('will-navigate', PICUS), { fermato: false, fuori: [] });
    assert.deepEqual(prova('will-redirect', 'https://altro.example/'), { fermato: true, fuori: ['https://altro.example/'] });
});
