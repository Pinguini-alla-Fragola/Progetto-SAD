/*
 * Pannello laterale riusabile: affianca l'elenco sugli schermi larghi e lo copre più stretto, sostituisce il contenuto
 * senza richiudersi, segna la riga che lo ha aperto e alla chiusura le restituisce il fuoco. Il DOM è quello minimo
 * condiviso dai test dell'interfaccia; dialog e larghezza dello schermo sono simulati.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { sostituisciGlobale } from './supporto/ambiente.mjs';
import { PannelloLaterale, SCHERMO_AFFIANCATO } from '../../main/resources/static/js/pannello-laterale.js';
import { rigaCompatta, tappePannello, appuntamentoPannello, datiPannello, fattiPannello, esitoPannello }
    from '../../main/resources/static/js/pannello-contenuti.js';

class DialogFinto extends NodoFinto {
    open = false;
    modale = false;
    /** Come nel browser, close() può solo accodare l'evento: arriva a {@link consegna}. */
    differito = false;
    #inAttesa = [];
    style = { valori: new Map(), setProperty(nome, valore) { this.valori.set(nome, valore); }, removeProperty(nome) { this.valori.delete(nome); } };
    show() { this.open = true; this.modale = false; }
    showModal() { this.open = true; this.modale = true; }
    close() {
        if (!this.open) return;
        this.open = false;
        if (this.differito) this.#inAttesa.push({ type: 'close' });
        else this.dispatchEvent({ type: 'close' });
    }
    consegna() {
        this.#inAttesa.splice(0).forEach(evento => this.dispatchEvent(evento));
    }
    getBoundingClientRect() { return { left: 500, right: 900, top: 0, bottom: 800 }; }
}

function installaDocumento(t) {
    const body = new NodoFinto('body');
    const documento = {
        activeElement: null,
        body,
        createElement: tag => {
            const nodo = tag === 'dialog' ? new DialogFinto(tag) : new NodoFinto(tag);
            nodo.isConnected = true;
            return nodo;
        },
        createElementNS: (_, tag) => new NodoFinto(tag)
    };
    documento.activeElement = body;
    sostituisciGlobale(t, 'document', documento);
    return documento;
}

function schermo(largo) {
    const media = {
        matches: largo, ascoltatori: [],
        addEventListener(_, fn) { this.ascoltatori.push(fn); },
        cambia(valore) { this.matches = valore; this.ascoltatori.forEach(fn => fn()); }
    };
    return { media, finestra: { matchMedia: query => query === SCHERMO_AFFIANCATO ? media : { matches: false } } };
}

function elencoConRighe(n) {
    const ospite = new NodoFinto('div');
    const righe = Array.from({ length: n }, (_, indice) => {
        const riga = new NodoFinto('button');
        riga.isConnected = true;
        riga.id = 'riga-' + indice;
        ospite.append(riga);
        return riga;
    });
    return { ospite, righe };
}

const testo = nodo => nodo.textContent;

test('sullo schermo largo affianca l’elenco senza renderlo inerte e segna la riga aperta', t => {
    const documento = installaDocumento(t);
    const { ospite, righe } = elencoConRighe(2);
    const { finestra } = schermo(true);
    const pannello = new PannelloLaterale({ ospite, etichetta: 'Avviso di annullamento', chiudi: 'Chiudi l’avviso' }, finestra);

    pannello.apri({ titolo: 'Accoglienza e ascolto', corpo: [new NodoFinto('p')], piede: [], origine: righe[0] });

    const dialog = pannello.elemento;
    assert.equal(dialog.open, true);
    assert.equal(dialog.modale, false, 'affiancato non è modale: le righe restano cliccabili');
    assert.ok(ospite.classList.contains('con-pannello'));
    assert.equal(righe[0].getAttribute('aria-current'), 'true');
    assert.equal(dialog.querySelector('.pannello-etichetta').textContent, 'Avviso di annullamento');
    assert.equal(dialog.querySelector('.pannello-chiudi').getAttribute('aria-label'), 'Chiudi l’avviso');
    assert.equal(dialog.querySelector('.pannello-piede').hidden, true, 'senza azioni il piede non c’è');
    assert.equal(documento.activeElement, dialog.querySelector('.pannello-titolo'), 'il fuoco va al titolo del dettaglio');
    assert.equal(dialog.getAttribute('aria-labelledby'), dialog.querySelector('.pannello-titolo').id);
});

