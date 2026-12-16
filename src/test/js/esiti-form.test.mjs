/*
 * Messaggi d'errore: il testo del server quando ha risposto, altrimenti un solo testo di rete, con il consiglio di
 * chi chiama. «Connessione interrotta» si scrive solo in esiti-form.js.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readdirSync, readFileSync } from 'node:fs';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';
import { messaggioErrore, messaggioRete, mostraSchedaDelPrimoErrore } from '../../main/resources/static/js/esiti-form.js';

const JS = new URL('../../main/resources/static/js/', import.meta.url);

test('senza risposta del server: il consiglio di chi chiama dopo «Connessione interrotta.», o il testo generico', () => {
    const rete = new TypeError('Failed to fetch');
    assert.equal(messaggioErrore(rete, { rete: 'Riprova a caricare l’elenco.' }),
        'Connessione interrotta. Riprova a caricare l’elenco.');
    assert.equal(messaggioErrore(rete), 'Connessione non disponibile. Riprova tra poco.');
    assert.equal(messaggioErrore(rete, { ripiego: 'Catalogo non caricato.' }), 'Catalogo non caricato.');
    assert.equal(messaggioRete('Ricarica la pagina.'), 'Connessione interrotta. Ricarica la pagina.');
    assert.equal(messaggioRete(), 'Connessione non disponibile. Riprova tra poco.');
});

test('con la risposta del server, o con campi da segnalare, vale il testo dell’errore', () => {
    const conflitto = new ErroreHttp(409, { messaggio: 'Già confermata' });
    assert.equal(messaggioErrore(conflitto, { rete: 'Riprova.' }), conflitto.message);
    assert.equal(messaggioErrore(conflitto, { preferisciServerSu409: true }), 'Già confermata');
    assert.equal(messaggioErrore({ stato: 503, message: 'Servizio non disponibile' }, { rete: 'Riprova.' }),
        'Servizio non disponibile');
    assert.equal(messaggioErrore({ campi: { data: 'obbligatoria' }, message: 'Controlla i campi' }, { rete: 'Riprova.' }),
        'Controlla i campi');
});

test('«Connessione interrotta» compare solo in esiti-form.js: gli altri moduli passano il loro consiglio', () => {
    const conTesto = readdirSync(JS).filter(nome => nome.endsWith('.js'))
        .filter(nome => readFileSync(new URL(nome, JS), 'utf8').includes('Connessione interrotta'));
    assert.deepEqual(conTesto, ['esiti-form.js']);
});

test('un errore sotto un campo non si ripete nell’esito del modulo; un errore senza campo resta accanto al pulsante', async t => {
    const { NodoFinto } = await import('./supporto/dom-finto.mjs');
    const { sostituisciGlobali } = await import('./supporto/ambiente.mjs');
    const { mostraErroriForm } = await import('../../main/resources/static/js/esiti-form.js');
    sostituisciGlobali(t, { document: { createElement: tag => new NodoFinto(tag) } });
    const duplicato = 'Esiste già una misura con questo codice';
    const etichetta = new NodoFinto('label');
    const codice = Object.assign(new NodoFinto('input'), { name: 'codice' });
    etichetta.append(codice);
    const esito = new NodoFinto('p', { classe: 'picus-esito picus-errore' });
    esito.textContent = duplicato;
    const altro = new NodoFinto('p', { classe: 'picus-esito' });
    altro.textContent = 'Salvataggio non riuscito.';
    const form = new NodoFinto('form');
    form.append(etichetta, esito, altro);
    form.elements = { namedItem: nome => (nome === 'codice' ? codice : null) };

    assert.equal(mostraErroriForm(form, { codice: duplicato }), true);
    assert.equal(codice.getAttribute('aria-invalid'), 'true');
    assert.equal(etichetta.children.at(-1).textContent, duplicato);
    assert.equal(etichetta.children.at(-1).className, 'picus-errore errore-campo');
    assert.equal(esito.textContent, '', 'lo stesso testo non resta accanto al pulsante');
    assert.equal(esito.classList.contains('picus-errore'), false);
    assert.equal(altro.textContent, 'Salvataggio non riuscito.', 'un esito diverso resta');
    assert.equal(mostraErroriForm(form, {}), false);
});

test('un errore in una scheda nascosta del profilo apre quella scheda, uno in quella aperta non cambia scheda', () => {
    const premute = [];
    const scheda = { id: 'profilo-referente', hidden: true };
    const campo = { closest: selettore => (selettore === '[role="tabpanel"]' ? scheda : null) };
    const form = { querySelector: selettore => (selettore === '[aria-invalid="true"]' ? campo : null) };
    const doc = {
        querySelector: selettore => (selettore === '[role="tab"][aria-controls="profilo-referente"]'
            ? { click: () => premute.push(selettore) } : null)
    };

    mostraSchedaDelPrimoErrore(form, doc);
    assert.equal(premute.length, 1);

    scheda.hidden = false;
    mostraSchedaDelPrimoErrore(form, doc);
    assert.equal(premute.length, 1, 'scheda già aperta: nessun clic');

    mostraSchedaDelPrimoErrore({ querySelector: () => null }, doc);
    assert.equal(premute.length, 1, 'nessun errore: nessun clic');
});

test('esito: rosso per un errore, verde per una conferma, testo semplice per un avviso neutro; l’attesa si chiude', async t => {
    const { NodoFinto } = await import('./supporto/dom-finto.mjs');
    const { sostituisciGlobali } = await import('./supporto/ambiente.mjs');
    const { mostraAttesa, mostraEsito } = await import('../../main/resources/static/js/esiti-form.js');
    sostituisciGlobali(t, { document: { createElement: tag => new NodoFinto(tag) } });
    const esito = new NodoFinto('p', { classe: 'picus-esito' });
    const classi = () => ['picus-errore', 'picus-riuscito'].filter(c => esito.classList.contains(c));

    mostraAttesa(esito, 'Caricamento');
    assert.equal(esito.getAttribute('aria-busy'), 'true');
    mostraEsito(esito, 'Misura creata.');
    assert.deepEqual([classi(), esito.getAttribute('aria-busy')], [['picus-riuscito'], null]);
    mostraEsito(esito, 'Non salvato. Riprova.', { errore: true });
    assert.deepEqual(classi(), ['picus-errore']);
    mostraEsito(esito, 'Operazione annullata.', { neutro: true });
    assert.deepEqual([classi(), esito.textContent], [[], 'Operazione annullata.']);
});
