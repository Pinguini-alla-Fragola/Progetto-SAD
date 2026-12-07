// #416, #417 · Rettifica della scheda dell'Operatore dall'interfaccia: dal dettaglio di una scheda inviata il riquadro
// dice se il Banco ammette la rettifica; «Correggi invio» apre il modulo del trimestre della scheda con i dati in vigore,
// l'invio è un PUT con la versione di partenza e un rifiuto lascia aperta la rettifica con i valori scritti.
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { initSchedeOperatore } from '../../main/resources/static/js/schede-operatore.js';
import { dimenticaTokenCsrf } from '../../main/resources/static/js/area-client.js';
import { descriviVersione } from '../../main/resources/static/js/scheda-dettaglio.js';

const SCHEDA = 'sch-1';
const PERCORSO = '/api/monitoraggio/schede-operatore';
const SINTESI = { id: SCHEDA, operatoreId: 'op-1', trimestre: { anno: 2026, numero: 2 }, inviataIl: '2026-07-01T08:00:00Z' };
const CATEGORIE = [{ codice: 'MINORI', descrizione: 'Minori', ordine: 0 }, { codice: 'ANZIANI', descrizione: 'Anziani', ordine: 1 }];
const DETTAGLIO = `{"sintesi":${JSON.stringify(SINTESI)},"dati":{"nome":"Ada","cognome":"Verdi","luogoNascita":null,`
    + '"dataNascita":"1990-04-01","codiceFiscale":null,"qualifica":"Educatrice","tipologiaContratto":null,'
    + '"areaLivello":null,"ore":12.50,"costoOrarioLordo":20.000000,"conteggi":{"MINORI":4}},'
    + '"versione":{"numero":1,"rettificataIl":null}}';
const CAMPI = ['anno', 'trimestre', 'nome', 'cognome', 'luogoNascita', 'dataNascita', 'codiceFiscale', 'qualifica',
    'tipologiaContratto', 'areaLivello', 'ore', 'costoOrarioLordo'];

const attendi = async (giri = 30) => {
    for (let i = 0; i < giri; i++) await new Promise(risolvi => setImmediate(risolvi));
};

/**
 * Monta la pagina dell'Operatore con una scheda inviata nel 2º trimestre 2026. {@code finestra} è la risposta di GET
 * /rettifica, {@code rettifica} quella del PUT.
 */
