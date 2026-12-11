/*
 * Offerte OPT del Banco sugli schermi stretti: l'offerta scelta si apre in un pannello, sul telefono un foglio dal
 * basso, come il dettaglio di un account nelle Utenze, invece di comparire in fondo all'elenco delle organizzazioni.
 * La sezione dell'offerta entra nel pannello e torna al suo posto alla chiusura; sugli schermi larghi resta accanto
 * all'elenco. Se la rubrica ridisegna l'elenco con l'offerta aperta, alla chiusura il fuoco va alla riga nuova o
 * alla ricerca. Pannello e larghezza dello schermo sono finti, tranne nei casi del fuoco; solo dati sintetici.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { sostituisciGlobale } from './supporto/ambiente.mjs';
import {
    SCHERMO_OFFERTA_IN_PANNELLO, offertaInPannello, rigaDaRiprendere
} from '../../main/resources/static/js/area-banco.js';
import { PannelloLaterale } from '../../main/resources/static/js/pannello-laterale.js';

const SCRIVANIA = new URL('../../main/resources/static/css/scrivania.css', import.meta.url);

/** Nodo minimo con i fratelli, per controllare che la sezione torni proprio dov'era. */
class Nodo {
    constructor(nome) {
        this.nome = nome;
        this.parentElement = null;
        this.figli = [];
    }

    get nextSibling() {
        const fratelli = this.parentElement?.figli ?? [];
        return fratelli[fratelli.indexOf(this) + 1] ?? null;
    }

    append(...nodi) {
        for (const nodo of nodi) this.insertBefore(nodo, null);
    }

    insertBefore(nodo, riferimento) {
        // Nei casi con il pannello vero la sezione esce dal corpo del pannello, un NodoFinto senza figli contati qui.
        if (nodo.parentElement?.figli) nodo.parentElement.figli = nodo.parentElement.figli.filter(figlio => figlio !== nodo);
        nodo.parentElement = this;
        const indice = riferimento ? this.figli.indexOf(riferimento) : -1;
        if (indice < 0) this.figli.push(nodo);
        else this.figli.splice(indice, 0, nodo);
    }
}

/** Larghezza dello schermo che si può cambiare durante il test, come una MediaQueryList. */
function schermoFinto(stretto) {
    const ascoltatori = [];
    return {
        matches: stretto,
        addEventListener: (tipo, ascoltatore) => ascoltatori.push(ascoltatore),
        cambia(valore) {
            this.matches = valore;
            for (const ascoltatore of ascoltatori) ascoltatore({ matches: valore });
        }
    };
}

/** Pannello finto: apre mettendo il contenuto nel proprio corpo, come PannelloLaterale, e chiude chiamando onChiusura. */
function pannelliFinti() {
    const creati = [];
    const crea = opzioni => {
        const corpo = new Nodo('pannello');
        const pannello = {
            opzioni, corpo, aperture: [], aperto: false,
            apri(contenuto) {
                this.aperture.push(contenuto);
                corpo.append(...contenuto.corpo);
                this.aperto = true;
            },
            chiudi() {
                if (!this.aperto) return;
                this.aperto = false;
                opzioni.onChiusura?.();
            }
        };
        creati.push(pannello);
        return pannello;
    };
    return { creati, crea };
}

function esplora() {
    const contenitore = new Nodo('offerte-esplora');
    const modulo = new Nodo('consulta-offerta');
    const sezione = new Nodo('offerta-scelta');
    contenitore.append(modulo, sezione);
    return { contenitore, modulo, sezione };
}

test('sullo schermo stretto l’offerta si apre nel pannello con il nome dell’organizzazione', () => {
    const { sezione } = esplora();
    const { creati, crea } = pannelliFinti();
    const voce = new Nodo('voce');
    const offerta = offertaInPannello(sezione, { schermo: schermoFinto(true), creaPannello: crea });

    assert.equal(offerta.mostra('OPT Aurora', voce), true);

    assert.equal(creati.length, 1);
    assert.equal(creati[0].opzioni.etichetta, 'Offerta');
    assert.equal(creati[0].opzioni.chiudi, 'Chiudi l’offerta');
    assert.deepEqual(creati[0].aperture, [{ titolo: 'OPT Aurora', corpo: [sezione], origine: voce }],
        'il fuoco torna alla voce dell’elenco che lo ha aperto');
    assert.equal(sezione.parentElement, creati[0].corpo, 'ricerca e righe dell’offerta stanno nel pannello');
});

test('chiuso il pannello la sezione torna al suo posto, e la scelta seguente riusa lo stesso pannello', () => {
    const { contenitore, modulo, sezione } = esplora();
    const coda = new Nodo('coda');
    contenitore.append(coda);
    const { creati, crea } = pannelliFinti();
    const offerta = offertaInPannello(sezione, { schermo: schermoFinto(true), creaPannello: crea });

    offerta.mostra('OPT Aurora', new Nodo('voce'));
    creati[0].chiudi();
    assert.deepEqual(contenitore.figli, [modulo, sezione, coda], 'di nuovo tra il modulo e ciò che la seguiva');

    offerta.mostra('OPT Borea', new Nodo('voce'));
    assert.equal(creati.length, 1);
    assert.equal(creati[0].aperture.at(-1).titolo, 'OPT Borea');
});

test('sullo schermo largo l’offerta resta accanto all’elenco e il pannello non nasce', () => {
    const { contenitore, sezione } = esplora();
    const { creati, crea } = pannelliFinti();
    const offerta = offertaInPannello(sezione, { schermo: schermoFinto(false), creaPannello: crea });

    assert.equal(offerta.mostra('OPT Aurora', new Nodo('voce')), false);

    assert.equal(creati.length, 0);
    assert.equal(sezione.parentElement, contenitore);
});

