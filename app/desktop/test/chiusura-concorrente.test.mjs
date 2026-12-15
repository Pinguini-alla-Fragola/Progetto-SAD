import assert from 'node:assert/strict';
import { EventEmitter } from 'node:events';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import { runInNewContext } from 'node:vm';

/** Electron genera una seconda richiesta quando si chiude l'ultima finestra su Windows. */
for (const errore of [false, true]) {
    test('#719 · due uscite attendono una sola scrittura dei cookie ' + (errore ? 'fallita' : 'riuscita'), async t => {
        const scrittura = Promise.withResolvers();
        const chiusura = Promise.withResolvers();
        const sospensioni = [];
        const flushStore = t.mock.fn(() => scrittura.promise);
        const app = Object.assign(new EventEmitter(), {
            requestSingleInstanceLock: () => true,
            setAppUserModelId: t.mock.fn(),
            setAboutPanelOptions: t.mock.fn(),
            getVersion: () => '1.0.0',
            whenReady: () => new Promise(() => {}),
            quit() {
                const preventDefault = t.mock.fn();
                app.emit('before-quit', { preventDefault });
                const sospesa = preventDefault.mock.callCount() > 0;
                sospensioni.push(sospesa);
                if (!sospesa) chiusura.resolve();
            }
        });
        const moduli = {
            electron: { app, session: { defaultSession: { cookies: { flushStore } } } },
            './configurazione': { leggiConfigurazione: () => ({ indirizzo: 'https://picus.test/' }) }
        };
        runInNewContext(readFileSync(new URL('../src/main.js', import.meta.url), 'utf8'), {
            require: nome => moduli[nome] ?? {}, process: { platform: 'win32' }
        });

        app.quit();
        app.emit('window-all-closed');
        assert.deepEqual(sospensioni, [true, true]);
        assert.equal(flushStore.mock.callCount(), 1);
        if (errore) scrittura.reject(new Error('Disco non disponibile'));
        else scrittura.resolve();
        await chiusura.promise;
        assert.deepEqual(sospensioni, [true, true, false]);
        assert.equal(flushStore.mock.callCount(), 1);
    });
}
