import assert from 'node:assert/strict';
import { EventEmitter } from 'node:events';
import { readFileSync } from 'node:fs';
import test from 'node:test';
import { runInNewContext } from 'node:vm';

// #535 · Il processo principale installa before-quit prima di creare una finestra.
// Lo stub controlla l'esito di flushStore senza avviare Electron né scrivere cookie reali.
function avviaDesktop(t) {
    const scrittura = Promise.withResolvers();
    const uscita = Promise.withResolvers();
    const flushStore = t.mock.fn(() => scrittura.promise);
    const app = Object.assign(new EventEmitter(), {
        requestSingleInstanceLock: () => true,
        setAppUserModelId: t.mock.fn(),
        setAboutPanelOptions: t.mock.fn(),
        getVersion: () => '1.0.0',
        whenReady: () => new Promise(() => {}),
        quit: t.mock.fn(uscita.resolve)
    });
    const moduli = {
        electron: { app, session: { defaultSession: { cookies: { flushStore } } } },
        './configurazione': { leggiConfigurazione: () => ({ indirizzo: 'https://picus.test/' }) }
    };
    const file = new URL('../src/main.js', import.meta.url);
    runInNewContext(readFileSync(file, 'utf8'), { require: nome => moduli[nome] ?? {} }, { filename: file.href });
    const chiudi = () => {
        const preventDefault = t.mock.fn();
        app.emit('before-quit', { preventDefault });
        return preventDefault.mock.callCount() > 0;
    };
    return { chiudi, scrittura, flushStore, quit: app.quit, uscita: uscita.promise };
}

test('#535 · il desktop attende il salvataggio dei cookie e poi lascia terminare l’app', async t => {
    const app = avviaDesktop(t);

    assert.equal(app.chiudi(), true, 'uscita sospesa durante il salvataggio');
    assert.equal(app.quit.mock.callCount(), 0, 'nessuna uscita anticipata');
    app.scrittura.resolve();
    await app.uscita;

    assert.equal(app.chiudi(), false, 'la seconda chiamata di Electron conclude l’uscita');
    assert.equal(app.flushStore.mock.callCount(), 1, 'nessun secondo salvataggio');
});

test('#535 · un errore del salvataggio dei cookie lascia chiudere l’app', async t => {
    const app = avviaDesktop(t);
    app.chiudi();

    app.scrittura.reject(new Error('Disco non disponibile'));
    await app.uscita;

    assert.equal(app.quit.mock.callCount(), 1, 'l’app riprende la chiusura dopo l’errore');
    assert.equal(app.chiudi(), false, 'nessun ciclo di chiusure');
});