test('aprire un’altra riga sostituisce il contenuto senza richiudere e sposta il segno', t => {
    installaDocumento(t);
    const { ospite, righe } = elencoConRighe(2);
    let chiusure = 0;
    const pannello = new PannelloLaterale({ ospite, onChiusura: () => chiusure++ }, schermo(true).finestra);

    pannello.apri({ titolo: 'Prima', origine: righe[0] });
    pannello.apri({ titolo: 'Seconda', etichetta: 'Esito', origine: righe[1] });

    assert.equal(chiusure, 0);
    assert.equal(testo(pannello.elemento.querySelector('.pannello-titolo')), 'Seconda');
    assert.equal(testo(pannello.elemento.querySelector('.pannello-etichetta')), 'Esito');
    assert.equal(righe[0].getAttribute('aria-current'), null);
    assert.equal(righe[1].getAttribute('aria-current'), 'true');
});

test('aggiorna cambia corpo e piede lasciando il fuoco dov’è', t => {
    const documento = installaDocumento(t);
    const { ospite, righe } = elencoConRighe(1);
    const pannello = new PannelloLaterale({ ospite }, schermo(true).finestra);
    const azione = new NodoFinto('button');
    azione.isConnected = true;
    pannello.apri({ titolo: 'Account', piede: [azione], origine: righe[0] });
    azione.focus();

    pannello.aggiorna({ corpo: [Object.assign(new NodoFinto('p'), { textContent: 'Link inviato' })] });

    assert.equal(documento.activeElement, azione);
    assert.equal(testo(pannello.elemento.querySelector('.pannello-contenuto')), 'Link inviato');
    assert.equal(testo(pannello.elemento.querySelector('.pannello-titolo')), 'Account', 'il titolo non indicato resta');

    azione.isConnected = false;
    pannello.aggiorna({ piede: [] });
    assert.equal(documento.activeElement, pannello.elemento.querySelector('.pannello-titolo'),
        'se l’elemento con il fuoco sparisce, il fuoco va al titolo');
});

test('alla chiusura il fuoco torna alla riga e il segno sparisce', t => {
    const documento = installaDocumento(t);
    const { ospite, righe } = elencoConRighe(1);
    let chiusure = 0;
    const pannello = new PannelloLaterale({ ospite, onChiusura: () => chiusure++ }, schermo(true).finestra);
    pannello.apri({ titolo: 'Accoglienza', origine: righe[0] });

    pannello.elemento.querySelector('.pannello-chiudi').dispatchEvent({ type: 'click' });

    assert.equal(pannello.aperto, false);
    assert.equal(chiusure, 1);
    assert.equal(documento.activeElement, righe[0]);
    assert.equal(righe[0].getAttribute('aria-current'), null);
    assert.ok(!ospite.classList.contains('con-pannello'));
});

/** Riga che ricorda le opzioni con cui riceve il fuoco, come focusVisible. */
function rigaCheRicordaIlFuoco(riga, documento) {
    riga.focus = function (opzioni) {
        documento.activeElement = this;
        this.opzioniFuoco = opzioni;
    };
    return riga;
}

test('Safari restituisce il fuoco al contenitore dell’elenco: dopo un tocco va alla riga, senza anello', t => {
    const documento = installaDocumento(t);
    const { ospite, righe } = elencoConRighe(2);
    const riga = rigaCheRicordaIlFuoco(righe[1], documento);
    const pannello = new PannelloLaterale({ ospite }, schermo(false).finestra);
    // Toccando la riga Safari dà il fuoco al primo antenato focalizzabile, il pannello della scheda.
    documento.activeElement = ospite;
    pannello.apri({ titolo: 'Accoglienza', origine: riga });
    const dialog = pannello.elemento;
    dialog.differito = true;

    dialog.dispatchEvent({ type: 'pointerdown' });
    dialog.querySelector('.pannello-chiudi').dispatchEvent({ type: 'click' });
    // Chiudendosi il dialog rimette il fuoco dove stava prima di aprirsi.
    documento.activeElement = ospite;
    dialog.consegna();

    assert.equal(documento.activeElement, riga, 'il fuoco torna alla riga, non a tutto l’elenco');
    assert.deepEqual(riga.opzioniFuoco, { focusVisible: false }, 'dopo un tocco la riga non mostra l’anello');
});

