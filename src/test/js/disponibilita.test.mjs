import test from 'node:test';
import assert from 'node:assert/strict';

import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiGiri, rispostaInSospeso, seguiSubito, sostituisciGlobale } from './supporto/ambiente.mjs';
import { ACCORPAMENTO, creaAggiornamenti } from '../../main/resources/static/js/aggiornamenti.js';
import { FlussoFinto } from './supporto/flusso-finto.mjs';

/**
 * Pagina della disponibilità con il DOM finto condiviso: ogni nodo cercato per id nasce nascosto alla prima
 * richiesta. Il server finto risponde come il backend; le opzioni rallentano o fanno fallire lettura e invio.
 */
async function schermata(t, esito = 'IN_ATTESA', {
    assegnata = false, errorePost = false, rispondibile = esito === 'IN_ATTESA', letturaLenta = false, erroreLettura = 0,
    invioLento = false, segui = null
} = {}) {
    const elementi = new Map();
    const nodo = id => {
        if (!elementi.has(id)) elementi.set(id, Object.assign(new NodoFinto('div', { id }), { hidden: true }));
        return elementi.get(id);
    };
    const documento = {
        getElementById: nodo, querySelectorAll: () => [], addEventListener() {}, activeElement: null,
        createElement: tag => new NodoFinto(tag)
    };
    Object.assign(nodo('contenuto').dataset, { contattoId: 'contatto', richiestaId: 'richiesta' });
    const azioni = nodo('sezione-azioni');
    const pulsanti = [['btnDisponibile', 'Sono disponibile'], ['btnNonDisponibile', 'Non disponibile']]
        .map(([id, testo], i) => {
            const pulsante = Object.assign(new NodoFinto('button', { id }), { textContent: testo, hidden: true });
            pulsante.dataset.disponibile = String(i === 0);
            elementi.set(id, pulsante);
            return pulsante;
        });
    azioni.append(...pulsanti);
    // Come la rende il server: le azioni ci sono già per un contatto aperto.
    azioni.hidden = !rispondibile;
    const contatto = { id: 'contatto', richiestaId: 'richiesta', erogatoreId: 'operatore', esito, ambito: 'STESSO_COMUNE' };
    let duranteInvio;
    const primaLettura = rispostaInSospeso();
    const avvioLettura = rispostaInSospeso();
    const invio = rispostaInSospeso();
    let letture = 0;
    const contate = [];
    t.mock.method(globalThis, 'fetch', async (url, options) => {
        if (url.endsWith('/csrf')) return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
        if (options.method === 'POST') {
            duranteInvio = { disabilitati: pulsanti.every(p => p.disabled), busy: azioni.getAttribute('aria-busy') };
            if (invioLento) await invio.risposta;
            if (errorePost) return Response.json({}, { status: 500 });
            contatto.esito = JSON.parse(options.body).disponibile ? 'DISPONIBILE' : 'NON_DISPONIBILE';
            return Response.json(contatto);
        }
        if (url.includes('/api/richieste/')) return assegnata
            ? Response.json({ erogatoreAssegnatoId: 'operatore' })
            : Response.json({}, { status: 403 });
        if (url === '/api/catalogo/comuni') return Response.json([{ codice: 'napoli', nome: 'Napoli' }]);
        letture += 1;
        contate.push(url);
        const prima = letture === 1;
        if (prima) avvioLettura.consegna();
        // La lettura lenta risponde con il contatto com'era quando è partita.
        const letto = { ...contatto };
        if (prima && letturaLenta) await primaLettura.risposta;
        if (prima && erroreLettura) return Response.json({}, { status: erroreLettura });
        return Response.json({ contatto: letto, nomeMisura: 'Accoglienza e ascolto', comuneCodice: 'napoli', tipoDestinatario: 'PERSONA', rispondibile });
    });
    sostituisciGlobale(t, 'document', documento);
    const { avviaDisponibilita } = await import('../../main/resources/static/js/disponibilita.js?test=' + crypto.randomUUID());
    const iscrizioni = [];
    const avvio = avviaDisponibilita(undefined, {
        segui: segui ?? seguiSubito((argomento, aggiorna, opzioni) => iscrizioni.push({ argomento, aggiorna, opzioni }))
    });
    // Con la lettura lenta si torna appena è partita: è la prima, quella che la pagina fa all'apertura.
    if (!segui) await (letturaLenta ? avvioLettura.risposta : avvio);
    const concludi = async () => {
        primaLettura.consegna();
        await avvio;
    };
    return { avvio, contate, nodo, pulsanti, documento, contatto, iscrizioni, concludi, concludiInvio: invio.consegna, invia: async disponibile => {
        await pulsanti[disponibile ? 0 : 1].dispatch('click');
        return duranteInvio;
    } };
}

