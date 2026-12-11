/**
 * Scheda del giorno nell'andamento a 90 giorni: apertura dal clic su una barra, navigazione tra i giorni con i
 * pulsanti e con la tastiera, chiusura con Esc o fuori dal grafico e ripristino dopo un nuovo disegno.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { disegna } from '../../main/resources/static/stato/stato.js';
import { collegaGiorni } from '../../main/resources/static/stato/andamento.js';

/** Nodo con le parti del DOM usate dalla scheda: antenati, fratelli, posizione e stile. */
class Nodo extends NodoFinto {
    style = { setProperty: (nome, valore) => { this.style[nome] = valore; } };
    offsetHeight = 40;

    closest(selettore) {
        for (let nodo = this; nodo; nodo = nodo.parentElement) {
            if (nodo.matches?.(selettore)) return nodo;
        }
        return null;
    }
    get fratelli() { return this.parentElement?.children ?? []; }
    get previousElementSibling() { return this.fratelli[this.fratelli.indexOf(this) - 1] ?? null; }
    get nextElementSibling() { return this.fratelli[this.fratelli.indexOf(this) + 1] ?? null; }
    get firstElementChild() { return this.children[0] ?? null; }
    get lastElementChild() { return this.children.at(-1) ?? null; }
    getBoundingClientRect() { return { top: 600, bottom: 620 }; }
}

const ADESSO = Date.parse('2026-12-05T08:05:00Z');
const DATI = {
    riepilogo: 'OPERATIVO',
    ultimaRilevazione: '2026-12-05T08:00:00Z',
    validoFinoA: '2026-12-05T08:10:00Z',
    componenti: [{
        id: 'picus', nome: 'PICUS', stato: 'OPERATIVO', rilevatoIl: '2026-12-05T08:00:00Z',
        giorni: { '2026-12-01': 'DEGRADATO', '2026-12-02': 'NON_DISPONIBILE', '2026-12-03': 'OPERATIVO', '2026-12-04': 'NON_DISPONIBILE' }
    }],
    incidenti: [
        { id: 'i1', titolo: 'Accesso lento', impatto: 'MINORE', componenti: ['picus'], iniziatoIl: '2026-12-01T09:00:00Z',
            risoltoIl: '2026-12-01T10:00:00Z', aggiornamenti: [] },
        { id: 'i2', titolo: 'Interruzione', impatto: 'RILEVANTE', componenti: ['picus'], iniziatoIl: '2026-12-02T10:00:00Z',
            risoltoIl: '2026-12-02T10:20:00Z', aggiornamenti: [] },
        // Episodio delle sonde riaperto dopo dieci minuti operativi: conta solo la durata dei due intervalli.
        { id: 'i3', titolo: 'Disservizio di PICUS', impatto: 'CRITICO', componenti: ['picus'],
            iniziatoIl: '2026-12-04T09:00:00Z', risoltoIl: '2026-12-04T09:18:00Z', aggiornamenti: [],
            intervalli: [{ da: '2026-12-04T09:00:00Z', a: '2026-12-04T09:04:00Z' },
                { da: '2026-12-04T09:14:00Z', a: '2026-12-04T09:18:00Z' }] },
        // Rallentamento di 20 minuti e poi 4 minuti critici: l'episodio è critico, ma i minuti critici sono 4.
        { id: 'i4', titolo: 'Disservizio di PICUS', impatto: 'CRITICO', componenti: ['picus'],
            iniziatoIl: '2026-11-30T09:00:00Z', risoltoIl: '2026-11-30T09:34:00Z', aggiornamenti: [],
            intervalli: [{ da: '2026-11-30T09:00:00Z', a: '2026-11-30T09:20:00Z', impatto: 'MINORE' },
                { da: '2026-11-30T09:30:00Z', a: '2026-11-30T09:34:00Z', impatto: 'CRITICO' }] }
    ],
    manutenzioni: []
};

