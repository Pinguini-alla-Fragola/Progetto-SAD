/**
 * Menu dell'account: tema e aspetto si vedono subito su <html>, si salvano sempre in coppia, uno alla volta e solo
 * l'ultima scelta in attesa; se l'ultimo salvataggio non riesce tornano tema, aspetto e voci salvati prima.
 * Esci si disattiva mentre l'uscita è in corso e, se non riesce, mostra il motivo; una foto dell'OPT che non si
 * carica lascia il posto alle iniziali (#378, criteri 1, 4 e 7).
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { prossimoGiro, rispostaInSospeso } from './supporto/ambiente.mjs';
import { API_TEMA, collegaInterfaccia, collegaMenuAccount } from '../../main/resources/static/js/menu-account.js';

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

/** La testata con il pannello del menu: gruppo di tema e aspetto, riga dell'esito e pulsante Esci. */
function testata(pagina = menu(), foto = []) {
    const pannello = new NodoFinto('div', { id: 'menu-account' });
    pannello.ownerDocument = { querySelector: () => null };
    const uscita = new NodoFinto('button');
    uscita.dataset.esci = '';
    pagina.esito.dataset.esitoMenu = '';
    pannello.append(pagina.gruppo, pagina.esito, uscita);
    const documento = {
        documentElement: pagina.radice,
        getElementById: id => (id === pannello.id ? pannello : null),
        querySelectorAll: selettore => (selettore.includes('data-foto-account') ? foto : [])
    };
    return { ...pagina, uscita, documento };
}

test('il menu della testata collega le scelte dell’interfaccia; una pagina senza menu resta com’è', async () => {
    const pagina = testata();
    const salvate = [];

    collegaMenuAccount(pagina.documento, {
        salva: async scelta => { salvate.push(scelta); }, esci: async () => {}, finestra: {}
    });
    scegli(pagina, 'AUTOMATICO');
    await prossimoGiro();
    assert.deepEqual(salvate, [{ tema: 'PINGUINI_ALLA_FRAGOLA', aspetto: 'AUTOMATICO' }]);

    assert.doesNotThrow(() => collegaMenuAccount({ getElementById: () => null }, { finestra: {} }));
});

test('l’API del menu è quella dell’account della sessione, senza identificativi nel percorso', () => {
    assert.equal(API_TEMA, '/api/account/tema');
    assert.doesNotMatch(API_TEMA, /[0-9a-f]{8}-[0-9a-f]{4}/i);
});

test('scegliere di nuovo la voce già selezionata salva la stessa coppia, senza cambiare la pagina', async () => {
    const pagina = menu({ tema: 'BANCO_ALIMENTARE', aspetto: 'SCURO' });
    const salvate = [];
    collegaInterfaccia(pagina.gruppo, pagina.radice, pagina.esito, async scelta => { salvate.push(scelta); });

    scegli(pagina, 'SCURO');
    await prossimoGiro();

    assert.deepEqual(salvate, [{ tema: 'BANCO_ALIMENTARE', aspetto: 'SCURO' }]);
    assert.deepEqual({ ...pagina.radice.dataset }, { tema: 'BANCO_ALIMENTARE', aspetto: 'SCURO' });
});

test('un rifiuto del server per un valore sconosciuto riporta la scelta salvata con il suo messaggio', async () => {
    const pagina = menu();
    pagina.voci.VERDE = voce('tema', 'VERDE', false);
    pagina.gruppo.append(pagina.voci.VERDE);
    collegaInterfaccia(pagina.gruppo, pagina.radice, pagina.esito, async () => {
        throw new Error('Scegli uno dei temi disponibili.');
    });

    scegli(pagina, 'VERDE');
    assert.equal(pagina.radice.dataset.tema, 'VERDE', 'la scelta si vede subito, prima della risposta');
    await prossimoGiro();

    assert.equal(pagina.radice.dataset.tema, 'PINGUINI_ALLA_FRAGOLA');
    assert.deepEqual(selezionate(pagina), ['PINGUINI_ALLA_FRAGOLA', 'CHIARO']);
    assert.equal(pagina.esito.textContent, 'Scelta non salvata. Scegli uno dei temi disponibili.');
});

test('Esci si disattiva subito e chiede l’uscita una volta sola', async () => {
    const pagina = testata();
    const uscita = rispostaInSospeso();
    let uscite = 0;
    collegaMenuAccount(pagina.documento, {
        salva: async () => {}, finestra: {}, esci: () => { uscite += 1; return uscita.risposta; }
    });

    const clic = pagina.uscita.dispatch('click');
    assert.equal(pagina.uscita.disabled, true);
    assert.equal(uscite, 1);
    assert.equal(pagina.esito.textContent, '');
    uscita.consegna();
    await clic;
});

test('se l’uscita non riesce il motivo compare nel menu e si può riprovare', async () => {
    const pagina = testata();
    pagina.esito.textContent = 'Scelta non salvata. motivo precedente';
    let tentativi = 0;
    collegaMenuAccount(pagina.documento, {
        salva: async () => {}, finestra: {},
        esci: async () => {
            tentativi += 1;
            if (tentativi === 1) throw new Error('Operazione non riuscita. Riprova tra poco.');
        }
    });

    await pagina.uscita.dispatch('click');
    assert.equal(pagina.esito.textContent, 'Operazione non riuscita. Riprova tra poco.');
    assert.equal(pagina.uscita.disabled, false);

    await pagina.uscita.dispatch('click');
    assert.equal(tentativi, 2);
    assert.equal(pagina.esito.textContent, '', 'un nuovo tentativo cancella il motivo precedente');
});

function foto({ completa, larghezza }) {
    const immagine = new NodoFinto('img');
    immagine.complete = completa;
    immagine.naturalWidth = larghezza;
    return immagine;
}

test('una foto dell’OPT caricata resta visibile, una non caricabile lascia il posto alle iniziali', () => {
    const buona = foto({ completa: true, larghezza: 80 });
    const rotta = foto({ completa: true, larghezza: 0 });
    const inCarico = foto({ completa: false, larghezza: 0 });

    collegaMenuAccount(testata(menu(), [buona, rotta, inCarico]).documento, { salva: async () => {}, finestra: {} });

    assert.equal(buona.hidden, false);
    assert.equal(rotta.hidden, true);
    assert.equal(inCarico.hidden, false, 'una foto ancora in caricamento non si nasconde in anticipo');
    inCarico.complete = true;
    inCarico.dispatchEvent({ type: 'error' });
    assert.equal(inCarico.hidden, true);
});
