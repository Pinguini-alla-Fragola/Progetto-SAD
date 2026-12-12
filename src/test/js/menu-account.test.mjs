/**
 * Menu dell'account: tema e aspetto si vedono subito su <html>, si salvano sempre in coppia, uno alla volta e solo
 * l'ultima scelta in attesa; se l'ultimo salvataggio non riesce tornano tema, aspetto e voci salvati prima.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { prossimoGiro } from './supporto/ambiente.mjs';
import { collegaInterfaccia, collegaMenuAccount } from '../../main/resources/static/js/menu-account.js';

/** Salvataggio che il test conclude quando vuole, per simulare un server lento. */
function salvataggiInSospeso() {
    const chiamate = [];
    const salva = scelta => new Promise((risolvi, rifiuta) => chiamate.push({ scelta, risolvi, rifiuta }));
    return { chiamate, salva };
}

function voce(scelta, valore, selezionata) {
    const campo = new NodoFinto('input');
    campo.dataset.scelta = scelta;
    campo.value = valore;
    campo.checked = selezionata;
    return campo;
}

/** Il gruppo del menu con le voci di tema e aspetto, <html> con la scelta salvata e la riga dell'esito. */
function menu({ tema = 'PINGUINI_ALLA_FRAGOLA', aspetto = 'CHIARO' } = {}) {
    const radice = new NodoFinto('html');
    Object.assign(radice.dataset, { tema, aspetto });
    const gruppo = new NodoFinto('div');
    gruppo.dataset.interfaccia = '';
    const voci = {};
    for (const codice of ['PINGUINI_ALLA_FRAGOLA', 'BANCO_ALIMENTARE']) {
        voci[codice] = voce('tema', codice, codice === tema);
    }
    for (const codice of ['CHIARO', 'SCURO', 'AUTOMATICO']) {
        voci[codice] = voce('aspetto', codice, codice === aspetto);
    }
    gruppo.append(...Object.values(voci));
    const esito = new NodoFinto('p');
    return { radice, gruppo, voci, esito };
}

/** L'utente sceglie una voce: il browser la seleziona e avvisa il gruppo. */
function scegli({ gruppo, voci }, codice) {
    const scelta = voci[codice];
    for (const altra of Object.values(voci)) {
        if (altra.dataset.scelta === scelta.dataset.scelta) altra.checked = altra === scelta;
    }
    gruppo.dispatchEvent({ type: 'change', target: scelta });
}

const selezionate = ({ voci }) => Object.values(voci).filter(v => v.checked).map(v => v.value);

test('la scelta si vede subito su <html> e il server riceve tema e aspetto insieme', async () => {
    const pagina = menu();
    const salvate = [];
    collegaInterfaccia(pagina.gruppo, pagina.radice, pagina.esito, async scelta => { salvate.push(scelta); });

    scegli(pagina, 'SCURO');
    assert.equal(pagina.radice.dataset.aspetto, 'SCURO');
    assert.equal(pagina.radice.dataset.tema, 'PINGUINI_ALLA_FRAGOLA');
    scegli(pagina, 'BANCO_ALIMENTARE');
    assert.equal(pagina.radice.dataset.tema, 'BANCO_ALIMENTARE');
    await prossimoGiro();

    assert.deepEqual(salvate, [
        { tema: 'PINGUINI_ALLA_FRAGOLA', aspetto: 'SCURO' },
        { tema: 'BANCO_ALIMENTARE', aspetto: 'SCURO' }
    ]);
    assert.equal(pagina.esito.textContent, '');
});

test('mentre un salvataggio è in corso si salva poi solo l’ultima scelta, nell’ordine dell’utente', async () => {
    const pagina = menu();
    const { chiamate, salva } = salvataggiInSospeso();
    collegaInterfaccia(pagina.gruppo, pagina.radice, pagina.esito, salva);

    scegli(pagina, 'SCURO');
    scegli(pagina, 'BANCO_ALIMENTARE');
    scegli(pagina, 'AUTOMATICO');
    assert.equal(chiamate.length, 1, 'un salvataggio alla volta');
    assert.deepEqual({ ...pagina.radice.dataset }, { tema: 'BANCO_ALIMENTARE', aspetto: 'AUTOMATICO' });

    chiamate[0].risolvi();
    await prossimoGiro();
    assert.deepEqual(chiamate.map(c => c.scelta), [
        { tema: 'PINGUINI_ALLA_FRAGOLA', aspetto: 'SCURO' },
        { tema: 'BANCO_ALIMENTARE', aspetto: 'AUTOMATICO' }
    ]);
    chiamate[1].risolvi();
    await prossimoGiro();
    assert.equal(chiamate.length, 2);
});

