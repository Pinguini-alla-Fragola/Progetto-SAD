/*
 * Archivio degli esiti del Banco (#396): righe con misura, OPT richiedente, esito e data dell'esito, parametri della
 * ricerca (testo, esito, periodo, ordine, pagina), lettura solo quando la scheda è visibile e ritorno dal dettaglio
 * con gli stessi filtri. Il DOM è quello minimo condiviso dai test dell'interfaccia.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { initArchivioEsiti, leggiArchivio, rigaArchivio } from '../../main/resources/static/js/archivio-esiti.js';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';

function installaDocumento(t, nodi = {}) {
    const precedenti = ['document', 'sessionStorage'].map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]);
    const ascoltatori = new Map();
    const memoria = new Map();
    const documento = {
        activeElement: null,
        body: { dataset: { utente: 'banco-1' } },
        createElement: tag => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: String(testo) }),
        querySelector: () => null,
        getElementById: id => nodi[id] ?? null,
        addEventListener: (nome, fn) => (ascoltatori.get(nome) ?? ascoltatori.set(nome, []).get(nome)).push(fn),
        dispatchEvent: evento => { for (const fn of ascoltatori.get(evento.type) ?? []) fn(evento); return true; }
    };
    const sessione = {
        getItem: chiave => memoria.get(chiave) ?? null,
        setItem: (chiave, valore) => memoria.set(chiave, String(valore))
    };
    Object.defineProperty(globalThis, 'document', { value: documento, configurable: true });
    Object.defineProperty(globalThis, 'sessionStorage', { value: sessione, configurable: true });
    t.after(() => {
        for (const [nome, descrittore] of precedenti) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
    return { documento, memoria };
}

const voce = (stato, extra = {}) => ({
    richiesta: { id: 'r-' + stato.toLowerCase(), nomeMisura: 'Accoglienza e ascolto', stato, inviataIl: '2030-01-01T09:00:00Z' },
    optRichiedente: 'OPT Aurora', comune: 'Napoli', esitoIl: '2030-03-10T10:00:00Z', statoPrimaAnnullamento: null,
    ...extra
});

const testi = nodo => nodo.discendenti().map(figlio => figlio.textContent).join(' | ');

test('la riga riporta misura, OPT, esito e data, e apre il dettaglio con ritorno all’archivio', t => {
    installaDocumento(t);
    const riga = rigaArchivio(voce('CONFERMATA'));

    const link = riga.querySelector('a.riga-apri');
    assert.equal(link.href, '/richieste/r-confermata?da=archivio');
    assert.equal(link.textContent, 'Accoglienza e ascolto');
    assert.ok(riga.classList.contains('request-row-archive'));
    assert.match(testi(riga), /OPT Aurora/);
    assert.equal(riga.querySelector('.badge-stato').textContent, 'Confermata');
    assert.ok(riga.querySelector('.badge-stato').classList.contains('badge-confermata'));
    assert.equal(riga.querySelector('time').dateTime, '2030-03-10T10:00:00Z');
    assert.doesNotMatch(testi(riga), /Dopo la conferma|Data non registrata/);
});

test('un annullamento dopo la conferma lo dice; un esito senza data lo segnala senza inventarla', t => {
    installaDocumento(t);
    const annullata = rigaArchivio(voce('ANNULLATA', { statoPrimaAnnullamento: 'CONFERMATA', esitoIl: null }));

    assert.match(testi(annullata), /Dopo la conferma/);
    assert.match(testi(annullata), /Data non registrata/);
    assert.equal(annullata.querySelector('time'), null);

    const primaDellaConferma = rigaArchivio(voce('ANNULLATA', { statoPrimaAnnullamento: 'PRESA_IN_CARICO' }));
    assert.doesNotMatch(testi(primaDellaConferma), /Dopo la conferma/);
    const senzaNomi = rigaArchivio(voce('RIFIUTATA', { optRichiedente: null, richiesta: { ...voce('RIFIUTATA').richiesta, nomeMisura: null } }));
    assert.match(testi(senzaNomi), /OPT non disponibile/);
    assert.match(testi(senzaNomi), /Nome della misura non disponibile/);
});

test('la lettura chiede la pagina all’API dell’archivio con i parametri dell’elenco', async t => {
    installaDocumento(t);
    const chieste = [];
    const letta = await leggiArchivio(new URLSearchParams({ pagina: '1', esito: 'rifiutata' }), async url => {
        chieste.push(url);
        return { elementi: [voce('RIFIUTATA')], pagina: 1, dimensione: 20, totale: 21 };
    });

    assert.deepEqual(chieste, ['/api/richieste/archivio?pagina=1&esito=rifiutata']);
    assert.equal(letta.totale, 21);
    assert.equal(letta.righe.length, 1);
    assert.equal(letta.righe[0].dataset.richiestaId, 'r-rifiutata');
});

/** Scheda dell'archivio dentro la sezione Richieste, entrambe nascoste finché il test non le mostra. */
function scheda(t) {
    const nodi = {
        'archivio-esiti': new NodoFinto('div', { id: 'archivio-esiti' }),
        'richieste-view-archivio': Object.assign(new NodoFinto('div', { id: 'richieste-view-archivio' }), { hidden: true }),
        richieste: new NodoFinto('section', { id: 'richieste' }),
        'archivio-aggiorna': new NodoFinto('button', { id: 'archivio-aggiorna' })
    };
    const ambiente = installaDocumento(t, nodi);
    const chieste = [];
    const leggi = async url => {
        chieste.push(new URL(url, 'http://picus').searchParams);
        return { elementi: [voce('CONFERMATA')], pagina: 0, dimensione: 20, totale: 1 };
    };
    return { ...ambiente, nodi, chieste, leggi };
}