for (const disponibile of [true, false]) {
    test(`la risposta ${disponibile ? 'positiva' : 'negativa'} mostra l'esito, sposta il focus e impedisce doppi invii`, async t => {
        const ui = await schermata(t);
        assert.equal(ui.nodo('sezione-azioni').hidden, false, 'prima della risposta le azioni sono visibili');
        assert.equal(ui.nodo('messaggio-conferma').hidden, true, 'prima della risposta nessuna conferma');
        assert.deepEqual(await ui.invia(disponibile), { disabilitati: true, busy: 'true' }, 'durante l’invio niente doppi clic');
        assert.equal(ui.nodo('sezione-azioni').hidden, true, 'dopo la risposta le azioni spariscono');
        assert.equal(ui.nodo('messaggio-conferma').hidden, false, 'dopo la risposta compare la conferma');
        assert.equal(ui.nodo('messaggio-conferma').dataset.esito, disponibile ? 'DISPONIBILE' : 'NON_DISPONIBILE');
        assert.equal(ui.documento.activeElement, ui.nodo('titolo-esito'), 'il fuoco passa al titolo dell’esito');
        assert.equal(ui.nodo('attesa-assegnazione').hidden, !disponibile);
        assert.equal(ui.nodo('assegnazione-contatto').hidden, true);
        assert.match(ui.nodo('testo-esito').textContent, disponibile ? /disponibilità al Banco/ : /indisponibilità/);
        assert.equal(ui.nodo('passo-contatto').textContent,
            disponibile ? 'Hai dato la tua disponibilità.' : 'Hai detto che non puoi erogare la misura.');
        assert.equal(ui.nodo('fascia-contatto').className, 'pratica-passo pratica-passo-neutro');
        assert.equal(ui.nodo('appuntamento-contatto').hidden, !disponibile, 'il tagliando provvisorio resta solo a chi è disponibile');
        assert.equal(ui.nodo('passi-richiesta').hidden, !disponibile);
        assert.equal(ui.nodo('esito-contatto').textContent, disponibile ? 'Disponibile' : 'Non disponibile');
    });

    test(`una risposta ${disponibile ? 'positiva' : 'negativa'} già salvata conserva il riscontro senza spostare il focus`, async t => {
        const ui = await schermata(t, disponibile ? 'DISPONIBILE' : 'NON_DISPONIBILE');
        assert.equal(ui.nodo('sezione-azioni').hidden, true);
        assert.equal(ui.nodo('messaggio-conferma').hidden, false);
        assert.equal(ui.nodo('attesa-assegnazione').hidden, !disponibile);
        assert.equal(ui.documento.activeElement, null);
    });
}

test('un errore di invio conserva la possibilità di rispondere e porta il focus all’errore', async t => {
    const ui = await schermata(t, 'IN_ATTESA', { errorePost: true });
    assert.equal(ui.nodo('esito-contatto').textContent, 'Da dare');
    assert.equal(ui.nodo('passo-contatto').textContent, 'Il Banco ti chiede se puoi erogare questa misura.');
    assert.equal(ui.nodo('fascia-contatto').className, 'pratica-passo');
    await ui.invia(true);
    assert.equal(ui.nodo('errore-contatto').hidden, false);
    assert.equal(ui.nodo('messaggio-conferma').hidden, true);
    assert.equal(ui.nodo('sezione-azioni').hidden, false);
    assert.equal(ui.documento.activeElement, ui.nodo('errore-contatto'));
    assert.ok(ui.pulsanti.every(p => !p.disabled));
    assert.equal(ui.nodo('sezione-azioni').getAttribute('aria-busy'), null);
    assert.equal(ui.pulsanti[0].textContent, 'Sono disponibile');
});

