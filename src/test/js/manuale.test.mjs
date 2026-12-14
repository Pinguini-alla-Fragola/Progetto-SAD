import test from 'node:test';
import assert from 'node:assert/strict';
import { sostituisciGlobale } from './supporto/ambiente.mjs';
import { creaDocumento } from './supporto/documento-componenti.mjs';
import { OpzioneFinta } from './supporto/dom-finto.mjs';
import { collegaEsempio, collegaManuale } from '../../main/resources/static/js/manuale.js';

function sede(id) {
    const pulsante = new EventTarget();
    const attributi = new Map([['aria-controls', id]]);
    pulsante.getAttribute = nome => attributi.get(nome);
    pulsante.setAttribute = (nome, valore) => attributi.set(nome, valore);
    return pulsante;
}

test('#423 · la mappa alterna le due spiegazioni e torna all’invito con un secondo clic', () => {
    const opt = sede('esempio-sede');
    const comune = sede('esempio-municipio');
    const testi = { '#esempio-invito': {}, '#esempio-sede': {}, '#esempio-municipio': {} };
    collegaEsempio({
        querySelectorAll: () => [opt, comune],
        querySelector: selettore => testi[selettore]
    });

    function verifica(visibile, attivo) {
        assert.deepEqual(Object.keys(testi).filter(id => !testi[id].hidden), [visibile]);
        for (const pulsante of [opt, comune]) {
            assert.equal(pulsante.getAttribute('aria-pressed'), String(pulsante === attivo));
        }
    }

    verifica('#esempio-invito');
    opt.dispatchEvent(new Event('click'));
    verifica('#esempio-sede', opt);
    comune.dispatchEvent(new Event('click'));
    verifica('#esempio-municipio', comune);
    comune.dispatchEvent(new Event('click'));
    verifica('#esempio-invito');
});

test('#423 · indice, selettore e frecce seguono le ancore, anche tornando a un vecchio dettaglio', t => {
    const doc = sostituisciGlobale(t, 'document', creaDocumento());
    doc.querySelector = selettore => doc.body.querySelector(selettore);
    const finestra = sostituisciGlobale(t, 'window', doc.defaultView);
    finestra.scrollTo = () => {};
    const indirizzo = sostituisciGlobale(t, 'location', { hash: '#banco-archivio' });
    sostituisciGlobale(t, 'Option', OpzioneFinta);

    function aggiungi(genitore, tag, classe = '') {
        const nodo = doc.createElement(tag);
        nodo.className = classe;
        genitore.append(nodo);
        return nodo;
    }

    const guida = aggiungi(doc.body, 'main', 'guida');
    const indice = aggiungi(guida, 'div', 'guida-indice');
    const menu = aggiungi(indice, 'nav', 'manuale-indice');
    const scelta = aggiungi(aggiungi(indice, 'label'), 'select');
    scelta.add = opzione => scelta.append(opzione);
    const passi = aggiungi(guida, 'nav', 'guida-passi');
    const [prima, dopo] = ['prev', 'next'].map(rel => {
        const link = aggiungi(passi, 'a');
        link.setAttribute('rel', rel);
        aggiungi(link, 'span');
        return link;
    });
    const [accesso, richieste] = ['accesso', 'banco-richieste'].map(id => {
        const link = aggiungi(menu, 'a');
        link.hash = '#' + id;
        link.textContent = id;
        const sezione = aggiungi(guida, 'section', 'manuale-sezione');
        sezione.id = id;
        aggiungi(sezione, 'h2');
        return sezione;
    });
    const archivio = aggiungi(richieste, 'details');
    archivio.id = 'banco-archivio';
    const riepilogo = aggiungi(archivio, 'summary');

    collegaManuale();
    assert.equal(archivio.open, true);
    assert.equal(doc.activeElement, riepilogo);
    assert.equal(scelta.value, '#banco-richieste');
    assert.equal(prima.href, '#accesso');
    assert.equal(dopo.hidden, true);
    assert.equal(accesso.hidden, true);

    scelta.value = '#accesso';
    scelta.dispatchEvent({ type: 'change' });
    assert.equal(indirizzo.hash, '#accesso');
    finestra.cambia('hashchange');
    assert.equal(accesso.hidden, false);
    assert.equal(richieste.hidden, true);
    assert.equal(prima.hidden, true);
    assert.equal(dopo.href, '#banco-richieste');
    assert.equal(menu.children[0].getAttribute('aria-current'), 'page');
    assert.equal(doc.activeElement, accesso.querySelector('h2'));
});
