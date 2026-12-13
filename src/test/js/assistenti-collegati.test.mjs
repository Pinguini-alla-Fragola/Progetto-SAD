/**
 * Pagina «Assistenti AI» dell'account: copia dell'indirizzo da dare all'assistente (anche senza appunti) e
 * scollegamento con conferma, con la riga che sparisce e l'elenco vuoto che compare dopo l'ultima.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiGiri, sostituisciGlobali } from './supporto/ambiente.mjs';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';
import { avviaAssistenti, indirizzoCollegamento } from '../../main/resources/static/js/assistenti-collegati.js';

/** Nodo che risale ai genitori con closest, come nel browser. */
class Nodo extends NodoFinto {
    closest(selettore) {
        for (let nodo = this; nodo; nodo = nodo.parentElement) if (nodo.matches?.(selettore)) return nodo;
        return null;
    }
}

const nodo = (tag, attributi = {}, campi = {}) => {
    const creato = Object.assign(new Nodo(tag), campi);
    for (const [nome, valore] of Object.entries(attributi)) {
        if (nome === 'id') creato.id = valore;
        else creato.setAttribute(nome, valore);
    }
    return creato;
};

function riga(id, nome) {
    const voce = nodo('li', {}, { dataset: { collegamento: id } });
    const scollega = nodo('button', { 'data-scollega': '' }, { dataset: { nome } });
    voce.append(nodo('strong', {}, { textContent: nome }), scollega);
    return { voce, scollega };
}

/** La pagina come la scrive assistenti/collegati.html, con dialog e server simulati. */
function pagina(t, { collegati = [['c1', 'Assistente Uno']], conferma = true, risposta = null, appunti } = {}) {
    sostituisciGlobali(t, {
        document: { activeElement: null, createElement: tag => new Nodo(tag), createTextNode: testo => String(testo) }
    });
    const radice = nodo('main');
    const campo = nodo('input', { id: 'indirizzo-mcp' }, { value: 'https://picus.example/mcp' });
    let selezionato = false;
    campo.select = () => { selezionato = true; };
    const copia = nodo('button', { 'data-copia-indirizzo': '' });
    const esitoCopia = nodo('p', { 'data-copia-esito': '' });
    const elenco = nodo('ul', { 'data-assistenti-elenco': '' });
    const righe = collegati.map(([id, nome]) => riga(id, nome));
    elenco.append(...righe.map(({ voce }) => voce));
    const vuoto = nodo('p', { 'data-assistenti-vuoto': '' }, { hidden: collegati.length > 0 });
    const esito = nodo('p', { 'data-assistenti-esito': '' });
    radice.append(campo, copia, esitoCopia, elenco, vuoto, esito);
    const chiamate = [];
    const domande = [];
    avviaAssistenti({
        radice,
        appunti,
        conferma: async domanda => { domande.push(domanda); return conferma; },
        chiama: async (url, opzioni) => {
            chiamate.push({ url, ...opzioni });
            if (risposta) throw risposta;
            return null;
        }
    });
    const clic = async pulsante => {
        await elenco.dispatch('click', { target: pulsante });
        await attendiGiri(3);
    };
    return { radice, campo, copia, esitoCopia, elenco, righe, vuoto, esito, chiamate, domande, clic,
        selezionato: () => selezionato };
}

test('l’indirizzo dell’API di un collegamento codifica l’identificativo', () => {
    assert.equal(indirizzoCollegamento('ab/c d'), '/api/assistenti/collegamenti/ab%2Fc%20d');
});

test('«Scollega» chiede conferma con il nome; rinunciare non chiama il server', async t => {
    const p = pagina(t, { conferma: false });
    await p.clic(p.righe[0].scollega);

    assert.equal(p.domande.length, 1);
    assert.equal(p.domande[0].titolo, 'Scollegare Assistente Uno?');
    assert.equal(p.domande[0].azione, 'Scollega');
    assert.equal(p.domande[0].pericolo, true);
    assert.deepEqual(p.chiamate, []);
    assert.equal(p.elenco.children.length, 1);
});

test('confermato, lo scollegamento toglie la riga e, dopo l’ultima, mostra l’elenco vuoto', async t => {
    const p = pagina(t, { collegati: [['c1', 'Assistente Uno'], ['c2', 'Assistente Due']] });

    await p.clic(p.righe[0].scollega);
    assert.deepEqual(p.chiamate, [{ url: '/api/assistenti/collegamenti/c1', method: 'DELETE' }]);
    assert.equal(p.elenco.children.length, 1);
    assert.equal(p.vuoto.hidden, true, 'resta un assistente');
    assert.equal(p.esito.textContent, 'Assistente Uno è scollegato.');
    assert.equal(globalThis.document.activeElement, p.esito, 'il fuoco va all’esito, la riga non c’è più');

    await p.clic(p.righe[1].scollega);
    assert.equal(p.elenco.children.length, 0);
    assert.equal(p.vuoto.hidden, false);
    assert.equal(p.esito.textContent, 'Assistente Due è scollegato.');
});

test('se il server non scollega, la riga resta e il pulsante torna utilizzabile', async t => {
    const p = pagina(t, { risposta: new ErroreHttp(500, { messaggio: 'Errore interno' }) });
    await p.clic(p.righe[0].scollega);

    assert.equal(p.elenco.children.length, 1);
    assert.equal(p.righe[0].scollega.disabled, false);
    assert.equal(p.esito.textContent, 'Errore interno');
    assert.equal(p.esito.classList.contains('picus-errore'), true);
});

test('con la sessione scaduta l’esito offre di accedere di nuovo', async t => {
    const p = pagina(t, { risposta: new ErroreHttp(401, null) });
    await p.clic(p.righe[0].scollega);

    assert.match(p.esito.textContent, /La sessione è terminata/);
    assert.ok(p.esito.querySelector('a'), 'collegamento «Accedi di nuovo»');
});

test('«Copia» mette l’indirizzo negli appunti e lo dice per qualche secondo', async t => {
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const copiati = [];
    const p = pagina(t, { appunti: { writeText: async testo => { copiati.push(testo); } } });
    await p.copia.dispatch('click');

    assert.deepEqual(copiati, ['https://picus.example/mcp']);
    assert.equal(p.esitoCopia.textContent, 'Indirizzo copiato.');
    assert.equal(p.esitoCopia.classList.contains('picus-errore'), false);
    t.mock.timers.tick(4000);
    assert.equal(p.esitoCopia.textContent, '');
});

test('senza appunti l’indirizzo resta selezionato per la copia a mano', async t => {
    const p = pagina(t, { appunti: { writeText: async () => { throw new Error('negato'); } } });
    await p.copia.dispatch('click');

    assert.equal(p.selezionato(), true);
    assert.equal(globalThis.document.activeElement, p.campo);
    assert.match(p.esitoCopia.textContent, /copialo con la tastiera/);
    assert.equal(p.esitoCopia.classList.contains('picus-errore'), true);
});