test('se l’ultima scelta non si salva tornano tema, aspetto e voci salvati prima, con il motivo', async () => {
    const pagina = menu({ tema: 'BANCO_ALIMENTARE', aspetto: 'CHIARO' });
    const { chiamate, salva } = salvataggiInSospeso();
    collegaInterfaccia(pagina.gruppo, pagina.radice, pagina.esito, salva);

    scegli(pagina, 'SCURO');
    chiamate[0].risolvi();
    await prossimoGiro();
    scegli(pagina, 'PINGUINI_ALLA_FRAGOLA');
    scegli(pagina, 'AUTOMATICO');
    chiamate[1].rifiuta(new Error('Errore del server.'));
    await prossimoGiro();
    assert.deepEqual({ ...pagina.radice.dataset }, { tema: 'PINGUINI_ALLA_FRAGOLA', aspetto: 'AUTOMATICO' },
        'resta la scelta più recente, ancora da salvare');
    assert.deepEqual(chiamate[2].scelta, { tema: 'PINGUINI_ALLA_FRAGOLA', aspetto: 'AUTOMATICO' });
    chiamate[2].rifiuta(new Error('Connessione assente.'));
    await prossimoGiro();

    assert.deepEqual({ ...pagina.radice.dataset }, { tema: 'BANCO_ALIMENTARE', aspetto: 'SCURO' });
    assert.deepEqual(selezionate(pagina), ['BANCO_ALIMENTARE', 'SCURO']);
    assert.equal(pagina.esito.textContent, 'Scelta non salvata. Connessione assente.');

    scegli(pagina, 'CHIARO');
    assert.equal(pagina.esito.textContent, '', 'una nuova scelta toglie il messaggio');
});

test('un salvataggio non riuscito seguito da una scelta più recente non riporta indietro nulla', async () => {
    const pagina = menu();
    const { chiamate, salva } = salvataggiInSospeso();
    collegaInterfaccia(pagina.gruppo, pagina.radice, pagina.esito, salva);

    scegli(pagina, 'SCURO');
    scegli(pagina, 'BANCO_ALIMENTARE');
    chiamate[0].rifiuta(new Error('Errore del server.'));
    await prossimoGiro();
    chiamate[1].risolvi();
    await prossimoGiro();

    assert.deepEqual({ ...pagina.radice.dataset }, { tema: 'BANCO_ALIMENTARE', aspetto: 'SCURO' });
    assert.deepEqual(selezionate(pagina), ['BANCO_ALIMENTARE', 'SCURO']);
    assert.equal(pagina.esito.textContent, '');
});

test('un cambiamento fuori dalle voci di tema e aspetto non cambia la pagina e non salva', async () => {
    const pagina = menu();
    let salvataggi = 0;
    collegaInterfaccia(pagina.gruppo, pagina.radice, pagina.esito, async () => { salvataggi += 1; });

    const estraneo = new NodoFinto('input');
    estraneo.value = 'SCURO';
    pagina.gruppo.dispatchEvent({ type: 'change', target: estraneo });
    const conNomeIgnoto = voce('lingua', 'en', true);
    pagina.gruppo.dispatchEvent({ type: 'change', target: conNomeIgnoto });
    await prossimoGiro();

    assert.equal(salvataggi, 0);
    assert.deepEqual({ ...pagina.radice.dataset }, { tema: 'PINGUINI_ALLA_FRAGOLA', aspetto: 'CHIARO' });
});

test('il menu della testata collega le scelte dell’interfaccia; una pagina senza menu resta com’è', async () => {
    const pagina = menu();
    const pannello = new NodoFinto('div', { id: 'menu-account' });
    pannello.ownerDocument = { querySelector: () => null };
    const uscita = new NodoFinto('button');
    uscita.dataset.esci = '';
    pagina.esito.dataset.esitoMenu = '';
    pannello.append(pagina.gruppo, pagina.esito, uscita);
    const doc = {
        documentElement: pagina.radice,
        getElementById: id => (id === pannello.id ? pannello : null),
        querySelectorAll: () => []
    };
    const salvate = [];

    collegaMenuAccount(doc, { salva: async scelta => { salvate.push(scelta); }, esci: async () => {}, finestra: {} });
    scegli(pagina, 'AUTOMATICO');
    await prossimoGiro();
    assert.deepEqual(salvate, [{ tema: 'PINGUINI_ALLA_FRAGOLA', aspetto: 'AUTOMATICO' }]);

    assert.doesNotThrow(() => collegaMenuAccount({ getElementById: () => null }, { finestra: {} }));
});
