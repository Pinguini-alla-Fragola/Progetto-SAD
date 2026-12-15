/**
 * Scorrimento verso destra che torna alla schermata precedente: solo nell'app per iPhone, solo con le sezioni nella
 * barra in basso, da qualunque punto tranne dove il trascinamento ha già un significato.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { collegaGestoIndietro } from '../../main/resources/static/js/gesto-indietro.js';
import { NodoFinto } from './supporto/dom-finto.mjs';

const IPHONE = 'Mozilla/5.0 (iPhone; CPU iPhone OS 26_1 like Mac OS X) AppleWebKit/605.1.15 PICUS-App/1.0.3 (iOS)';
const ANDROID = 'Mozilla/5.0 (Linux; Android 15) Chrome/140 Mobile Safari/537.36 PICUS-App/1.0.3 (Android)';
const SAFARI = 'Mozilla/5.0 (iPhone; CPU iPhone OS 26_1 like Mac OS X) AppleWebKit/605.1.15 Version/26.1 Safari/604.1';

/** Lo stile in linea di un nodo, con le sole proprietà personalizzate che usa il segno. */
function stileFinto() {
    const valori = new Map();
    return {
        setProperty: (nome, valore) => valori.set(nome, valore),
        getPropertyValue: nome => valori.get(nome) ?? ''
    };
}

function pagina({ dialogAperto = false, selezione = '', conPopover = true } = {}) {
    const ascoltatori = {};
    const body = new NodoFinto('body');
    const pannelli = { dialog: dialogAperto, popover: false };
    const selettori = [];
    const aperto = selettore => (selettore.includes('dialog[open]') && pannelli.dialog)
        || (selettore.includes(':popover-open') && pannelli.popover);
    return {
        ascoltatori,
        body,
        pannelli,
        selettori,
        addEventListener(tipo, fn, opzioni) {
            assert.equal(opzioni?.passive, true, `${tipo} deve essere passivo: non blocca lo scorrimento`);
            (ascoltatori[tipo] ??= []).push(fn);
        },
        querySelector(selettore) {
            selettori.push(selettore);
            return aperto(selettore) ? {} : null;
        },
        createElement: tag => Object.assign(new NodoFinto(tag), { style: stileFinto() }),
        createElementNS: (_, tag) => new NodoFinto(tag),
        getSelection: () => ({ toString: () => selezione }),
        defaultView: {
            getComputedStyle: nodo => ({ overflowX: nodo.overflowX ?? 'visible' }),
            CSS: { supports: condizione => conPopover && condizione === 'selector(:popover-open)' }
        },
        invia(tipo, evento) { for (const fn of ascoltatori[tipo] ?? []) fn(evento); }
    };
}

function elemento({ classi = [], genitore = null, scrollLeft = 0, scrollWidth = 100, clientWidth = 100,
    overflowX = 'visible' } = {}) {
    return {
        classi, parentElement: genitore, scrollLeft, scrollWidth, clientWidth, overflowX,
        closest(selettore) {
            const cercati = selettore.split(',').map(parte => parte.trim());
            for (let nodo = this; nodo; nodo = nodo.parentElement) {
                if (cercati.some(cercato => nodo.classi.includes(cercato.replace(/^\./, '')))) return nodo;
            }
            return null;
        }
    };
}

/** Un dito da `da` ad `a` in quattro passi, a `passoMs` l'uno dall'altro, poi lo solleva o il sistema lo annulla. */
function scorri(radice, orologio, { da = [150, 400], a = [260, 410], target = elemento(), fine = 'touchend', dita = 1,
    passoMs = 16 } = {}) {
    const altro = { clientX: 300, clientY: 300 };
    const tocchi = (x, y) => [{ clientX: x, clientY: y }, ...(dita > 1 ? [altro] : [])];
    radice.invia('touchstart', { touches: tocchi(...da), target });
    const passi = 4;
    for (let i = 1; i <= passi; i++) {
        orologio.ms += passoMs;
        radice.invia('touchmove', {
            touches: tocchi(da[0] + (a[0] - da[0]) * i / passi, da[1] + (a[1] - da[1]) * i / passi), target
        });
    }
    radice.invia(fine, { touches: [], target });
}