test('chiuso dalla tastiera il fuoco torna alla riga con l’anello visibile', t => {
    const documento = installaDocumento(t);
    const { ospite, righe } = elencoConRighe(1);
    const riga = rigaCheRicordaIlFuoco(righe[0], documento);
    const pannello = new PannelloLaterale({ ospite }, schermo(false).finestra);
    pannello.apri({ titolo: 'Accoglienza', origine: riga });
    const dialog = pannello.elemento;

    dialog.dispatchEvent({ type: 'pointerdown' });
    dialog.dispatchEvent({ type: 'keydown', key: 'Escape', preventDefault() {} });
    dialog.close();

    assert.equal(documento.activeElement, riga);
    assert.deepEqual(riga.opzioniFuoco, { focusVisible: true }, 'chi usa la tastiera vede dove è tornato');
});

test('Esc chiude anche il pannello affiancato, che non è modale', t => {
    installaDocumento(t);
    const { ospite, righe } = elencoConRighe(1);
    const pannello = new PannelloLaterale({ ospite }, schermo(true).finestra);
    pannello.apri({ titolo: 'Accoglienza', origine: righe[0] });

    pannello.elemento.dispatchEvent({ type: 'keydown', key: 'Escape', preventDefault() {} });

    assert.equal(pannello.aperto, false);
});

test('sotto i 1251 px copre l’elenco e si chiude con un clic sul velo, non dentro', t => {
    installaDocumento(t);
    const { ospite, righe } = elencoConRighe(1);
    const pannello = new PannelloLaterale({ ospite }, schermo(false).finestra);
    pannello.apri({ titolo: 'Accoglienza', origine: righe[0] });
    const dialog = pannello.elemento;

    assert.equal(dialog.modale, true);
    assert.ok(!ospite.classList.contains('con-pannello'));
    dialog.dispatchEvent({ type: 'click', target: dialog, clientX: 600, clientY: 200 });
    assert.equal(pannello.aperto, true, 'un clic dentro il riquadro non chiude');
    dialog.dispatchEvent({ type: 'click', target: dialog, clientX: 100, clientY: 200 });
    assert.equal(pannello.aperto, false);
});

test('cambiando larghezza il pannello aperto cambia forma e tiene il contenuto', t => {
    installaDocumento(t);
    const { ospite, righe } = elencoConRighe(1);
    const { media, finestra } = schermo(true);
    let chiusure = 0;
    const pannello = new PannelloLaterale({ ospite, onChiusura: () => chiusure++ }, finestra);
    pannello.apri({ titolo: 'Accoglienza', origine: righe[0] });

    media.cambia(false);

    assert.equal(pannello.aperto, true);
    assert.equal(pannello.elemento.modale, true);
    assert.ok(!ospite.classList.contains('con-pannello'));
    assert.equal(chiusure, 0, 'il cambio di forma non è una chiusura');
    assert.equal(righe[0].getAttribute('aria-current'), 'true');
    assert.equal(testo(pannello.elemento.querySelector('.pannello-titolo')), 'Accoglienza');
});

function pannelloDifferito(t, largo) {
    const documento = installaDocumento(t);
    const { ospite, righe } = elencoConRighe(1);
    const { media, finestra } = schermo(largo);
    const stato = { chiusure: 0 };
    const pannello = new PannelloLaterale({ ospite, onChiusura: () => stato.chiusure++ }, finestra);
    pannello.elemento.differito = true;
    pannello.apri({ titolo: 'Accoglienza', origine: righe[0] });
    return { documento, ospite, riga: righe[0], media, pannello, dialog: pannello.elemento, stato };
}