async function monta(t, { finestra = { stato: 'APERTA', scadenza: '2026-12-31T22:59:00Z', aperta: true },
    rettifica = () => Response.json({ id: SCHEDA, versione: { numero: 2, rettificataIl: '2026-12-07T09:00:00Z' } }) } = {}) {
    const nodi = new Map();
    const nodo = (id, tag = 'div') => {
        if (!nodi.has(id)) nodi.set(id, Object.assign(new NodoFinto(tag), { id }));
        return nodi.get(id);
    };
    const form = nodo('scheda', 'form');
    const invia = Object.assign(new NodoFinto('button'), { type: 'submit', textContent: 'Invia scheda' });
    form.append(invia);
    form.elements = Object.fromEntries(CAMPI.map(nome => [nome, Object.assign(new NodoFinto('input'), { name: nome })]));
    for (const id of ['scheda-campi-invio', 'scheda-configurazione-info', 'scheda-esito', 'voci-scheda', 'schede-mie',
        'schede-mie-esito', 'scheda-correzione-titolo', 'scheda-correzione-testo']) nodo(id);
    nodo('scheda-correzione').hidden = true;
    nodo('scheda-correzione-annulla', 'button');
    const documento = {
        body: { dataset: {} },
        activeElement: null,
        getElementById: id => nodi.get(id) ?? null,
        createElement: tag => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { textContent: String(testo) })
    };
    const prima = Object.getOwnPropertyDescriptor(globalThis, 'document');
    Object.defineProperty(globalThis, 'document', { value: documento, configurable: true });
    dimenticaTokenCsrf();
    t.after(() => {
        if (prima) Object.defineProperty(globalThis, 'document', prima);
        else delete globalThis.document;
        dimenticaTokenCsrf();
    });

    const richieste = [];
    t.mock.method(globalThis, 'fetch', async (url, opzioni = {}) => {
        const metodo = opzioni.method ?? 'GET';
        richieste.push({ url, metodo, corpo: opzioni.body });
        if (url.startsWith(`${PERCORSO}/modulo?`)) {
            return Response.json({ campi: [{ nome: 'ore', obbligatorio: true }, { nome: 'costoOrarioLordo', obbligatorio: true }],
                configurazioneCategorie: { codiceVersione: 'v1', stato: 'PUBBLICATA', categorie: CATEGORIE } });
        }
        if (url.startsWith(`${PERCORSO}/mie?`)) {
            return Response.json({ elementi: [SINTESI], pagina: 0, dimensione: 20, totale: 1, anni: [2026] });
        }
        if (url === `${PERCORSO}/rettifica`) return Response.json(finestra);
        if (url === `${PERCORSO}/${SCHEDA}` && metodo === 'GET') return new Response(DETTAGLIO);
        if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'prova' });
        if (url.startsWith(`${PERCORSO}/${SCHEDA}?`) && metodo === 'PUT') return rettifica();
        throw new Error(`richiesta non prevista: ${metodo} ${url}`);
    });

    await initSchedeOperatore();
    await attendi();
    const storico = nodo('schede-mie');
    await storico.querySelector('.riga-toggle').dispatch('click');
    await attendi();
    const riquadro = storico.querySelector('.barra-rettifica');
    return {
        form, invia, richieste, riquadro,
        pulsante: riquadro.querySelector('button'),
        stato: riquadro.querySelector('p'),
        avviso: nodo('scheda-correzione'),
        testoAvviso: nodo('scheda-correzione-testo'),
        esito: nodo('scheda-esito'),
        esitoStorico: nodo('schede-mie-esito'),
        conteggio: codice => nodo('voci-scheda').querySelector(`input[data-categoria="${codice}"]`),
        apri: async () => { await riquadro.querySelector('button').dispatch('click'); await attendi(); },
        annulla: async () => { await nodo('scheda-correzione-annulla').dispatch('click'); await attendi(); },
        salva: async () => { await form.dispatch('submit'); await attendi(); }
    };
}

test('il dettaglio dice fino a quando la scheda si può rettificare e apre il modulo con i dati in vigore', async t => {
    const ui = await monta(t);
    assert.equal(ui.riquadro.dataset.stato, 'aperte');
    assert.equal(ui.stato.textContent, 'Puoi correggere questa scheda fino al 31 dic 2026, 23:59 (ora di Roma).');
    assert.equal(ui.pulsante.disabled, false);

    await ui.apri();

    assert.equal(ui.avviso.hidden, false);
    assert.match(ui.testoAvviso.textContent, /2º trimestre 2026/);
    assert.match(ui.testoAvviso.textContent, /un conteggio lasciato vuoto non è più dichiarato/);
    assert.equal(ui.invia.textContent, 'Invia rettifica');
    const { elements: campi } = ui.form;
    assert.equal(campi.anno.value, '2026');
    assert.equal(campi.trimestre.value, '2');
    assert.equal(campi.anno.disabled, true, 'si rettifica solo il trimestre della scheda');
    assert.equal(campi.trimestre.disabled, true);
    assert.equal(campi.nome.value, 'Ada');
    assert.equal(campi.dataNascita.value, '1990-04-01');
    assert.equal(campi.ore.value, '12.50', 'le cifre restano quelle emesse dal server');
    assert.equal(campi.costoOrarioLordo.value, '20.000000');
    assert.equal(campi.luogoNascita.value, '');
    assert.equal(ui.conteggio('MINORI').value, '4');
    assert.equal(ui.conteggio('ANZIANI').value, '');
    assert.ok(ui.richieste.some(({ url }) => url === `${PERCORSO}/modulo?anno=2026&trimestre=2`),
        'il modulo applica le categorie del trimestre della scheda');
});