test('una richiesta assegnata mostra il collegamento alla pratica al posto dell’attesa', async t => {
    const ui = await schermata(t, 'DISPONIBILE', { assegnata: true });
    assert.equal(ui.nodo('messaggio-conferma').hidden, false);
    assert.equal(ui.nodo('assegnazione-contatto').hidden, false);
    assert.equal(ui.nodo('attesa-assegnazione').hidden, true);
    assert.equal(ui.nodo('link-pratica-assegnata').href, '/richieste/richiesta?da=assegnazioni');
    assert.equal(ui.nodo('passo-contatto').textContent, 'Il Banco ti ha assegnato la richiesta.');
    assert.equal(ui.nodo('fascia-contatto').className, 'pratica-passo pratica-passo-fatto');
    assert.equal(ui.nodo('segno-contatto').getAttribute('href'), '/img/icons.svg#check');
    assert.equal(ui.nodo('appuntamento-contatto').hidden, true, 'il tagliando vero sta nella pagina della richiesta');
    assert.equal(ui.nodo('passi-richiesta').hidden, true);
});

test('un dettaglio non consultabile conferma la disponibilità senza dedurre lo stato della pratica', async t => {
    const ui = await schermata(t, 'DISPONIBILE');
    assert.match(ui.nodo('testo-attesa').textContent, /disponibilità.*registrata/i);
    assert.doesNotMatch(ui.nodo('testo-attesa').textContent, /presa in carico|in programmazione|attesa di assegnazione/i);
    assert.equal(ui.nodo('assegnazione-contatto').hidden, true);
});

test('un contatto storico in attesa a pratica chiusa mostra il riepilogo senza permettere una risposta', async t => {
    const ui = await schermata(t, 'IN_ATTESA', { rispondibile: false });
    assert.equal(ui.nodo('sezione-azioni').hidden, true);
    assert.equal(ui.nodo('messaggio-conferma').hidden, true);
    assert.equal(ui.nodo('avviso-contatto-chiuso').hidden, false);
    assert.equal(ui.nodo('passo-contatto').textContent, 'Questo contatto non è più aperto alle risposte.');
    assert.equal(ui.nodo('appuntamento-contatto').hidden, true);
    assert.equal(ui.nodo('passi-richiesta').hidden, true);
});

test('un contatto ritirato dal Banco lo dice e non permette una risposta', async t => {
    const ui = await schermata(t, 'RITIRATO', { rispondibile: false });
    assert.equal(ui.nodo('esito-contatto').textContent, 'Contatto ritirato');
    assert.equal(ui.nodo('sezione-azioni').hidden, true);
    assert.equal(ui.nodo('messaggio-conferma').hidden, true);
    assert.equal(ui.nodo('avviso-contatto-chiuso').hidden, false);
    assert.match(ui.nodo('avviso-contatto-chiuso').textContent, /Banco ha ritirato/);
});

test('il contatto segue ritiro e assegnazione; ritirato mentre si sceglie, il fuoco passa all’avviso', async t => {
    const ui = await schermata(t);
    assert.deepEqual(ui.iscrizioni.map(({ argomento, opzioni }) => [argomento, opzioni.id]),
        [['contatti', 'contatto'], ['richieste', 'richiesta']]);
    const azioni = ui.nodo('sezione-azioni');
    ui.pulsanti[0].focus();

    ui.contatto.esito = 'RITIRATO';
    await ui.iscrizioni[0].aggiorna();
    assert.equal(azioni.hidden, true);
    const avviso = ui.nodo('avviso-contatto-chiuso');
    assert.equal(avviso.hidden, false);
    assert.match(avviso.textContent, /ritirato questo contatto/);
    assert.equal(ui.documento.activeElement, avviso);
});

test('una risposta in invio non viene ridisegnata dalla rilettura automatica', async t => {
    const ui = await schermata(t);
    ui.pulsanti.forEach(pulsante => { pulsante.disabled = true; });
    ui.contatto.esito = 'RITIRATO';
    await ui.iscrizioni[0].aggiorna();
    assert.equal(ui.nodo('sezione-azioni').hidden, false);
});