for (const largo of [true, false]) {
    const verso = largo ? 'da affiancato a modale' : 'da modale ad affiancato';
    test(`${verso}, l’evento close che arriva dopo non chiude il dettaglio`, t => {
        const { documento, ospite, riga, media, pannello, dialog, stato } = pannelloDifferito(t, largo);

        media.cambia(!largo);
        dialog.consegna();

        assert.equal(pannello.aperto, true);
        assert.equal(dialog.modale, largo);
        assert.equal(ospite.classList.contains('con-pannello'), !largo, 'affiancato l’elenco fa posto al pannello');
        assert.equal(riga.getAttribute('aria-current'), 'true');
        assert.equal(stato.chiusure, 0, 'il cambio di forma non è una chiusura');

        pannello.chiudi();
        dialog.consegna();

        assert.equal(stato.chiusure, 1, 'la chiusura dell’utente si notifica una volta');
        assert.equal(riga.getAttribute('aria-current'), null);
        assert.ok(!ospite.classList.contains('con-pannello'));
        assert.equal(documento.activeElement, riga, 'il fuoco torna alla riga');
    });

    test(`${verso}, chiudere prima che arrivi l’evento del cambio notifica una volta`, t => {
        const { ospite, riga, media, pannello, dialog, stato } = pannelloDifferito(t, largo);

        media.cambia(!largo);
        pannello.chiudi();
        dialog.consegna();

        assert.equal(pannello.aperto, false);
        assert.equal(stato.chiusure, 1);
        assert.equal(riga.getAttribute('aria-current'), null);
        assert.ok(!ospite.classList.contains('con-pannello'));
    });
}

test('senza ospite il pannello copre sempre la pagina', t => {
    installaDocumento(t);
    const pannello = new PannelloLaterale({ etichetta: 'Storico dei contatti' }, schermo(true).finestra);
    pannello.apri({ titolo: 'Storico' });
    assert.equal(pannello.elemento.modale, true);
    assert.equal(globalThis.document.body.children.includes(pannello.elemento), true);
});

test('la riga compatta è un pulsante con pallino, testo, fase in rilievo e ora', t => {
    installaDocumento(t);
    let aperta = null;
    const voce = rigaCompatta({
        titolo: 'Accoglienza e ascolto', sotto: 'Caserta · Persona', fase: 'Appuntamento del 28 nov perso',
        rilievo: true, quando: '21 nov, 00:36', punto: 'nuovo', descrizione: 'Da leggere.', apri: riga => { aperta = riga; }
    });
    const pulsante = voce.querySelector('button');
    assert.equal(pulsante.type, 'button');
    assert.ok(pulsante.classList.contains('riga-evidente'));
    assert.equal(pulsante.querySelector('.riga-punto').dataset.punto, 'nuovo');
    assert.equal(pulsante.querySelector('.sr-only').textContent, 'Da leggere. ');
    assert.ok(pulsante.querySelector('.riga-fase').classList.contains('riga-rilievo'));
    assert.equal(pulsante.querySelector('.riga-quando').textContent, '21 nov, 00:36');
    pulsante.dispatchEvent({ type: 'click' });
    assert.equal(aperta, pulsante);
});

test('i blocchi del dettaglio saltano i valori mancanti e segnano tappe e appuntamento saltato', t => {
    installaDocumento(t);
    const fatti = fattiPannello([['pin', 'Napoli'], ['people', null]]);
    assert.equal(fatti.children.length, 1);
    const dati = datiPannello([['Inviata', '20 nov 2026, 16:36'], ['Erogatore', '']]);
    assert.equal(dati.children.length, 1);
    const tappe = tappePannello(['Creata', 'Presa in carico', 'In programmazione'], 2, 'Annullata');
    assert.deepEqual(tappe.children.map(voce => voce.dataset.tappa ?? ''), ['fatta', 'fatta', '', 'esito']);
    assert.equal(tappe.children[3].getAttribute('aria-current'), 'step');
    const saltato = appuntamentoPannello({ giorno: '28', quando: 'sabato 28 nov 2026, 17:36', valido: false });
    assert.equal(saltato.dataset.saltato, '');
    assert.match(saltato.textContent, /Non vale più/);
    const esito = esitoPannello({ tono: 'no', titolo: 'Annullata dal Banco', testo: '«Doppione»' });
    assert.equal(esito.dataset.tono, 'no');
    assert.equal(esito.children.length, 2);
});
