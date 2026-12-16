/**
 * Logs › «Assistenti collegati» delle impostazioni del Banco: la tabella con permessi e ultimo uso (in evidenza chi si
 * scollega da solo entro una settimana), i filtri mandati al server con le scelte prese dai dati, «Operazioni» che
 * apre il registro sull'account e «Scollega» con la seconda conferma nella riga.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiGiri, sostituisciGlobali } from './supporto/ambiente.mjs';
import { conEventi } from './supporto/documento-eventi.mjs';
import { EVENTI, ascolta, pubblica } from '../../main/resources/static/js/eventi-area.js';
import {
    initAssistentiCollegatiBanco, parametriCollegati, riepilogoCollegati, scadeAPresto
} from '../../main/resources/static/js/assistenti-collegati-banco.js';

const BASE = '/api/assistenti/impostazioni/collegamenti';
const ADESSO = Date.parse('2026-12-14T17:20:00Z');

class Nodo extends NodoFinto {
    closest(selettore) {
        for (let nodo = this; nodo; nodo = nodo.parentElement) if (nodo.matches?.(selettore)) return nodo;
        return null;
    }
}

const nodo = (tag, id, campi = {}) => Object.assign(new Nodo(tag, { id }), campi);

const collegamento = (campi = {}) => ({
    id: 'k1', account: { id: 7, nome: 'Organizzazione di Prova' }, ruolo: 'OPT',
    assistente: { nome: 'Assistente Esempio', host: 'assistente.example' },
    permessi: ['Legge', 'Prepara azioni'], azioni: true, collegatoIl: '2026-12-02T09:00:00Z',
    ultimoUsoIl: '2026-12-14T17:14:00Z', scadeIl: '2027-03-14T17:14:00Z', ...campi
});

function pagina(t, { collegamenti = [collegamento()], errori = {} } = {}) {
    const impostazioni = nodo('section', 'impostazioni');
    const pannello = nodo('section', 'impostazioni-assistenti-collegati', { hidden: true });
    const campi = {
        testo: nodo('input', null, { name: 'testo', value: '' }),
        ruolo: nodo('select', null, { name: 'ruolo', value: '' }),
        assistente: nodo('select', null, { name: 'assistente', value: '' })
    };
    const form = nodo('form', 'collegati-filtri');
    form.append(...Object.values(campi));
    form.elements = { namedItem: nome => campi[nome] ?? null };
    const tabella = nodo('table', 'collegati-tabella', { hidden: true });
    const righe = nodo('tbody', 'collegati-righe');
    tabella.append(righe);
    const schedaRegistro = nodo('button', 'impostazioni-tab-registro');
    let registroAperto = 0;
    schedaRegistro.click = () => { registroAperto += 1; };
    const nodi = [impostazioni, pannello, form, tabella, righe, schedaRegistro, nodo('p', 'collegati-riepilogo'),
        nodo('div', 'collegati-problema', { hidden: true }), nodo('p', 'collegati-esito')];
    const perId = new Map(nodi.map(n => [n.id, n]));
    const documento = conEventi({
        getElementById: id => perId.get(id) ?? null,
        createElement: tag => new Nodo(tag),
        createTextNode: testo => String(testo),
        body: new Nodo('body'),
        activeElement: null
    });
    sostituisciGlobali(t, { document: documento });
    const chiamate = [];
    let elenco = structuredClone(collegamenti);
    const avvio = initAssistentiCollegatiBanco({
        documento,
        segui: () => () => {},
        adesso: () => ADESSO,
        chiama: async (url, opzioni = {}) => {
            const metodo = opzioni.method ?? 'GET';
            chiamate.push({ url, metodo, sblocco: opzioni.sblocco });
            if (errori[url]) throw errori[url];
            if (metodo === 'DELETE') {
                elenco = elenco.filter(({ id }) => `${BASE}/${id}` !== url);
                return null;
            }
            const perAssistente = {};
            for (const { assistente } of elenco) perAssistente[assistente.host] = (perAssistente[assistente.host] ?? 0) + 1;
            return { collegamenti: structuredClone(elenco), perRuolo: { BANCO: 0, OPT: elenco.length, OPERATORE: 0 }, perAssistente };
        }
    });
    const byId = id => perId.get(id);
    return {
        byId, campi, form, righe, chiamate, documento, avvio, registroAperto: () => registroAperto,
        mostra: async () => {
            pannello.hidden = false;
            pubblica(EVENTI.SCHEDA_MOSTRATA, { pannello }, documento);
            await attendiGiri(5);
        },
        clic: async pulsante => {
            await pulsante.dispatch('click', { target: pulsante });
            await attendiGiri(5);
        },
        cambia: async (nome, valore) => {
            campi[nome].value = valore;
            await form.dispatch('change', { target: campi[nome] });
            await attendiGiri(5);
        }
    };
}

const pulsanteDi = (riga, testo) => riga.querySelectorAll('button').find(b => b.textContent === testo);

test('parametri, riepilogo e preavviso dello scollegamento automatico', () => {
    assert.equal(parametriCollegati({ testo: '  prova ', ruolo: 'OPT', assistente: '' }).toString(), 'testo=prova&ruolo=OPT');
    assert.equal(parametriCollegati().toString(), '');
    assert.equal(riepilogoCollegati(1), '1 assistente collegato');
    assert.equal(riepilogoCollegati(6), '6 assistenti collegati');
    assert.equal(riepilogoCollegati(0), 'Nessun assistente collegato.');
    assert.equal(riepilogoCollegati(0, true), 'Nessun assistente collegato con questi filtri.');
    assert.equal(scadeAPresto({ scadeIl: '2026-12-20T17:00:00Z' }, ADESSO), true);
    assert.equal(scadeAPresto({ scadeIl: '2027-01-20T17:00:00Z' }, ADESSO), false);
});

test('la tabella si legge quando la scheda si vede, con una riga per collegamento', async t => {
    const p = pagina(t);
    await p.avvio;
    assert.deepEqual(p.chiamate, []);

    await p.mostra();
    assert.deepEqual(p.chiamate, [{ url: BASE, metodo: 'GET', sblocco: true }]);
    assert.equal(p.byId('collegati-tabella').hidden, false);
    assert.equal(p.byId('collegati-riepilogo').textContent, '1 assistente collegato');
    const [riga] = p.righe.children;
    const celle = riga.children.map(cella => cella.textContent);
    assert.equal(celle[0], 'Organizzazione di ProvaOPT');
    assert.equal(celle[1], 'Assistente Esempiodal 2 dicembre');
    assert.deepEqual(riga.querySelectorAll('.badge-stato').map(badge => badge.textContent), ['Legge', 'Prepara azioni']);
    assert.equal(celle[3], 'oggi alle 18:14');
    assert.equal(riga.querySelector('.uso-fermo'), null);
    // Le scelte del filtro sull'assistente vengono dai dati.
    assert.deepEqual(p.campi.assistente.children.map(opzione => [opzione.value, opzione.textContent]),
        [['', 'Tutti'], ['assistente.example', 'Assistente Esempio']]);
});

test('chi si scollega da solo entro una settimana è in evidenza; chi non l’ha mai usato lo dice', async t => {
    const p = pagina(t, { collegamenti: [collegamento({ ultimoUsoIl: null, scadeIl: '2026-12-20T09:00:00Z' })] });
    await p.avvio;
    await p.mostra();
    const ultimoUso = p.righe.children[0].children[3];
    assert.equal(ultimoUso.querySelector('.uso-fermo').textContent, 'mai usato');
    assert.equal(ultimoUso.querySelector('.picus-meta').textContent, 'si scollega da solo il 20 dicembre');
});

test('i filtri vanno al server e la scelta dell’assistente resta dopo la lettura', async t => {
    const p = pagina(t);
    await p.avvio;
    await p.mostra();

    await p.cambia('ruolo', 'BANCO');
    assert.deepEqual(p.chiamate.at(-1), { url: `${BASE}?ruolo=BANCO`, metodo: 'GET', sblocco: true });
    await p.cambia('assistente', 'assistente.example');
    assert.equal(p.chiamate.at(-1).url, `${BASE}?ruolo=BANCO&assistente=assistente.example`);
    assert.equal(p.campi.assistente.value, 'assistente.example', 'la scelta resta dopo la lettura');
});

test('«vedi chi» dalla scheda Assistenti AI imposta il ruolo prima della lettura', async t => {
    const p = pagina(t);
    await p.avvio;
    p.campi.testo.value = 'vecchia ricerca';
    pubblica(EVENTI.ASSISTENTI_COLLEGATI_RUOLO, { ruolo: 'OPERATORE' }, p.documento);
    await p.mostra();
    assert.equal(p.campi.testo.value, '');
    assert.equal(p.chiamate.at(-1).url, `${BASE}?ruolo=OPERATORE`);
});

test('«Operazioni» filtra il registro sull’account e ne apre la scheda', async t => {
    const p = pagina(t);
    const ricevuti = [];
    await p.avvio;
    await p.mostra();
    ascolta(EVENTI.REGISTRO_ACCOUNT, dettaglio => ricevuti.push(dettaglio), { documento: p.documento });

    await p.clic(pulsanteDi(p.righe.children[0], 'Operazioni'));
    assert.deepEqual(ricevuti.at(-1), { id: 7, nome: 'Organizzazione di Prova' });
    assert.equal(p.registroAperto(), 1);
});

test('«Scollega» chiede una seconda conferma nella riga, poi scollega', async t => {
    const p = pagina(t);
    await p.avvio;
    await p.mostra();
    const [riga] = p.righe.children;
    const scollega = pulsanteDi(riga, 'Scollega');

    await p.clic(scollega);
    assert.equal(scollega.textContent, 'Conferma: scollega');
    assert.equal(p.chiamate.filter(({ metodo }) => metodo === 'DELETE').length, 0);

    await p.clic(scollega);
    assert.deepEqual(p.chiamate.at(-1), { url: `${BASE}/k1`, metodo: 'DELETE', sblocco: true });
    assert.equal(riga.dataset.scollegato, '');
    assert.equal(riga.querySelector('.comandi').textContent, 'Scollegato adesso');
    assert.equal(p.byId('collegati-esito').textContent, '', 'la riga dice già «Scollegato adesso»');
});

test('se la lettura non riesce compaiono il motivo e «Riprova»', async t => {
    const p = pagina(t, { errori: { [BASE]: new TypeError('Failed to fetch') } });
    await p.avvio;
    await p.mostra();
    const problema = p.byId('collegati-problema');
    assert.equal(problema.hidden, false);
    assert.match(problema.textContent, /Riprova a caricare gli assistenti collegati/);
    assert.ok(pulsanteDi(problema, 'Riprova'));
});

test('il riepilogo esce dall’attesa dopo la lettura, dopo un errore e dopo «Riprova», con testo semplice', async t => {
    const errori = { [BASE]: new TypeError('Failed to fetch') };
    const p = pagina(t, { collegamenti: [], errori });
    const riepilogo = p.byId('collegati-riepilogo');
    await p.avvio;
    await p.mostra();
    assert.equal(riepilogo.getAttribute('aria-busy'), null, 'dopo l’errore il riepilogo non è più occupato');

    delete errori[BASE];
    await p.clic(pulsanteDi(p.byId('collegati-problema'), 'Riprova'));
    assert.equal(riepilogo.textContent, 'Nessun assistente collegato.');
    assert.equal(riepilogo.getAttribute('aria-busy'), null, 'dopo la lettura il riepilogo non è più occupato');
    assert.equal(riepilogo.classList.contains('picus-riuscito'), false, 'il conteggio non è una conferma');
});
