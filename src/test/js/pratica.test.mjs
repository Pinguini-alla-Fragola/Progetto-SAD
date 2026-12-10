/*
 * Storico dei contatti della pagina della richiesta del Banco: si apre nel pannello laterale dalla riga dei contatti e
 * dalla voce del menu «Altre azioni», dice da quanto aspetta il contatto in attesa e porta allo storico completo.
 * In più, i template del dettaglio non scrivono due volte lo stesso identificativo.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { collegaStorico } from '../../main/resources/static/js/pratica.js';

const RICHIESTA = '7d3c2f1e-0000-4000-8000-000000000001';

/** Voce dello storico come la scrive il template: punto, erogatore, data e testo dell'esito. */
function voce(esito, testo, inviato = null) {
    const nodo = new NodoFinto('li');
    nodo.dataset.esito = esito;
    if (inviato) nodo.dataset.inviato = inviato;
    const esitoTesto = new NodoFinto('span');
    esitoTesto.dataset.esitoTesto = '';
    esitoTesto.textContent = testo;
    nodo.append(esitoTesto);
    return nodo;
}

function pagina(t, { conModello = true } = {}) {
    const nodi = {
        'apri-storico': new NodoFinto('button', { id: 'apri-storico' }),
        'menu-storico': new NodoFinto('button', { id: 'menu-storico' }),
        'menu-altro-pulsante': new NodoFinto('button', { id: 'menu-altro-pulsante' })
    };
    const copie = [];
    if (conModello) {
        nodi['modello-storico-contatti'] = {
            content: {
                firstElementChild: {
                    cloneNode: profondo => {
                        assert.equal(profondo, true);
                        const elenco = new NodoFinto('ol');
                        const dueGiorniFa = new Date(Date.now() - (2 * 24 + 3) * 3600000).toISOString();
                        elenco.append(voce('IN_ATTESA', 'In attesa di risposta', dueGiorniFa),
                            voce('NON_DISPONIBILE', 'Non disponibile'));
                        copie.push(elenco);
                        return elenco;
                    }
                }
            }
        };
    }
    const documento = {
        createElement: tag => new NodoFinto(tag),
        createElementNS: (_, tag) => new NodoFinto(tag),
        getElementById: id => nodi[id] ?? null
    };
    const precedente = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', { value: documento, configurable: true });
    t.after(() => (precedente ? Object.defineProperty(globalThis, 'document', precedente) : delete globalThis.document));
    const main = new NodoFinto('main');
    main.dataset.richiestaId = RICHIESTA;
    main.dataset.misura = 'Pacco alimentare';
    const pannelli = [];
    class PannelloFinto {
        constructor(opzioni) {
            this.opzioni = opzioni;
            this.aperture = [];
            pannelli.push(this);
        }
        apri(contenuto) { this.aperture.push(contenuto); }
    }
    return { main, nodi, documento, copie, pannelli, Pannello: PannelloFinto };
}

test('la riga dei contatti apre lo storico nel pannello, con l’attesa a parole e il link allo storico completo', t => {
    const { main, nodi, documento, pannelli, Pannello } = pagina(t);
    assert.ok(collegaStorico(main, { documento, Pannello }));
    assert.equal(pannelli.length, 0, 'il pannello nasce alla prima apertura');

    nodi['apri-storico'].dispatchEvent({ type: 'click' });

    assert.equal(pannelli.length, 1);
    assert.deepEqual(pannelli[0].opzioni, { etichetta: 'Pacco alimentare', chiudi: 'Chiudi lo storico dei contatti' });
    const [apertura] = pannelli[0].aperture;
    assert.equal(apertura.titolo, 'Storico dei contatti');
    assert.equal(apertura.origine, nodi['apri-storico']);
    const [elenco] = apertura.corpo;
    const [inAttesa, risposta] = elenco.children;
    assert.match(inAttesa.textContent, /^In attesa da 2 giorni e 3 ore$/);
    assert.equal(risposta.textContent, 'Non disponibile');
    const [completo] = apertura.piede;
    assert.equal(completo.href, `/banco/richieste/${RICHIESTA}/contatti`);
    assert.match(completo.textContent, /Apri lo storico completo/);
});

test('dal menu «Altre azioni» lo storico si apre con una copia nuova e il fuoco torna al pulsante del menu', t => {
    const { main, nodi, documento, copie, pannelli, Pannello } = pagina(t);
    collegaStorico(main, { documento, Pannello });

    nodi['menu-storico'].dispatchEvent({ type: 'click' });
    nodi['apri-storico'].dispatchEvent({ type: 'click' });

    assert.equal(pannelli.length, 1, 'un solo pannello per la pagina');
    assert.equal(pannelli[0].aperture[0].origine, nodi['menu-altro-pulsante']);
    assert.equal(copie.length, 2, 'ogni apertura parte dal modello, con l’attesa ricalcolata');
    assert.notEqual(pannelli[0].aperture[0].corpo[0], pannelli[0].aperture[1].corpo[0]);
});

test('senza contatti la pagina non ha lo storico e non collega nulla', t => {
    const { main, documento, Pannello } = pagina(t, { conModello: false });
    assert.equal(collegaStorico(main, { documento, Pannello }), null);
    assert.equal(collegaStorico(null, { documento, Pannello }), null);
});

test('nei template del dettaglio ogni identificativo è scritto una volta sola, anche fra viste alternative', () => {
    for (const nome of ['dettaglio', 'dettaglio-parti', 'dettaglio-titolare', 'rispondi']) {
        const html = readFileSync(new URL(`../../main/resources/templates/richieste/${nome}.html`, import.meta.url), 'utf8');
        const ids = [...html.matchAll(/\sid="([^"]+)"/g)].map(trovato => trovato[1]);
        assert.ok(ids.length > 3, nome);
        assert.deepEqual(ids.filter((id, i) => ids.indexOf(id) !== i), [], nome);
    }
});