function collega(agente, { barraInBasso = () => true, ...opzioni } = {}) {
    const radice = pagina(opzioni);
    const orologio = { ms: 0 };
    const conteggio = { indietro: 0 };
    collegaGestoIndietro(() => { conteggio.indietro++; }, { radice, agente, barraInBasso, adesso: () => orologio.ms });
    return { radice, orologio, conteggio };
}

test('nell’app per iPhone uno scorrimento verso destra da qualunque punto torna indietro, una volta sola', () => {
    const { radice, orologio, conteggio } = collega(IPHONE);
    scorri(radice, orologio);
    assert.equal(conteggio.indietro, 1);
    scorri(radice, orologio, { da: [5, 600], a: [120, 610] });
    assert.equal(conteggio.indietro, 2, 'anche dal bordo, che sul telefono non apre il menu');
});

test('nel browser e nell’app per Android il gesto non è collegato', () => {
    for (const agente of [SAFARI, ANDROID]) {
        const { radice, conteggio } = collega(agente);
        assert.deepEqual(radice.ascoltatori, {}, agente);
        assert.equal(conteggio.indietro, 0);
    }
});

test('senza la barra in basso, come sull’iPad o con il telefono in orizzontale, il bordo resta al menu', () => {
    let barra = false;
    const { radice, orologio, conteggio } = collega(IPHONE, { barraInBasso: () => barra });
    scorri(radice, orologio);
    assert.equal(conteggio.indietro, 0);
    barra = true;
    scorri(radice, orologio);
    assert.equal(conteggio.indietro, 1, 'la disposizione si rilegge a ogni tocco');
});

test('uno spostamento corto, verso sinistra, in diagonale o in verticale non torna indietro', () => {
    const { radice, orologio, conteggio } = collega(IPHONE);
    scorri(radice, orologio, { a: [210, 400] });
    scorri(radice, orologio, { a: [40, 400] });
    scorri(radice, orologio, { a: [260, 470] });
    scorri(radice, orologio, { a: [160, 700] });
    assert.equal(conteggio.indietro, 0);
});

test('tornando verso sinistra prima di sollevare il dito il gesto si annulla', () => {
    const { radice, orologio, conteggio } = collega(IPHONE);
    const target = elemento();
    radice.invia('touchstart', { touches: [{ clientX: 100, clientY: 400 }], target });
    radice.invia('touchmove', { touches: [{ clientX: 200, clientY: 400 }], target });
    radice.invia('touchmove', { touches: [{ clientX: 130, clientY: 400 }], target });
    radice.invia('touchend', { touches: [], target });
    assert.equal(conteggio.indietro, 0);
    assert.equal(orologio.ms, 0);
});

test('un dito fermo a lungo seleziona il testo: il trascinamento che segue non torna indietro', () => {
    const { radice, orologio, conteggio } = collega(IPHONE);
    const target = elemento();
    radice.invia('touchstart', { touches: [{ clientX: 100, clientY: 400 }], target });
    orologio.ms = 600;
    radice.invia('touchmove', { touches: [{ clientX: 220, clientY: 400 }], target });
    radice.invia('touchend', { touches: [], target });
    assert.equal(conteggio.indietro, 0);

    const conSelezione = collega(IPHONE, { selezione: 'Napoli' });
    scorri(conSelezione.radice, conSelezione.orologio);
    assert.equal(conSelezione.conteggio.indietro, 0, 'con del testo selezionato');
});

test('con due dita, una finestra aperta o se il sistema annulla il tocco non torna indietro', () => {
    let { radice, orologio, conteggio } = collega(IPHONE);
    scorri(radice, orologio, { dita: 2 });
    scorri(radice, orologio, { fine: 'touchcancel' });
    assert.equal(conteggio.indietro, 0);

    ({ radice, orologio, conteggio } = collega(IPHONE, { dialogAperto: true }));
    scorri(radice, orologio);
    assert.equal(conteggio.indietro, 0, 'finestra o pannello aperto');
});