function ambiente(t) {
    const originali = ['document', 'window'].map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]);
    const documento = new Nodo('#document');
    documento.createElement = tag => new Nodo(tag);
    documento.createElementNS = (_, tag) => new Nodo(tag);
    Object.defineProperty(globalThis, 'document', { configurable: true, writable: true, value: documento });
    Object.defineProperty(globalThis, 'window', { configurable: true, writable: true, value: { innerHeight: 640 } });
    t.after(() => {
        for (const [nome, originale] of originali) {
            if (originale) Object.defineProperty(globalThis, nome, originale);
            else delete globalThis[nome];
        }
    });
    const pagina = Object.fromEntries(['riepilogo', 'riepilogoTesto', 'riepilogoOrario', 'avviso', 'servizi', 'incidenti',
        'manutenzioni', 'storico'].map(nome => [nome, new Nodo('div')]));
    disegna(pagina, DATI, ADESSO);
    collegaGiorni(pagina, documento);
    return { pagina, documento };
}

const barra = (pagina, giorno) => pagina.servizi.querySelector(`[data-servizio="picus"][data-giorno="${giorno}"]`);
const scheda = pagina => pagina.servizi.querySelector('.scheda-giorno');
const clic = (pagina, bersaglio) => pagina.servizi.dispatchEvent({ type: 'click', target: bersaglio });
const tasto = (nodo, key, target) => {
    let annullato = false;
    nodo.dispatchEvent({ type: 'keydown', key, target, preventDefault: () => { annullato = true; } });
    return annullato;
};

test('il clic su una barra apre la scheda del giorno con eventi e durata, un secondo clic la chiude', t => {
    const { pagina } = ambiente(t);
    const primo = barra(pagina, '2026-12-01');
    clic(pagina, primo);

    assert.equal(primo.getAttribute('aria-expanded'), 'true');
    assert.equal(primo.getAttribute('aria-describedby'), 'dettaglio-picus');
    assert.equal(scheda(pagina).hidden, false);
    assert.match(scheda(pagina).textContent, /Accesso lento1 h/);
    assert.doesNotMatch(scheda(pagina).textContent, /rilevanti e critici/);
    assert.ok(scheda(pagina).style['--posizione'].endsWith('%'));
    assert.equal(scheda(pagina).classList.contains('sopra'), true, 'senza spazio sotto la scheda si apre sopra');

    clic(pagina, primo);
    assert.equal(primo.getAttribute('aria-expanded'), 'false');
    assert.equal(scheda(pagina).hidden, true);
    assert.equal(pagina.giornoAperto, null);
});

test('la scheda indica la durata dei disservizi rilevanti e, nei giorni senza eventi, che non ci sono problemi', t => {
    const { pagina } = ambiente(t);
    clic(pagina, barra(pagina, '2026-12-02'));
    assert.match(scheda(pagina).textContent, /Durata dei disservizi rilevanti e critici · 20 min/);
    assert.match(scheda(pagina).textContent, /Eventi correlati/);

    clic(pagina, barra(pagina, '2026-12-03'));
    assert.match(scheda(pagina).textContent, /Nessun problema segnalato in questo giorno\./);
});

test('i pulsanti della scheda passano al giorno vicino e tengono il focus sul comando usato', t => {
    const { pagina, documento } = ambiente(t);
    clic(pagina, barra(pagina, '2026-12-02'));
    const successivo = scheda(pagina).querySelector('[data-verso="successivo"]');
    clic(pagina, successivo);

    assert.equal(pagina.giornoAperto.barra, barra(pagina, '2026-12-03'));
    assert.equal(barra(pagina, '2026-12-02').getAttribute('aria-expanded'), 'false');
    assert.equal(documento.activeElement.dataset.verso, 'successivo');

    const ultimo = pagina.servizi.querySelector('.giorni').lastElementChild;
    clic(pagina, ultimo);
    const fermo = scheda(pagina).querySelector('[data-verso="successivo"]');
    assert.equal(fermo.disabled, true, 'dopo oggi non ci sono giorni');
    clic(pagina, fermo);
    assert.equal(pagina.giornoAperto.barra, ultimo);
});

