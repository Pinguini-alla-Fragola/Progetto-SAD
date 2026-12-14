import test from 'node:test';
import assert from 'node:assert/strict';
import { collegaSchermoIntero } from '../../main/resources/static/js/mappa-schermo-intero.js';
import { prossimoGiro } from './supporto/ambiente.mjs';

const SAFARI_MAC = 'Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 Version/26.1 Safari/605.1.15';
const APP_IPHONE = 'Mozilla/5.0 (iPhone; CPU iPhone OS 26_1 like Mac OS X) AppleWebKit/605.1.15 PICUS-App/1.0.3 (iOS)';

function preparaMappa({ nativo = true, negato = false, agente = SAFARI_MAC } = {}) {
    const documento = new EventTarget();
    const sezione = { ownerDocument: documento, selezione: 'napoli', viewBox: '10 20 300 170' };
    const testo = { textContent: 'Schermo intero' };
    const pulsante = Object.assign(new EventTarget(), {
        hidden: true,
        querySelector: () => testo,
        setAttribute(nome, valore) { this[nome] = valore; },
        focus() {
            if (sezione.parentNode !== dialogo || dialogo.open) documento.activeElement = this;
        }
    });
    const contenitore = {
        insertBefore(nodo, riferimento) {
            assert.equal(riferimento, dialogo);
            nodo.parentNode = this;
        }
    };
    const dialogo = Object.assign(new EventTarget(), {
        parentNode: contenitore,
        append(nodo) { nodo.parentNode = this; },
        showModal() { this.open = true; },
        close() {
            this.open = false;
            documento.activeElement = null;
            queueMicrotask(() => this.dispatchEvent(new Event('close')));
        }
    });
    sezione.parentNode = contenitore;
    sezione.richiesteSchermoIntero = 0;
    documento.fullscreenEnabled = nativo;
    if (nativo) {
        sezione.requestFullscreen = async () => {
            sezione.richiesteSchermoIntero++;
            if (negato) throw new Error('Disponibile solo nel riquadro');
            documento.fullscreenElement = sezione;
            documento.dispatchEvent(new Event('fullscreenchange'));
        };
        documento.exitFullscreen = async () => {
            documento.fullscreenElement = null;
            documento.dispatchEvent(new Event('fullscreenchange'));
        };
    }
    collegaSchermoIntero(sezione, pulsante, dialogo, undefined, { agente });
    return { documento, sezione, pulsante, dialogo, contenitore, testo };
}

async function clicca(pulsante) {
    pulsante.dispatchEvent(new Event('click'));
    await prossimoGiro();
}

test('entra nello schermo intero nativo e sincronizza il pulsante anche uscendo con Esc', async () => {
    const { documento, sezione, pulsante, dialogo, testo } = preparaMappa();

    assert.equal(pulsante.hidden, false, 'il pulsante compare dove lo schermo intero è possibile');
    await clicca(pulsante);
    assert.equal(documento.fullscreenElement, sezione);
    assert.equal(testo.textContent, 'Esci da schermo intero');
    assert.equal(dialogo.open, undefined, 'con il fullscreen nativo la finestra non si apre');

    await documento.exitFullscreen();
    assert.equal(testo.textContent, 'Schermo intero', 'Esc riporta il testo del pulsante');
    assert.equal(documento.activeElement, pulsante, 'il fuoco torna al pulsante');
    assert.equal(sezione.selezione, 'napoli', 'la selezione resta');
    assert.equal(sezione.viewBox, '10 20 300 170', 'la vista resta');
});

test('in assenza del fullscreen nativo apre la stessa mappa nella finestra e torna al punto di partenza', async () => {
    const { documento, sezione, pulsante, dialogo, contenitore, testo } = preparaMappa({ nativo: false });

    await clicca(pulsante);
    assert.equal(dialogo.open, true, 'la finestra si apre');
    assert.equal(sezione.parentNode, dialogo, 'la stessa mappa si sposta nella finestra');
    assert.equal(testo.textContent, 'Esci da schermo intero');
    await clicca(pulsante);

    assert.equal(dialogo.open, false, 'la finestra si chiude');
    assert.equal(sezione.parentNode, contenitore, 'la mappa torna al suo posto');
    assert.equal(documento.activeElement, pulsante, 'il fuoco torna al pulsante');
    assert.equal(sezione.selezione, 'napoli', 'la selezione resta');
    assert.equal(sezione.viewBox, '10 20 300 170', 'la vista resta');
});

test('quando il browser nega il fullscreen si può usare la vista espansa e chiuderla con Esc', async () => {
    const { documento, sezione, pulsante, dialogo, contenitore } = preparaMappa({ negato: true });

    await clicca(pulsante);
    assert.equal(dialogo.open, true, 'al rifiuto del browser si apre la vista espansa');
    dialogo.close();
    await prossimoGiro();
    assert.equal(sezione.parentNode, contenitore, 'Esc riporta la mappa al suo posto');
    assert.equal(documento.activeElement, pulsante, 'il fuoco torna al pulsante');
});

test('nell’app per iPhone usa sempre la vista espansa: lo schermo intero di WebKit chiude l’app', async () => {
    const { documento, sezione, pulsante, dialogo, contenitore } = preparaMappa({ agente: APP_IPHONE });

    assert.equal(pulsante.hidden, false, 'il pulsante resta, anche se WebKit dichiara lo schermo intero');
    await clicca(pulsante);
    assert.equal(sezione.richiesteSchermoIntero, 0, 'lo schermo intero nativo non si chiede mai');
    assert.equal(documento.fullscreenElement, undefined);
    assert.equal(dialogo.open, true, 'si apre la vista espansa');
    assert.equal(sezione.parentNode, dialogo);

    await clicca(pulsante);
    assert.equal(dialogo.open, false);
    assert.equal(sezione.parentNode, contenitore, 'la mappa torna al suo posto');
    assert.equal(documento.activeElement, pulsante, 'il fuoco torna al pulsante');
});
