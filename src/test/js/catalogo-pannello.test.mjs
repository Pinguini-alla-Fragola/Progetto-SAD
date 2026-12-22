/**
 * Catalogo delle misure: «Modifica» apre un pannello laterale con il modulo della misura; Esc, la X e «Annulla» lo
 * chiudono, e una rilettura dell'elenco lo lascia aperto con la bozza.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto, OpzioneFinta } from './supporto/dom-finto.mjs';
import { attendiGiri, rispostaInSospeso, sostituisciGlobali } from './supporto/ambiente.mjs';
import { dimenticaElenchi } from '../../main/resources/static/js/catalogo-condiviso.js';
import { dimenticaTokenCsrf } from '../../main/resources/static/js/area-client.js';
import { initCatalogoBanco } from '../../main/resources/static/js/catalogo-banco.js';

const M01 = { id: 1, dati: { codice: 'M01', nome: 'Accoglienza e ascolto', descrizione: 'Primo ascolto' }, attiva: true };
const M02 = { id: 2, dati: { codice: 'M02', nome: 'Orientamento', descrizione: 'Ai servizi' }, attiva: true };
const attendi = () => attendiGiri(6);

function paginaCatalogo(t) {
    let misure = [M01];
    let rispostaPut = () => Response.json({ messaggio: 'Non previsto' }, { status: 500 });
    let rispostaPost = () => Response.json({ messaggio: 'Non previsto' }, { status: 500 });
    let rispostaElenco = () => Response.json(misure);
    const chiamate = [];
    const scheda = new NodoFinto('section');
    scheda.setAttribute('role', 'tabpanel');
    const lista = new NodoFinto('div', { id: 'catalogo-lista' });
    const esito = new NodoFinto('p', { id: 'catalogo-esito' });
    const form = new NodoFinto('form', { id: 'nuova-misura' });
    scheda.append(new NodoFinto('h2'), esito, lista, form);
    const body = new NodoFinto('body');
    body.append(scheda);
    const nodi = new Map([lista, esito, form].map(nodo => [nodo.id, nodo]));
    const eventi = new EventTarget();
    sostituisciGlobali(t, {
        document: {
            body, activeElement: null,
            getElementById: id => nodi.get(id) ?? body.querySelector('#' + id),
            querySelector: selettore => body.querySelector(selettore),
            querySelectorAll: selettore => body.querySelectorAll(selettore),
            createElement: tag => new NodoFinto(tag),
            createElementNS: (_, tag) => new NodoFinto(tag),
            createTextNode: testo => Object.assign(new NodoFinto('#text'), { textContent: String(testo) }),
            addEventListener: (...argomenti) => eventi.addEventListener(...argomenti),
            dispatchEvent: evento => eventi.dispatchEvent(evento)
        },
        Option: OpzioneFinta,
        fetch: async (url, opzioni = {}) => {
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
            chiamate.push({
                url, metodo: opzioni.method ?? 'GET', corpo: opzioni.body, automatica: new Headers(opzioni.headers).get('X-Lettura-Automatica')
            });
            if (url === '/api/catalogo/misure/tutte') return rispostaElenco();
            if (opzioni.method === 'PUT') return rispostaPut();
            if (opzioni.method === 'POST' && url === '/api/catalogo/misure') return rispostaPost();
            return Response.json({ messaggio: 'Non previsto' }, { status: 500 });
        }
    });
    dimenticaElenchi();
    dimenticaTokenCsrf();
    t.after(dimenticaElenchi);
    const iscrizioni = [];
    return {
        lista, esito, form, chiamate, iscrizioni,
        servi: nuove => { misure = nuove; },
        serviPut: risposta => { rispostaPut = risposta; },
        serviPost: risposta => { rispostaPost = risposta; },
        serviElenco: risposta => { rispostaElenco = risposta; },
        avvia: () => initCatalogoBanco({
            segui: (argomento, aggiorna, { primaLettura }) => {
                iscrizioni.push({ argomento, aggiorna });
                void primaLettura();
                return () => {};
            }
        }),
        righe: () => lista.querySelectorAll('article.record').map(riga => riga.dataset.misuraId)
    };
}


const pannelloAperto = lista => lista.querySelectorAll('dialog.pannello-laterale').filter(d => d.open);

async function apriModifica(pagina) {
    await pagina.avvia();
    await pagina.lista.querySelector('[data-azione="modifica"]').dispatch('click');
    return pannelloAperto(pagina.lista);
}

test('«Modifica» apre il pannello laterale della misura, con titolo, campi e interruttori', async t => {
    const pagina = paginaCatalogo(t);
    const aperti = await apriModifica(pagina);

    assert.equal(aperti.length, 1);
    const [pannello] = aperti;
    assert.equal(pannello.querySelector('h2').textContent, 'Modifica la misura');
    assert.equal(pannello.querySelector('header p').textContent, 'M01 · Accoglienza e ascolto');
    assert.equal(pannello.querySelector('[name="codice"]').value, 'M01');
    assert.deepEqual(pannello.querySelectorAll('input[role="switch"]').map(i => i.name), ['erogabileADistanza', 'attiva']);
    assert.equal(pagina.lista.querySelector('[data-azione="modifica"]').getAttribute('aria-haspopup'), 'dialog');
});

test('le righe chiuse non hanno il pannello: nasce con «Modifica» e sparisce alla chiusura', async t => {
    const pagina = paginaCatalogo(t);
    pagina.servi([M01, M02]);
    const pannelli = () => pagina.lista.querySelectorAll('dialog').length;
    await pagina.avvia();
    assert.equal(pannelli(), 0);

    await pagina.lista.querySelector('[data-azione="modifica"]').dispatch('click');
    assert.equal(pannelli(), 1);
    await pagina.lista.querySelector('[data-azione="annulla"]').dispatch('click');
    assert.equal(pannelli(), 0);
});

for (const [come, chiudi] of [
    ['Esc', pannello => pannello.dispatch('cancel', { preventDefault() {} })],
    ['la X', pannello => pannello.querySelector('[data-azione="chiudi"]').dispatch('click')],
    ['«Annulla»', pannello => pannello.querySelector('[data-azione="annulla"]').dispatch('click')]
]) {
    test(`${come} chiude il pannello senza salvare`, async t => {
        const pagina = paginaCatalogo(t);
        const [pannello] = await apriModifica(pagina);
        pannello.querySelector('[name="codice"]').value = 'M09';
        await chiudi(pannello);

        assert.deepEqual(pannelloAperto(pagina.lista), []);
        assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'PUT').length, 0);
    });
}

test('un clic fuori dal pannello lo chiude senza salvare; un trascinamento iniziato dentro no', async t => {
    const pagina = paginaCatalogo(t);
    const [pannello] = await apriModifica(pagina);
    pannello.getBoundingClientRect = () => ({ left: 500, right: 900, top: 0, bottom: 800 });
    const evento = (type, clientX, target = pannello) => ({ type, target, clientX, clientY: 300, preventDefault() {} });
    const campo = pannello.querySelector('[name="codice"]');

    pannello.dispatchEvent(evento('pointerdown', 600, campo));
    pannello.dispatchEvent(evento('click', 100));
    assert.equal(pannelloAperto(pagina.lista).length, 1, 'la selezione rilasciata fuori non chiude');
    pannello.dispatchEvent(evento('pointerdown', 600));
    pannello.dispatchEvent(evento('click', 600));
    assert.equal(pannelloAperto(pagina.lista).length, 1, 'un clic dentro il riquadro non chiude');

    pannello.dispatchEvent(evento('pointerdown', 100));
    pannello.dispatchEvent(evento('click', 100));
    await attendi();
    assert.deepEqual(pannelloAperto(pagina.lista), []);
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'PUT').length, 0);
});

test('una rilettura automatica dell’elenco lascia aperto il pannello con la bozza', async t => {
    const pagina = paginaCatalogo(t);
    const [pannello] = await apriModifica(pagina);
    const codice = pannello.querySelector('[name="codice"]');
    codice.value = 'M09';
    const modulo = pannello.querySelector('form');
    modulo.elements = Object.fromEntries(['codice', 'nome', 'descrizione', 'erogabileADistanza', 'attiva']
        .map(nome => [nome, modulo.querySelector(`[name="${nome}"]`)]));
    await modulo.dispatch('input');

    pagina.servi([M01, M02]);
    await pagina.iscrizioni[0].aggiorna({ automatica: true, segnale: true });
    await attendi();

    const aperti = pannelloAperto(pagina.lista);
    assert.equal(aperti.length, 1);
    assert.equal(aperti[0].querySelector('[name="codice"]').value, 'M09');
});

test('durante il salvataggio clic fuori, Esc e la X non chiudono; dopo un errore il pannello si chiude di nuovo', async t => {
    const pagina = paginaCatalogo(t);
    const sospesa = rispostaInSospeso();
    pagina.serviPut(() => sospesa.risposta);
    const [pannello] = await apriModifica(pagina);
    pannello.getBoundingClientRect = () => ({ left: 500, right: 900, top: 0, bottom: 800 });
    const modulo = pannello.querySelector('form');
    modulo.elements = Object.fromEntries(['codice', 'nome', 'descrizione', 'erogabileADistanza', 'attiva']
        .map(nome => [nome, modulo.querySelector(`[name="${nome}"]`)]));
    modulo.elements.attiva.checked = true;
    const invio = modulo.dispatch('submit');
    await attendi();
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'PUT').length, 1);

    const fuori = type => ({ type, target: pannello, clientX: 100, clientY: 300 });
    pannello.dispatchEvent(fuori('pointerdown'));
    pannello.dispatchEvent(fuori('click'));
    await pannello.dispatch('cancel', { preventDefault() {} });
    await pannello.querySelector('[data-azione="chiudi"]').dispatch('click');
    await attendi();
    assert.equal(pannelloAperto(pagina.lista).length, 1, 'il pannello resta legato al salvataggio in corso');
    assert.equal(pannello.querySelector('[data-azione="chiudi"]').disabled, true);

    sospesa.consegna(Response.json({ messaggio: 'Codice già usato.' }, { status: 409 }));
    await invio;
    await attendi();
    assert.equal(pannelloAperto(pagina.lista).length, 1, 'dopo l’errore la bozza resta da correggere');
    assert.equal(pannello.querySelector('[data-azione="chiudi"]').disabled, false);

    pannello.dispatchEvent(fuori('pointerdown'));
    pannello.dispatchEvent(fuori('click'));
    await attendi();
    assert.deepEqual(pannelloAperto(pagina.lista), []);
});

test('una rilettura automatica durante il salvataggio aspetta la risposta: un solo PUT, bozza ed errore restano', async t => {
    const pagina = paginaCatalogo(t);
    const sospesa = rispostaInSospeso();
    pagina.serviPut(() => sospesa.risposta);
    const [pannello] = await apriModifica(pagina);
    const modulo = pannello.querySelector('form');
    modulo.elements = Object.fromEntries(['codice', 'nome', 'descrizione', 'erogabileADistanza', 'attiva']
        .map(nome => [nome, modulo.querySelector(`[name="${nome}"]`)]));
    modulo.elements.attiva.checked = true;
    modulo.elements.nome.value = 'Primo titolo';
    await modulo.dispatch('input');
    const invio = modulo.dispatch('submit');
    await attendi();

    pagina.servi([M01, M02]);
    await pagina.iscrizioni[0].aggiorna({ automatica: true, segnale: true });
    await attendi();
    const [attuale] = pannelloAperto(pagina.lista);
    assert.equal(attuale, pannello, 'l’elenco non si ridisegna finché il PUT è in corso');
    assert.deepEqual(pagina.righe(), ['1'], 'la misura nuova arriva dopo la risposta');
    await attuale.querySelector('[data-azione="chiudi"]').dispatch('click');
    await modulo.dispatch('submit');
    assert.equal(pannelloAperto(pagina.lista).length, 1);
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'PUT').length, 1, 'un solo salvataggio');

    sospesa.consegna(Response.json({ messaggio: 'Titolo non valido.', campi: { nome: 'Troppo lungo' } }, { status: 409 }));
    await invio;
    await attendi();
    assert.deepEqual(pagina.righe(), ['1', '2'], 'la rilettura rinviata ora si vede');
    const [ridisegnato] = pannelloAperto(pagina.lista);
    assert.ok(ridisegnato, 'il pannello resta aperto dopo l’errore');
    assert.equal(ridisegnato.querySelector('[name="nome"]').value, 'Primo titolo', 'la bozza resta');
    assert.match(ridisegnato.querySelector('.picus-esito').textContent, /Titolo non valido/);
    await ridisegnato.querySelector('[data-azione="chiudi"]').dispatch('click');
    assert.deepEqual(pannelloAperto(pagina.lista), [], 'dopo l’errore il pannello si chiude di nuovo');
});

test('con il salvataggio riuscito la rilettura rinviata compare e il pannello si chiude', async t => {
    const pagina = paginaCatalogo(t);
    const sospesa = rispostaInSospeso();
    pagina.serviPut(() => sospesa.risposta);
    const [pannello] = await apriModifica(pagina);
    const modulo = pannello.querySelector('form');
    modulo.elements = Object.fromEntries(['codice', 'nome', 'descrizione', 'erogabileADistanza', 'attiva']
        .map(nome => [nome, modulo.querySelector(`[name="${nome}"]`)]));
    modulo.elements.attiva.checked = true;
    const invio = modulo.dispatch('submit');
    await attendi();
    pagina.servi([M01, M02]);
    await pagina.iscrizioni[0].aggiorna({ automatica: true, segnale: true });
    await attendi();

    sospesa.consegna(Response.json({ ...M01, dati: { ...M01.dati, nome: 'Ascolto' } }));
    await invio;
    await attendi();
    assert.deepEqual(pannelloAperto(pagina.lista), []);
    assert.deepEqual(pagina.righe(), ['1', '2']);
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'PUT').length, 1);
});

test('una nuova misura parte senza codice: lo assegna il server, e la conferma lo riporta', async t => {
    const pagina = paginaCatalogo(t);
    await pagina.avvia();
    pagina.servi([M01, M02]);
    pagina.serviPost(() => Response.json(M02, { status: 201 }));
    pagina.form.elements = { titolo: { value: 'Orientamento' }, descrizione: { value: 'Ai servizi' }, remoto: { checked: false } };
    pagina.form.reset = () => {};
    await pagina.form.dispatch('submit', { preventDefault() {} });
    await attendi();

    const creazioni = pagina.chiamate.filter(({ metodo }) => metodo === 'POST');
    assert.equal(creazioni.length, 1);
    const corpo = typeof creazioni[0].corpo === 'string' ? JSON.parse(creazioni[0].corpo) : creazioni[0].corpo;
    assert.deepEqual(corpo, { nome: 'Orientamento', descrizione: 'Ai servizi', erogabileADistanza: false });
    assert.deepEqual(pagina.righe(), ['1', '2']);
});

test('una misura creata durante il salvataggio compare solo dopo la risposta, nello stesso pannello', async t => {
    const pagina = paginaCatalogo(t);
    const sospesa = rispostaInSospeso();
    pagina.serviPut(() => sospesa.risposta);
    const [pannello] = await apriModifica(pagina);
    const modulo = pannello.querySelector('form');
    modulo.elements = Object.fromEntries(['codice', 'nome', 'descrizione', 'erogabileADistanza', 'attiva']
        .map(nome => [nome, modulo.querySelector(`[name="${nome}"]`)]));
    modulo.elements.attiva.checked = true;
    const invio = modulo.dispatch('submit');
    await attendi();

    pagina.servi([M01, M02]);
    pagina.serviPost(() => Response.json(M02, { status: 201 }));
    pagina.form.elements = { titolo: { value: 'Orientamento' }, descrizione: { value: 'Ai servizi' }, remoto: { checked: false } };
    pagina.form.reset = () => {};
    await pagina.form.dispatch('submit', { preventDefault() {} });
    await attendi();
    assert.deepEqual(pannelloAperto(pagina.lista), [pannello], 'la creazione non ridisegna il pannello in salvataggio');
    assert.deepEqual(pagina.righe(), ['1']);

    sospesa.consegna(Response.json({ messaggio: 'Titolo non valido.' }, { status: 409 }));
    await invio;
    await attendi();
    assert.deepEqual(pagina.righe(), ['1', '2']);
    const [ridisegnato] = pannelloAperto(pagina.lista);
    assert.match(ridisegnato.querySelector('.picus-esito').textContent, /Titolo non valido/);
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'PUT').length, 1);
});

test('la rilettura di un salvataggio concluso non sblocca il salvataggio successivo: Esc e un nuovo invio restano fermi', async t => {
    const pagina = paginaCatalogo(t);
    const campi = modulo => Object.fromEntries(['codice', 'nome', 'descrizione', 'erogabileADistanza', 'attiva']
        .map(nome => [nome, modulo.querySelector(`[name="${nome}"]`)]));
    const [pannello] = await apriModifica(pagina);
    const primo = pannello.querySelector('form');
    primo.elements = campi(primo);
    primo.elements.attiva.checked = true;
    const elencoSospeso = rispostaInSospeso();
    pagina.serviElenco(() => elencoSospeso.risposta);
    pagina.serviPut(() => Response.json({ ...M01, dati: { ...M01.dati, nome: 'Primo titolo' } }));
    const primoInvio = primo.dispatch('submit');
    await attendi();
    assert.deepEqual(pannelloAperto(pagina.lista), [], 'il primo salvataggio chiude il pannello');

    const putSospeso = rispostaInSospeso();
    pagina.serviPut(() => putSospeso.risposta);
    await pagina.lista.querySelector('[data-azione="modifica"]').dispatch('click');
    const [secondoPannello] = pannelloAperto(pagina.lista);
    const secondo = secondoPannello.querySelector('form');
    secondo.elements = campi(secondo);
    secondo.elements.attiva.checked = true;
    secondo.elements.nome.value = 'Secondo titolo';
    await secondo.dispatch('input');
    const secondoInvio = secondo.dispatch('submit');
    await attendi();
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'PUT').length, 2);

    pagina.serviElenco(() => Response.json([{ ...M01, dati: { ...M01.dati, nome: 'Primo titolo' } }]));
    elencoSospeso.consegna(Response.json([{ ...M01, dati: { ...M01.dati, nome: 'Primo titolo' } }]));
    await primoInvio;
    await attendi();
    const [aperto] = pannelloAperto(pagina.lista);
    assert.equal(aperto, secondoPannello, 'la rilettura del primo invio non ridisegna il pannello del secondo');
    await aperto.dispatch('cancel', { preventDefault() {} });
    await secondo.dispatch('submit');
    assert.deepEqual(pannelloAperto(pagina.lista), [secondoPannello], 'Esc resta inefficace');
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'PUT').length, 2, 'nessun terzo PUT');

    putSospeso.consegna(Response.json({ ...M01, dati: { ...M01.dati, nome: 'Secondo titolo' } }));
    await secondoInvio;
    await attendi();
    assert.deepEqual(pannelloAperto(pagina.lista), [], 'la risposta del secondo invio chiude il suo pannello');
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'PUT').length, 2);
});