test('la rettifica è un PUT con la versione di partenza; dopo il successo il modulo torna libero e vuoto', async t => {
    const ui = await monta(t);
    await ui.apri();
    ui.conteggio('MINORI').value = '6';
    ui.conteggio('ANZIANI').value = '0';

    await ui.salva();

    const put = ui.richieste.find(({ metodo }) => metodo === 'PUT');
    assert.equal(put.url, `${PERCORSO}/${SCHEDA}?versione=1`);
    assert.match(put.corpo, /"ore":12\.50,"costoOrarioLordo":20\.000000/);
    assert.match(put.corpo, /"conteggi":\{"MINORI":6,"ANZIANI":0\}/);
    assert.equal(ui.richieste.filter(({ metodo }) => metodo === 'POST').length, 0, 'nessun nuovo invio');
    assert.equal(ui.esitoStorico.textContent,
        'Rettifica registrata: la scheda del 2º trimestre 2026 è ora alla versione 2. Il riepilogo del Banco usa i nuovi valori.');
    assert.equal(ui.avviso.hidden, true);
    assert.equal(ui.invia.textContent, 'Invia scheda');
    assert.equal(ui.form.elements.anno.disabled, false);
    assert.equal(ui.form.elements.nome.value, '', 'i dati della scheda non restano nel modulo come nuovo invio');
    assert.equal(ui.richieste.filter(({ url }) => url.startsWith(`${PERCORSO}/mie?`)).length, 2,
        'lo storico si rilegge e il dettaglio mostra la versione nuova');
});

test('se la finestra si chiude durante la compilazione il rifiuto del server si legge e la rettifica resta aperta', async t => {
    const ui = await monta(t, { rettifica: () => Response.json({ codice: 'CONFLICT',
        messaggio: 'Il termine fissato dal Banco per rettificare le schede è scaduto: la scheda inviata resta com\'era.' },
    { status: 409 }) });
    await ui.apri();
    ui.conteggio('MINORI').value = '9';

    await ui.salva();

    assert.equal(ui.esito.textContent,
        'Il termine fissato dal Banco per rettificare le schede è scaduto: la scheda inviata resta com\'era.');
    assert.equal(ui.avviso.hidden, false);
    assert.equal(ui.conteggio('MINORI').value, '9', 'i valori scritti restano nel modulo');
    assert.equal(ui.form.elements.anno.disabled, true, 'il periodo resta quello della scheda');
    assert.equal(ui.invia.textContent, 'Invia rettifica');
});

test('con la finestra chiusa il pulsante resta disabilitato e il riquadro lo spiega', async t => {
    const ui = await monta(t, { finestra: { stato: 'CHIUSA', scadenza: null, aperta: false } });
    assert.equal(ui.riquadro.dataset.stato, 'chiuse');
    assert.equal(ui.stato.textContent, 'Il Banco non ha aperto le rettifiche delle schede: questa scheda resta com’è.');
    assert.equal(ui.pulsante.disabled, true);
    await ui.apri();
    assert.equal(ui.avviso.hidden, true);
});

test('una finestra scaduta lo dice con la data, senza rettifica', async t => {
    const ui = await monta(t, { finestra: { stato: 'SCADUTA', scadenza: '2026-12-01T08:00:00Z', aperta: false } });
    assert.equal(ui.riquadro.dataset.stato, 'scadute');
    assert.match(ui.stato.textContent, /scaduto il 1 dic 2026, 09:00/);
    assert.equal(ui.pulsante.disabled, true);
});

test('«Annulla rettifica» svuota il modulo, sblocca il periodo e torna alle schede inviate', async t => {
    const ui = await monta(t);
    await ui.apri();

    await ui.annulla();

    assert.equal(ui.avviso.hidden, true);
    assert.equal(ui.form.elements.anno.disabled, false);
    assert.equal(ui.form.elements.cognome.value, '');
    assert.equal(ui.conteggio('MINORI').value, '');
    assert.equal(ui.invia.textContent, 'Invia scheda');
    assert.equal(ui.richieste.filter(({ metodo }) => metodo === 'PUT').length, 0);
});

test('il dettaglio indica quando una scheda è stata rettificata e quale versione è in vigore', () => {
    assert.equal(descriviVersione({ numero: '1', rettificataIl: null }), null);
    assert.equal(descriviVersione(undefined), null);
    assert.equal(descriviVersione({ numero: '3', rettificataIl: '2026-12-07T09:00:00Z' }),
        'Rettificata il 7 dic 2026, 10:00 · versione 3');
});
