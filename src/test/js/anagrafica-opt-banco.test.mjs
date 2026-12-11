/**
 * Denominazione e comune di un'OPT nel dettaglio dell'account del Banco: modulo con i valori attuali, controlli prima
 * dell'invio, conferma solo quando cambia il comune ed esiti del server sui campi o accanto ai pulsanti.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { sostituisciGlobale } from './supporto/ambiente.mjs';
import {
    collegaModificaAnagrafica, confermaCambioComune, erroriAnagrafica, sezioneModificaAnagrafica
} from '../../main/resources/static/js/anagrafica-opt-banco.js';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';

const OPT = { id: 'opt-1', nome: 'OPT Alfa', ruolo: 'OPT', stato: 'ATTIVO', comune: 'Napoli', comuneCodice: 'napoli' };

/** Sezione costruita come nel dettaglio dell'account. */
function scheda(t, { conferma = () => true, chiamata, account = OPT } = {}) {
    sostituisciGlobale(t, 'document', { activeElement: null, createElement: tag => new NodoFinto(tag) });
    const radice = sezioneModificaAnagrafica(null);
    const apri = radice.querySelector('button[data-apri-modifica-anagrafica]');
    const modulo = radice.querySelector('#account-anagrafica-modulo');
    const nome = modulo.querySelector('input');
    const comune = modulo.querySelector('select');
    modulo.elements = { namedItem: campo => ({ nome, comune })[campo] ?? null };
    const pulsanti = modulo.querySelector('.form-submit');
    const annulla = modulo.querySelector('button[data-annulla-modifica-anagrafica]');
    const conferme = [];
    const cambi = [];
    const collegati = [];
    collegaModificaAnagrafica(radice, {
        accountAperto: () => account,
        conferma: dati => { conferme.push(dati); return conferma(dati); },
        dopoCambio: (id, esito) => cambi.push([id, esito]),
        chiamata,
        collegaComune: select => collegati.push(select)
    });
    const scegliComune = (codice, nomeComune) => {
        comune.value = codice;
        comune.selectedOptions = [Object.assign(new NodoFinto('option'), { dataset: { nome: nomeComune } })];
    };
    const invia = () => modulo.dispatch('submit');
    return { apri, modulo, nome, comune, pulsanti, annulla, conferme, cambi, collegati, scegliComune, invia };
}

const errori = nodo => nodo.querySelectorAll('.picus-errore').map(e => e.textContent);

test('controlli prima dell’invio: campi vuoti sul loro campo, valori uguali accanto ai pulsanti', () => {
    assert.deepEqual(erroriAnagrafica({ nome: ' ', comune: '' }, OPT),
        { nome: 'Indica la denominazione', comune: 'Scegli il comune della sede' });
    assert.deepEqual(erroriAnagrafica({ nome: ' OPT Alfa ', comune: 'napoli' }, OPT),
        { modulo: 'Denominazione e comune sono già questi.' });
    assert.equal(erroriAnagrafica({ nome: 'OPT Beta', comune: 'napoli' }, OPT), null);
});

test('la conferma del cambio di comune dice che la sede dell’organizzazione si cancella', () => {
    const dati = confermaCambioComune(OPT, 'Caserta');
    assert.equal(dati.titolo, 'Spostare OPT Alfa a Caserta?');
    assert.match(dati.testo, /sede indicata .* si cancella/);
    assert.equal(dati.azione, 'Cambia comune');
});

test('il comune diventa il campo con la ricerca: il menu a tendina delle altre scelte non lo prende', t => {
    const { comune } = scheda(t);

    assert.equal(comune.dataset.campoComune, '');
    assert.equal(comune.id, 'account-anagrafica-comune');
});

test('il modulo resta chiuso finché non si sceglie «Modifica», poi si apre con i valori attuali', async t => {
    const s = scheda(t, { chiamata: async () => assert.fail('nessuna richiesta') });
    assert.equal(s.modulo.hidden, true);
    assert.equal(s.collegati.length, 0, 'il campo con ricerca nasce alla prima apertura');

    await s.apri.dispatch('click');

    assert.equal(s.modulo.hidden, false);
    assert.equal(s.nome.value, 'OPT Alfa');
    assert.equal(s.comune.value, 'napoli');
    assert.deepEqual(s.collegati, [s.comune]);
    assert.equal(document.activeElement, s.nome);
    await s.annulla.dispatch('click');
    assert.equal(s.modulo.hidden, true);
});

test('solo la denominazione: una PUT senza conferma, modulo chiuso e l’elenco riceve l’esito', async t => {
    const chiamate = [];
    const esito = { accountId: 'opt-1', nome: 'OPT Beta', comuneCodice: 'napoli', comune: 'Napoli', sedeCancellata: false };
    const s = scheda(t, { chiamata: async (url, opzioni) => { chiamate.push([url, opzioni]); return esito; } });
    await s.apri.dispatch('click');
    s.nome.value = '  OPT Beta ';

    await s.invia();

    assert.deepEqual(chiamate, [['/api/opt/opt-1/anagrafica', { method: 'PUT', body: { nome: 'OPT Beta', comune: 'napoli' } }]]);
    assert.equal(s.conferme.length, 0);
    assert.equal(s.modulo.hidden, true);
    assert.deepEqual(s.cambi, [['opt-1', esito]]);
});

test('cambio di comune: chiede conferma, e se annullata non parte nulla', async t => {
    const chiamate = [];
    const s = scheda(t, { conferma: () => false, chiamata: async url => { chiamate.push(url); return {}; } });
    await s.apri.dispatch('click');
    s.scegliComune('caserta', 'Caserta');

    await s.invia();

    assert.equal(s.conferme.length, 1);
    assert.equal(s.conferme[0].titolo, 'Spostare OPT Alfa a Caserta?');
    assert.deepEqual(chiamate, []);
    assert.equal(s.modulo.hidden, false);
});

test('errori del server: sul campo quando lo indica, altrimenti accanto ai pulsanti', async t => {
    const campo = scheda(t, {
        chiamata: async () => { throw new ErroreHttp(400, { messaggio: 'x', campi: { comune: 'Comune non valido.' } }); }
    });
    await campo.apri.dispatch('click');
    campo.nome.value = 'OPT Beta';
    await campo.invia();
    assert.deepEqual(errori(campo.modulo), ['Comune non valido.']);
    assert.equal(campo.modulo.hidden, false);

    const revocata = scheda(t, {
        chiamata: async () => { throw new ErroreHttp(409, { messaggio: 'L’organizzazione è revocata.' }); }
    });
    await revocata.apri.dispatch('click');
    revocata.nome.value = 'OPT Beta';
    await revocata.invia();
    assert.deepEqual(errori(revocata.pulsanti), ['L’organizzazione è revocata.']);
});

test('senza modulo nella scheda il collegamento non fa nulla', () => {
    const { chiudi } = collegaModificaAnagrafica(null, {});
    chiudi();
});