test('se lo schermo si allarga con il pannello aperto, il pannello si chiude e l’offerta torna accanto all’elenco', () => {
    const { contenitore, sezione } = esplora();
    const schermo = schermoFinto(true);
    const { creati, crea } = pannelliFinti();
    const offerta = offertaInPannello(sezione, { schermo, creaPannello: crea });
    offerta.mostra('OPT Aurora', new Nodo('voce'));

    schermo.cambia(false);

    assert.equal(creati[0].aperto, false);
    assert.equal(sezione.parentElement, contenitore);
});

test('la soglia del pannello è quella in cui il foglio di stile mette l’offerta sotto l’elenco', () => {
    const css = readFileSync(SCRIVANIA, 'utf8');
    const blocco = css.slice(css.indexOf(`@media ${SCHERMO_OFFERTA_IN_PANNELLO}`));

    assert.equal(SCHERMO_OFFERTA_IN_PANNELLO, '(max-width: 800px)');
    assert.match(blocco, /^@media \(max-width: 800px\) \{[^}]*\.offerte-esplora[^}]*grid-template-columns: minmax\(0, 1fr\)/);
    assert.match(blocco, /\.offerte-esplora > \.offerta-scelta \{ display: none; \}/, 'sotto l’elenco non resta l’offerta');
    assert.match(blocco, /\.offerte-opt-elenco \{ max-height: none; overflow-y: visible; \}/, 'un solo scorrimento, quello della pagina');
});

test('nel pannello le voci dell’offerta vanno in colonna anche sul tablet, senza le intestazioni', () => {
    const css = readFileSync(SCRIVANIA, 'utf8');

    assert.match(css, /\n\.pannello-laterale \.offerta-voce \{ grid-template-columns: minmax\(0, 1fr\); gap: \.25rem; \}/);
    assert.match(css, /\n\.pannello-laterale #offerta-banco > \.list-columns \{ display: none; \}/);
});

/** Dialog finto come nel browser: showModal lo apre, close lo chiude e manda «close». */
class DialogFinto extends NodoFinto {
    open = false;
    showModal() { this.open = true; }
    show() { this.open = true; }
    close() {
        if (!this.open) return;
        this.open = false;
        this.dispatchEvent({ type: 'close' });
    }
}

/** Documento minimo per il PannelloLaterale vero, con il fuoco che segue focus(). */
function documentoFinto(t) {
    const body = new NodoFinto('body');
    const documento = {
        body, activeElement: body,
        createElement: tag => Object.assign(tag === 'dialog' ? new DialogFinto(tag) : new NodoFinto(tag), { isConnected: true }),
        createElementNS: (_, tag) => new NodoFinto(tag)
    };
    sostituisciGlobale(t, 'document', documento);
    return documento;
}

/** Riga dell'elenco delle organizzazioni, come la disegna collegaElencoOfferte. */
function rigaOpt(id) {
    const riga = new NodoFinto('button');
    riga.dataset.id = id;
    riga.isConnected = true;
    return riga;
}

/** Offerta aperta dalla riga di OPT B nel pannello vero, con l'elenco e la ricerca accanto. */
function offertaAperta(t) {
    const documento = documentoFinto(t);
    const { sezione } = esplora();
    let pannello = null;
    const offerta = offertaInPannello(sezione, {
        schermo: schermoFinto(true),
        creaPannello: opzioni => (pannello = new PannelloLaterale(opzioni, {}))
    });
    const elenco = new NodoFinto('div');
    const ricerca = Object.assign(new NodoFinto('input'), { isConnected: true });
    const aperta = rigaOpt('opt-b');
    elenco.append(rigaOpt('opt-a'), aperta);
    offerta.mostra('OPT B', aperta);
    return { documento, offerta, pannello, elenco, ricerca, aperta };
}

/** La rubrica riscrive l'elenco: le righe vecchie si staccano e collegaElencoOfferte passa la nuova al pannello. */
function ridisegna({ offerta, elenco, ricerca, aperta }, ...id) {
    aperta.isConnected = false;
    elenco.replaceChildren(...id.map(rigaOpt));
    offerta.riprendiDa(rigaDaRiprendere(elenco, 'opt-b', ricerca));
}

test('dopo un ridisegno della rubrica, chiudendo l’offerta il fuoco va alla riga nuova della stessa organizzazione', t => {
    const caso = offertaAperta(t);
    assert.equal(caso.pannello.aperto, true);

    ridisegna(caso, 'opt-a', 'opt-b');
    caso.pannello.chiudi();

    const nuova = caso.elenco.children.find(riga => riga.dataset.id === 'opt-b');
    assert.notEqual(nuova, caso.aperta);
    assert.equal(caso.documento.activeElement, nuova, 'non sul body, come succedeva con la riga staccata');
});

test('se l’organizzazione non c’è più, chiudendo l’offerta il fuoco va alla ricerca', t => {
    const caso = offertaAperta(t);

    ridisegna(caso, 'opt-a');
    caso.pannello.chiudi();

    assert.equal(caso.documento.activeElement, caso.ricerca);
});

test('la riga da riprendere è quella dell’organizzazione, se visibile; altrimenti la ricerca', () => {
    const elenco = new NodoFinto('div');
    const ricerca = new NodoFinto('input');
    const [a, b] = [rigaOpt('opt-a'), rigaOpt('opt-b')];
    elenco.append(a, b);

    assert.equal(rigaDaRiprendere(elenco, 'opt-b', ricerca), b);
    b.hidden = true;
    assert.equal(rigaDaRiprendere(elenco, 'opt-b', ricerca), ricerca, 'nascosta dalla ricerca non si raggiunge');
    assert.equal(rigaDaRiprendere(elenco, '', ricerca), ricerca, 'nessuna organizzazione scelta');
});