test('i pulsanti rispondono anche prima che la pagina abbia riletto il contatto', async t => {
    const ui = await schermata(t, 'IN_ATTESA', { letturaLenta: true });
    assert.deepEqual(ui.iscrizioni.map(({ argomento, opzioni }) => [argomento, opzioni.id]),
        [['contatti', 'contatto'], ['richieste', 'richiesta']], 'gli aggiornamenti partono senza aspettare la lettura');
    assert.deepEqual(await ui.invia(true), { disabilitati: true, busy: 'true' });
    assert.equal(ui.nodo('messaggio-conferma').hidden, false);
    assert.equal(ui.nodo('sezione-azioni').hidden, true);

    await ui.concludi();
    assert.equal(ui.nodo('sezione-azioni').hidden, true, 'la lettura partita prima della risposta non riapre le azioni');
    assert.equal(ui.nodo('messaggio-conferma').hidden, false);
    assert.equal(ui.nodo('esito-contatto').textContent, 'Disponibile');
    assert.equal(ui.documento.activeElement, ui.nodo('titolo-esito'));
});

test('una lettura del contatto non riuscita lascia rispondere: riprovare è rispondere di nuovo', async t => {
    const ui = await schermata(t, 'IN_ATTESA', { erroreLettura: 503 });
    assert.equal(ui.nodo('errore-contatto').hidden, false);
    assert.equal(ui.nodo('sezione-azioni').hidden, false);
    assert.ok(ui.pulsanti.every(p => !p.disabled));
    assert.equal(ui.iscrizioni.length, 2, 'gli aggiornamenti automatici restano attivi');

    await ui.invia(false);
    assert.equal(ui.nodo('errore-contatto').hidden, true);
    assert.equal(ui.nodo('sezione-azioni').hidden, true);
    assert.equal(ui.nodo('messaggio-conferma').dataset.esito, 'NON_DISPONIBILE');
});

for (const stato of [401, 403, 404]) {
    test(`una lettura del contatto respinta con ${stato} toglie le azioni`, async t => {
        const ui = await schermata(t, 'IN_ATTESA', { erroreLettura: stato });
        assert.equal(ui.nodo('errore-contatto').hidden, false);
        assert.equal(ui.nodo('sezione-azioni').hidden, true);
    });
}

test('una prima lettura arrivata dopo il ritiro mostrato dall’aggiornamento automatico non rimette le azioni', async t => {
    const ui = await schermata(t, 'IN_ATTESA', { letturaLenta: true });
    const azioni = ui.nodo('sezione-azioni');
    ui.contatto.esito = 'RITIRATO';
    await ui.iscrizioni[0].aggiorna();
    assert.equal(azioni.hidden, true);

    await ui.concludi();
    assert.equal(azioni.hidden, true, 'la lettura superata non riporta «Sono disponibile»');
    assert.equal(ui.nodo('avviso-contatto-chiuso').hidden, false);
    assert.equal(ui.nodo('esito-contatto').textContent, 'Contatto ritirato');
});

test('una prima lettura fallita dopo la risposta confermata non mostra l’errore né sposta il fuoco', async t => {
    const ui = await schermata(t, 'IN_ATTESA', { letturaLenta: true, erroreLettura: 503 });
    await ui.invia(false);
    assert.equal(ui.documento.activeElement, ui.nodo('titolo-esito'));

    await ui.concludi();
    assert.equal(ui.nodo('errore-contatto').hidden, true);
    assert.equal(ui.documento.activeElement, ui.nodo('titolo-esito'));
    assert.equal(ui.nodo('messaggio-conferma').hidden, false);
    assert.equal(ui.nodo('messaggio-conferma').dataset.esito, 'NON_DISPONIBILE');
    assert.equal(ui.nodo('sezione-azioni').hidden, true);
});

test('una prima lettura arrivata mentre la risposta è in invio non la ridisegna dopo la conferma', async t => {
    const ui = await schermata(t, 'IN_ATTESA', { letturaLenta: true });
    const invio = ui.invia(true);
    await ui.concludi();
    await invio;
    assert.equal(ui.nodo('sezione-azioni').hidden, true);
    assert.equal(ui.nodo('messaggio-conferma').dataset.esito, 'DISPONIBILE');
    assert.equal(ui.documento.activeElement, ui.nodo('titolo-esito'));
});