test('l’archivio si legge solo quando la scheda diventa visibile, poi con il pulsante di aggiornamento', async t => {
    const { documento, nodi, chieste, leggi } = scheda(t);

    assert.equal(initArchivioEsiti({ documento, leggi }), undefined);
    assert.equal(chieste.length, 0, 'scheda nascosta: nessuna lettura');

    nodi['richieste-view-archivio'].hidden = false;
    pubblica(EVENTI.SCHEDA_MOSTRATA, { pannello: nodi['richieste-view-archivio'] }, documento);
    await new Promise(setImmediate);
    assert.equal(chieste.length, 1);
    assert.equal(chieste[0].get('ordine'), 'recenti', 'dal più recente per primo');

    pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: nodi.richieste }, documento);
    await new Promise(setImmediate);
    assert.equal(chieste.length, 1, 'la scheda già letta non si rilegge a ogni cambio di sezione');

    await nodi['archivio-aggiorna'].dispatch('click');
    assert.equal(chieste.length, 2);
    assert.equal(nodi['archivio-aggiorna'].disabled, false);
});

test('esito e periodo diventano parametri e restano nella sessione per il ritorno dal dettaglio', async t => {
    const { documento, nodi, chieste, leggi, memoria } = scheda(t);
    nodi['richieste-view-archivio'].hidden = false;
    await initArchivioEsiti({ documento, leggi });

    const box = nodi['archivio-esiti'];
    const esito = box.querySelector('select[data-filter="esito"]');
    assert.deepEqual(esito.children.map(opzione => opzione.value), ['', 'confermata', 'rifiutata', 'annullata']);
    esito.value = 'annullata';
    await esito.dispatch('change');
    const [dal, al] = ['dal', 'al'].map(chiave => box.querySelector(`input[data-filter="${chiave}"]`));
    dal.value = '2030-03-01';
    await dal.dispatch('change');
    al.value = '2030-03-31';
    await al.dispatch('change');

    const ultimi = chieste.at(-1);
    assert.equal(ultimi.get('esito'), 'annullata');
    assert.equal(ultimi.get('dal'), '2030-03-01');
    assert.equal(ultimi.get('al'), '2030-03-31');
    assert.equal(ultimi.get('pagina'), '0');
    assert.equal(al.min, '2030-03-01', 'il calendario non propone giorni prima dell’inizio del periodo');
    assert.equal(dal.max, '2030-03-31');

    const salvato = JSON.parse(memoria.get('picus.lista.banco-1.archivio-esiti'));
    assert.deepEqual(salvato.date, { dal: '2030-03-01', al: '2030-03-31' });
    assert.equal(salvato.filtri.esito, 'annullata');

    // Al ritorno dal dettaglio la scheda si ricostruisce con gli stessi filtri.
    const ritorno = scheda(t);
    ritorno.memoria.set('picus.lista.banco-1.archivio-esiti', JSON.stringify(salvato));
    ritorno.nodi['richieste-view-archivio'].hidden = false;
    await initArchivioEsiti({ documento: ritorno.documento, leggi: ritorno.leggi });
    const riletti = ritorno.chieste.at(-1);
    assert.equal(riletti.get('esito'), 'annullata');
    assert.equal(riletti.get('dal'), '2030-03-01');
    assert.equal(riletti.get('al'), '2030-03-31');
});

test('senza la scheda nella pagina l’archivio non parte', t => {
    const { documento } = installaDocumento(t);
    assert.equal(initArchivioEsiti({ documento, leggi: () => assert.fail('nessuna lettura') }), undefined);
});