test('con il menu dell’account o le notifiche aperti la sezione sotto il pannello non cambia', () => {
    const { radice, orologio, conteggio } = collega(IPHONE);
    radice.pannelli.popover = true;
    scorri(radice, orologio);
    assert.equal(conteggio.indietro, 0, 'pannello della testata aperto quando il dito si appoggia');

    radice.pannelli.popover = false;
    const target = elemento();
    radice.invia('touchstart', { touches: [{ clientX: 100, clientY: 400 }], target });
    radice.invia('touchmove', { touches: [{ clientX: 220, clientY: 400 }], target });
    radice.pannelli.popover = true;
    radice.invia('touchend', { touches: [], target });
    assert.equal(conteggio.indietro, 0, 'pannello aperto prima che il dito si sollevi');

    radice.pannelli.popover = false;
    scorri(radice, orologio);
    assert.equal(conteggio.indietro, 1, 'chiuso il pannello, lo stesso gesto torna indietro una volta sola');
});

test('dove il browser non conosce :popover-open restano esclusi i dialog, senza selettori non validi', () => {
    const { radice, orologio, conteggio } = collega(IPHONE, { conPopover: false, dialogAperto: true });
    scorri(radice, orologio);
    assert.equal(conteggio.indietro, 0);
    assert.ok(radice.selettori.length > 0);
    assert.ok(radice.selettori.every(selettore => !selettore.includes(':popover-open')), radice.selettori.join());
    radice.pannelli.dialog = false;
    scorri(radice, orologio);
    assert.equal(conteggio.indietro, 1);
});

test('la mappa, la testa del pannello, i campi e gli elenchi che scorrono di lato tengono il trascinamento', () => {
    const { radice, orologio, conteggio } = collega(IPHONE);
    const dentro = genitore => elemento({ genitore });
    scorri(radice, orologio, { target: dentro(elemento({ classi: ['mappa-svg'] })) });
    scorri(radice, orologio, { target: dentro(elemento({ classi: ['pannello-testa'] })) });
    scorri(radice, orologio, { target: elemento({ classi: ['textarea'] }) });
    scorri(radice, orologio, { target: dentro(elemento({ scrollWidth: 480, clientWidth: 360, overflowX: 'auto' })) });
    scorri(radice, orologio, { target: dentro(elemento({ scrollLeft: 24 })) });
    assert.equal(conteggio.indietro, 0);

    scorri(radice, orologio, { target: dentro(elemento({ scrollWidth: 480, clientWidth: 360, overflowX: 'hidden' })) });
    assert.equal(conteggio.indietro, 1, 'un contenuto tagliato che non scorre non trattiene il gesto');
});

test('il segno entra dal bordo seguendo il dito e si colora quando si torna indietro', () => {
    const { radice, orologio } = collega(IPHONE);
    const target = elemento();
    radice.invia('touchstart', { touches: [{ clientX: 100, clientY: 400 }], target });
    radice.invia('touchmove', { touches: [{ clientX: 140, clientY: 420 }], target });
    const segno = radice.body.children.find(figlio => figlio.className === 'gesto-indietro');
    assert.ok(segno, 'il segno si crea al primo gesto');
    assert.equal(segno.getAttribute('aria-hidden'), 'true');
    assert.equal(segno.style.getPropertyValue('--avanzamento'), '0.5');
    assert.equal(segno.style.getPropertyValue('--dito'), '420px');
    assert.ok(segno.hasAttribute('data-visibile'));
    assert.ok(!segno.hasAttribute('data-pronto'));

    radice.invia('touchmove', { touches: [{ clientX: 200, clientY: 420 }], target });
    assert.ok(segno.hasAttribute('data-pronto'), 'oltre la distanza, sollevando il dito si torna indietro');
    radice.invia('touchend', { touches: [], target });
    assert.ok(!segno.hasAttribute('data-visibile'), 'al rilascio il segno sparisce');
    assert.equal(orologio.ms, 0);
});

test('sulla barra delle sezioni il dito sceglie una voce: dall\u2019icona o dall\u2019etichetta non torna indietro', () => {
    const { radice, orologio, conteggio } = collega(IPHONE);
    const barra = elemento({ classi: ['barra-schede'] });
    const voce = elemento({ genitore: barra });
    const icona = elemento({ genitore: elemento({ classi: ['pastiglia'], genitore: voce }) });
    scorri(radice, orologio, { target: icona, da: [40, 780], a: [300, 782] });
    scorri(radice, orologio, { target: elemento({ classi: ['etichetta'], genitore: voce }), da: [40, 790], a: [300, 792] });
    assert.equal(conteggio.indietro, 0);
    scorri(radice, orologio, { target: elemento() });
    assert.equal(conteggio.indietro, 1, 'sul contenuto lo scorrimento continua a tornare indietro');
});