for (const riuscito of [true, false]) {
    test(`una prima lettura fallita mentre la risposta è in invio: ${riuscito ? 'la risposta registrata toglie l’errore' : 'l’errore dell’invio resta'}`, async t => {
        const ui = await schermata(t, 'IN_ATTESA', { letturaLenta: true, erroreLettura: 503, invioLento: true, errorePost: !riuscito });
        const invio = ui.pulsanti[1].dispatch('click');
        await ui.concludi();
        assert.equal(ui.nodo('errore-contatto').hidden, false, 'la lettura fallita lo dice mentre la risposta è ancora in invio');

        ui.concludiInvio();
        await invio;
        assert.equal(ui.nodo('errore-contatto').hidden, riuscito);
        assert.equal(ui.nodo('messaggio-conferma').hidden, !riuscito);
        assert.equal(ui.nodo('sezione-azioni').hidden, riuscito);
        assert.equal(ui.documento.activeElement, ui.nodo(riuscito ? 'titolo-esito' : 'errore-contatto'));
        assert.equal(ui.nodo('messaggio-conferma').dataset.esito, riuscito ? 'NON_DISPONIBILE' : undefined);
    });
}

test('all’apertura il contatto si legge una volta sola, anche se la pagina segue contatto e richiesta', async t => {
    t.mock.timers.enable({ apis: ['setTimeout', 'setInterval'] });
    const flusso = new FlussoFinto();
    const documento = Object.assign(new EventTarget(), { visibilityState: 'visible' });
    const aggiornamenti = creaAggiornamenti({ documento, apri: () => flusso, verifica: async () => ({}), casuale: () => 0 });
    const ui = await schermata(t, 'IN_ATTESA', { segui: aggiornamenti.iscrivi });
    aggiornamenti.avvia();
    assert.equal(ui.contate.length, 0, 'la prima lettura aspetta il flusso');

    flusso.invia('pronto');
    await ui.avvio;
    t.mock.timers.tick(ACCORPAMENTO);
    await attendiGiri();
    assert.equal(ui.contate.length, 1);

    flusso.invia('richieste', { id: 'richiesta' });
    t.mock.timers.tick(ACCORPAMENTO);
    await attendiGiri();
    assert.equal(ui.contate.length, 2, 'un segnale sulla richiesta rilegge il contatto');
});

test('lo storico dei contatti mostra il nome dell’erogatore e la misura, mai un identificativo', async t => {
    const nodi = new Map();
    const documento = {
        activeElement: null, querySelectorAll: () => [], addEventListener() {}, createElement: tag => new NodoFinto(tag),
        getElementById: id => {
            if (!nodi.has(id)) nodi.set(id, Object.assign(new NodoFinto('div', { id }), { hidden: true }));
            return nodi.get(id);
        }
    };
    documento.getElementById('contenuto').dataset.richiestaId = 'richiesta';
    documento.getElementById('modello-contatto').content = {
        cloneNode: () => {
            const riga = new NodoFinto('li');
            for (const campo of ['erogatore', 'ambito', 'esito']) {
                const nodo = new NodoFinto('span');
                nodo.dataset.campo = campo;
                riga.append(nodo);
            }
            return riga;
        }
    };
    const letture = [];
    t.mock.method(globalThis, 'fetch', async url => {
        letture.push(url);
        return Response.json({ nomeMisura: 'Accoglienza e ascolto', contatti: [
            { erogatore: 'Sportello di prova', ambito: 'COMUNE_LIMITROFO', esito: 'NON_DISPONIBILE' }
        ] });
    });
    sostituisciGlobale(t, 'document', documento);
    const { avviaDisponibilita } = await import('../../main/resources/static/js/disponibilita.js?test=' + crypto.randomUUID());
    await avviaDisponibilita(undefined, { segui: (_a, _l, { primaLettura } = {}) => { void primaLettura?.(); } });

    assert.deepEqual(letture, ['/banco/richieste/richiesta/storico-contatti']);
    assert.equal(documento.getElementById('misura-storico').textContent, 'Accoglienza e ascolto');
    assert.equal(documento.getElementById('misura-storico').hidden, false);
    const [riga] = documento.getElementById('storico-contatti').children;
    assert.equal(riga.textContent, 'Sportello di provaComune limitrofoNon disponibile');
    assert.equal(documento.getElementById('nessun-contatto').hidden, true);
});