test('le frecce, Inizio e Fine spostano il focus tra le barre e, con la scheda aperta, la scheda segue', t => {
    const { pagina, documento } = ambiente(t);
    const giorni = pagina.servizi.querySelector('.giorni');
    const dicembre = barra(pagina, '2026-12-02');

    assert.equal(tasto(pagina.servizi, 'ArrowLeft', dicembre), true);
    assert.equal(documento.activeElement, barra(pagina, '2026-12-01'));
    assert.equal(pagina.giornoAperto ?? null, null, 'senza scheda aperta si sposta solo il focus');

    clic(pagina, dicembre);
    tasto(pagina.servizi, 'ArrowRight', dicembre);
    assert.equal(pagina.giornoAperto.barra, barra(pagina, '2026-12-03'));
    tasto(pagina.servizi, 'Home', dicembre);
    assert.equal(pagina.giornoAperto.barra, giorni.firstElementChild);
    tasto(pagina.servizi, 'End', dicembre);
    assert.equal(pagina.giornoAperto.barra, giorni.lastElementChild);

    assert.equal(tasto(pagina.servizi, 'Enter', dicembre), false, 'gli altri tasti restano al browser');
    assert.equal(tasto(pagina.servizi, 'ArrowRight', giorni.lastElementChild), true);
    assert.equal(pagina.giornoAperto.barra, giorni.lastElementChild, 'oltre l\'ultimo giorno non si va');
    assert.equal(tasto(pagina.servizi, 'ArrowLeft', new Nodo('p')), false, 'fuori dalle barre non succede nulla');
});

test('Esc e un clic fuori dal grafico chiudono la scheda; dentro il grafico resta aperta', t => {
    const { pagina, documento } = ambiente(t);
    const giorno = barra(pagina, '2026-12-01');
    clic(pagina, giorno);
    documento.dispatchEvent({ type: 'pointerdown', target: scheda(pagina) });
    assert.equal(pagina.giornoAperto.barra, giorno);

    tasto(documento, 'Escape');
    assert.equal(pagina.giornoAperto, null);
    assert.equal(documento.activeElement, giorno);
    tasto(documento, 'Escape');
    assert.equal(pagina.giornoAperto, null);

    clic(pagina, giorno);
    documento.dispatchEvent({ type: 'focusin', target: new Nodo('a') });
    assert.equal(pagina.giornoAperto, null);
    clic(pagina, new Nodo('p'));
    assert.equal(pagina.giornoAperto, null, 'un clic che non cade su una barra non apre nulla');
});

test('dopo un nuovo disegno tornano il focus e la scheda aperta sullo stesso giorno', t => {
    const { pagina, documento } = ambiente(t);
    const prima = barra(pagina, '2026-12-02');
    clic(pagina, prima);
    documento.activeElement = prima;
    disegna(pagina, DATI, ADESSO);

    const dopo = barra(pagina, '2026-12-02');
    assert.notEqual(dopo, prima);
    assert.equal(pagina.giornoAperto.barra, dopo);
    assert.equal(dopo.getAttribute('aria-expanded'), 'true');
    assert.equal(documento.activeElement, dopo);

    const comando = scheda(pagina).querySelector('[data-verso="precedente"]');
    documento.activeElement = comando;
    disegna(pagina, DATI, ADESSO);
    assert.equal(documento.activeElement.dataset.verso, 'precedente', 'il focus torna sul comando della scheda');
});

test('un episodio riaperto conta solo i suoi intervalli: 8 minuti e barra ambra nel riepilogo e nella scheda', t => {
    const { pagina } = ambiente(t);
    const giorno = barra(pagina, '2026-12-04');
    assert.equal(giorno.dataset.tono, 'attenzione');
    assert.match(giorno.getAttribute('aria-label'), /· 8 min$/);

    clic(pagina, giorno);
    assert.match(scheda(pagina).textContent, /Durata dei disservizi rilevanti e critici · 8 min/);
    assert.match(scheda(pagina).textContent, /Disservizio di PICUS8 min/);
    assert.doesNotMatch(scheda(pagina).textContent, /18 min/);
});

test('i minuti di rallentamento di un episodio poi aggravato non contano verso il rosso', t => {
    const { pagina } = ambiente(t);
    const giorno = barra(pagina, '2026-11-30');
    assert.equal(giorno.dataset.tono, 'attenzione');
    assert.match(giorno.getAttribute('aria-label'), /· 4 min$/);

    clic(pagina, giorno);
    assert.match(scheda(pagina).textContent, /Durata dei disservizi rilevanti e critici · 4 min/);
    assert.match(scheda(pagina).textContent, /Disservizio di PICUS24 min/, "l'episodio dura 24 minuti in tutto");
});
