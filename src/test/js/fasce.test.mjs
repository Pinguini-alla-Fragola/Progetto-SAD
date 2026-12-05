/**
 * Fasce di disponibilità delle misure OPT (#326): testi della ricorrenza e del periodo, occorrenze del server,
 * elenco compatto, controlli del modulo e scelta di una fascia in «Registra l'accordo».
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { dataLunga, descriviPeriodo, descriviRicorrenza, disegnaOccorrenze, giornoAgenda, giornoBreve, occorrenzeDi, testoOccorrenza }
    from '../../main/resources/static/js/fasce.js';
import { collegaFasceAccordo } from '../../main/resources/static/js/fasce-accordo.js';
import { preparaAccordo } from '../../main/resources/static/js/accordo.js';
import { descriviOraDiRoma, istanteDaOraDiRoma } from '../../main/resources/static/js/fuso-roma.js';
import { controllaFascia } from '../../main/resources/static/js/fasce-opt.js';

function conGlobali(t, globali) {
    const originali = Object.fromEntries(Object.keys(globali).map(nome => [nome, Object.getOwnPropertyDescriptor(globalThis, nome)]));
    for (const [nome, valore] of Object.entries(globali)) {
        Object.defineProperty(globalThis, nome, { configurable: true, writable: true, value: valore });
    }
    t.after(() => {
        for (const [nome, descrittore] of Object.entries(originali)) {
            if (descrittore) Object.defineProperty(globalThis, nome, descrittore);
            else delete globalThis[nome];
        }
    });
}

const documentoFinto = () => ({ createElement: tag => new NodoFinto(tag) });

test('la ricorrenza si descrive in italiano, con i giorni in ordine e il giorno del mese della data di inizio', () => {
    assert.equal(descriviRicorrenza({ ricorrenza: 'GIORNALIERA' }), 'Ogni giorno');
    assert.equal(descriviRicorrenza({ ricorrenza: 'SETTIMANALE', giorni: ['LUNEDI'] }), 'Ogni lunedì');
    assert.equal(descriviRicorrenza({ ricorrenza: 'SETTIMANALE', giorni: ['LUNEDI', 'GIOVEDI'] }), 'Ogni lunedì e giovedì');
    assert.equal(descriviRicorrenza({ ricorrenza: 'SETTIMANALE', giorni: ['LUNEDI', 'MERCOLEDI', 'VENERDI'] }), 'Ogni lunedì, mercoledì e venerdì');
    assert.equal(descriviRicorrenza({ ricorrenza: 'MENSILE', dal: '2026-12-07' }), 'Ogni mese, il giorno 7');
    assert.equal(descriviRicorrenza({ ricorrenza: 'TRIMESTRALE', dal: '2026-01-31' }), 'Ogni tre mesi, il giorno 31');
    assert.equal(descriviRicorrenza({ ricorrenza: 'NUOVA' }), 'NUOVA');
});

test('le date restano i giorni di calendario del server in ogni fuso del dispositivo', () => {
    const precedente = process.env.TZ;
    try {
        for (const fuso of ['Europe/Rome', 'America/Los_Angeles', 'Pacific/Kiritimati', 'UTC']) {
            process.env.TZ = fuso;
            assert.equal(dataLunga('2026-12-07'), '7 dicembre 2026', fuso);
            assert.equal(giornoAgenda('2026-03-29'), 'domenica 29 marzo', fuso);
            assert.equal(descriviRicorrenza({ ricorrenza: 'MENSILE', dal: '2026-12-01' }), 'Ogni mese, il giorno 1', fuso);
        }
    } finally {
        if (precedente === undefined) delete process.env.TZ;
        else process.env.TZ = precedente;
    }
});

test('il periodo mostra la fine solo se c’è', () => {
    assert.equal(descriviPeriodo({ dal: '2026-12-07', al: null }), 'dal 7 dicembre 2026');
    assert.equal(descriviPeriodo({ dal: '2026-12-07', al: '2027-03-31' }), 'dal 7 dicembre 2026 al 31 marzo 2027');
});

const occorrenza = (inizio, fine, modalita = 'IN_PRESENZA') =>
    ({ fasciaId: 1, misuraId: 7, ricorrenza: 'SETTIMANALE', modalita, inizio, fine });

test('le occorrenze del server si leggono nell’ora di Roma scritta nell’istante, con o senza secondi', () => {
    const lette = occorrenzeDi([
        occorrenza('2026-12-07T09:00:00+01:00', '2026-12-07T12:00:00+01:00'),
        occorrenza('2027-03-29T23:30+02:00', '2027-03-29T23:59+02:00'),
        { inizio: 'domani', fine: null }, null
    ]);
    assert.deepEqual(lette.map(({ data, oraInizio, oraFine }) => [data, oraInizio, oraFine]),
        [['2026-12-07', '09:00', '12:00'], ['2027-03-29', '23:30', '23:59']]);
    assert.equal(lette[0].fasciaId, 1);
    assert.deepEqual(occorrenzeDi({}), []);
    assert.equal(giornoBreve('2026-12-07'), 'lun 7 dic');
});

test('l’elenco compatto mostra le prime occorrenze e apre le altre spostando il focus', t => {
    const documento = documentoFinto();
    conGlobali(t, { document: documento });
    const occorrenze = occorrenzeDi([
        occorrenza('2026-12-07T09:00:00+01:00', '2026-12-07T12:00:00+01:00'),
        occorrenza('2026-12-08T15:00:00+01:00', '2026-12-08T17:00:00+01:00', 'A_DISTANZA'),
        occorrenza('2026-12-10T09:00:00+01:00', '2026-12-10T12:00:00+01:00')
    ]);
    const contenitore = new NodoFinto('div');
    contenitore.append(new NodoFinto('p'));
    disegnaOccorrenze(contenitore, occorrenze, o => testoOccorrenza(o, true), { limite: 2, attributi: { 'aria-label': 'Fasce' } });

    const [lista, tutte] = contenitore.children;
    assert.equal(lista.tagName, 'UL');
    assert.equal(lista.getAttribute('aria-label'), 'Fasce');
    assert.deepEqual(lista.children.map(riga => riga.hidden), [false, false, true]);
    assert.deepEqual(lista.children.map(riga => riga.textContent),
        ['Lun 7 dic09:00–12:00In presenza', 'Mar 8 dic15:00–17:00A distanza', 'Gio 10 dic09:00–12:00In presenza']);
    assert.equal(tutte.textContent, 'Mostra tutte (3)');

    tutte.dispatch('click');
    assert.deepEqual(lista.children.map(riga => riga.hidden), [false, false, false]);
    assert.equal(documento.activeElement, lista);
    assert.equal(contenitore.children.length, 1);
});

test('il modulo della fascia anticipa gli errori evidenti con i testi del server', () => {
    const valida = { ricorrenza: 'SETTIMANALE', giorni: ['LUNEDI'], oraInizio: '09:00', oraFine: '12:00', dal: '2026-12-07', al: null };
    assert.deepEqual(controllaFascia(valida), {});
    assert.deepEqual(controllaFascia({ ...valida, al: '2026-12-07' }), {});
    assert.deepEqual(controllaFascia({ ...valida, giorni: [] }), { giorni: 'Scegli almeno un giorno della settimana' });
    assert.deepEqual(controllaFascia({ ...valida, ricorrenza: 'MENSILE', giorni: [] }), {});
    assert.deepEqual(controllaFascia({ ...valida, oraInizio: '', oraFine: '' }),
        { oraInizio: "Indica l'orario di inizio", oraFine: "Indica l'orario di fine" });
    assert.deepEqual(controllaFascia({ ...valida, oraFine: '09:00' }), { oraFine: 'Indica un orario di fine successivo a quello di inizio' });
    assert.deepEqual(controllaFascia({ ...valida, dal: '' }), { dal: 'Indica il primo giorno di validità' });
    assert.deepEqual(controllaFascia({ ...valida, al: '2026-12-06' }), { al: 'Indica un ultimo giorno di validità non precedente al primo' });
});

function paginaAccordo(t, risposta) {
    const chiamate = [];
    conGlobali(t, {
        document: documentoFinto(),
        fetch: async url => {
            chiamate.push(url);
            return typeof risposta === 'function' ? risposta(url) : Response.json(risposta);
        }
    });
    const pannello = new NodoFinto('section');
    const stato = new NodoFinto('p');
    stato.dataset.fasceAccordoStato = '';
    const agenda = new NodoFinto('div');
    agenda.dataset.fasceAccordoAgenda = '';
    pannello.append(stato, agenda);
    const modalita = new NodoFinto('select');
    modalita.value = 'A_DISTANZA';
    const dataOra = new NodoFinto('input');
    const istanteFascia = new NodoFinto('input');
    istanteFascia.value = '';
    const eventiModalita = [];
    modalita.addEventListener('scelte:aggiorna', () => eventiModalita.push('scelte:aggiorna'));
    modalita.addEventListener('change', () => eventiModalita.push('change'));
    const form = { elements: { modalita, dataOra, istanteFascia } };
    return { pannello, form, stato, agenda, modalita, dataOra, istanteFascia, chiamate, eventiModalita };
}

test('scegliere una fascia imposta modalità, data e ora; una data scritta a mano la deseleziona', async t => {
    const pagina = paginaAccordo(t, [
        occorrenza('2026-12-07T09:00:00+01:00', '2026-12-07T12:00:00+01:00'),
        occorrenza('2026-12-08T15:30:00+01:00', '2026-12-08T17:00:00+01:00')
    ]);

    await collegaFasceAccordo(pagina.pannello, pagina.form, 'rich 1');

    assert.deepEqual(pagina.chiamate, ['/api/richieste/rich%201/fasce-accordo']);
    assert.equal(pagina.stato.textContent, 'In presenza. Sceglile qui o inserisci data e ora a mano.');
    const [lista] = pagina.agenda.children;
    assert.equal(lista.getAttribute('role'), 'radiogroup');
    assert.equal(lista.getAttribute('aria-labelledby'), 'fasce-accordo-titolo');
    const scelte = pagina.agenda.querySelectorAll('input');
    assert.equal(scelte.length, 2);
    assert.deepEqual(scelte.map(scelta => scelta.parentElement.textContent), ['Lun 7 dic09:00–12:00', 'Mar 8 dic15:30–17:00']);

    scelte[1].checked = true;
    await scelte[1].dispatch('change');
    assert.equal(pagina.modalita.value, 'IN_PRESENZA');
    assert.deepEqual(pagina.eventiModalita, ['scelte:aggiorna', 'change']);
    assert.equal(pagina.dataOra.value, '2026-12-08T15:30');
    assert.equal(pagina.istanteFascia.value, '2026-12-08T14:30:00.000Z');
    assert.match(pagina.stato.textContent, /martedì 8 dicembre alle 15:30/);

    pagina.dataOra.value = '2026-12-08T15:30';
    await pagina.dataOra.dispatch('input');
    assert.equal(scelte[1].checked, true);

    pagina.dataOra.value = '2026-12-07T10:00';
    await pagina.dataOra.dispatch('input');
    assert.equal(scelte[1].checked, false);
    assert.equal(pagina.istanteFascia.value, '', 'l’orario scritto a mano non porta l’istante della fascia');
});

test('fascia e orario scritto a mano valgono in ora di Roma con qualunque fuso del dispositivo, anche nella conferma', async t => {
    const precedente = process.env.TZ;
    t.after(() => {
        if (precedente === undefined) delete process.env.TZ;
        else process.env.TZ = precedente;
    });
    for (const fuso of ['America/New_York', 'Europe/Rome', 'Asia/Tokyo']) {
        process.env.TZ = fuso;
        const pagina = paginaAccordo(t, [occorrenza('2027-01-15T10:00:00+01:00', '2027-01-15T12:00:00+01:00')]);
        await collegaFasceAccordo(pagina.pannello, pagina.form, 'r');
        const [scelta] = pagina.agenda.querySelectorAll('input');
        scelta.checked = true;
        await scelta.dispatch('change');
        assert.equal(pagina.dataOra.value, '2027-01-15T10:00', fuso);
        const corpo = preparaAccordo({ modalita: pagina.modalita.value, dataOra: pagina.dataOra.value, istanteFascia: pagina.istanteFascia.value });
        assert.equal(corpo.dataOra, '2027-01-15T09:00:00.000Z', fuso);
        assert.match(descriviOraDiRoma(pagina.dataOra.value), /15 gennaio 2027.*10:00/, fuso);

        pagina.dataOra.value = '2027-01-15T10:30';
        await pagina.dataOra.dispatch('input');
        const scritto = preparaAccordo({ modalita: pagina.modalita.value, dataOra: pagina.dataOra.value, istanteFascia: pagina.istanteFascia.value });
        assert.equal(scritto.dataOra, '2027-01-15T10:30', fuso);
        assert.equal(istanteDaOraDiRoma(scritto.dataOra).toISOString(), '2027-01-15T09:30:00.000Z', fuso);
        assert.match(descriviOraDiRoma(pagina.dataOra.value), /15 gennaio 2027.*10:30/, fuso);
    }
});

test('un orario di Roma che il fuso del dispositivo salta resta lo stesso nel corpo e nella conferma', async t => {
    const precedente = process.env.TZ;
    t.after(() => {
        if (precedente === undefined) delete process.env.TZ;
        else process.env.TZ = precedente;
    });
    // Il 14 marzo 2027 New York passa all'ora legale: le 02:30 lì non esistono, a Roma sì.
    process.env.TZ = 'America/New_York';
    const pagina = paginaAccordo(t, [occorrenza('2027-03-14T02:30:00+01:00', '2027-03-14T04:00:00+01:00')]);
    await collegaFasceAccordo(pagina.pannello, pagina.form, 'r');
    const [scelta] = pagina.agenda.querySelectorAll('input');
    scelta.checked = true;
    await scelta.dispatch('change');
    assert.equal(pagina.dataOra.value, '2027-03-14T02:30');
    const corpo = preparaAccordo({ modalita: pagina.modalita.value, dataOra: pagina.dataOra.value, istanteFascia: pagina.istanteFascia.value });
    assert.equal(corpo.dataOra, '2027-03-14T01:30:00.000Z');
    assert.match(descriviOraDiRoma(pagina.dataOra.value), /14 marzo 2027.*02:30/);

    const scritto = preparaAccordo({ modalita: pagina.modalita.value, dataOra: '2027-03-14T02:30', istanteFascia: '' });
    assert.equal(scritto.dataOra, '2027-03-14T02:30');
    assert.equal(istanteDaOraDiRoma(scritto.dataOra).toISOString(), '2027-03-14T01:30:00.000Z');
});

test('la fascia nell’ora ripetuta al ritorno dell’ora solare parte con il suo istante esatto', async t => {
    const pagina = paginaAccordo(t, [occorrenza('2026-10-25T02:30:00+01:00', '2026-10-25T03:30:00+01:00')]);
    await collegaFasceAccordo(pagina.pannello, pagina.form, 'r');
    const [scelta] = pagina.agenda.querySelectorAll('input');
    scelta.checked = true;
    await scelta.dispatch('change');
    assert.equal(pagina.dataOra.value, '2026-10-25T02:30');
    const corpo = preparaAccordo({ modalita: pagina.modalita.value, dataOra: pagina.dataOra.value, istanteFascia: pagina.istanteFascia.value });
    // Scritta a mano, la stessa ora varrebbe la prima occorrenza, ancora in ora legale.
    assert.equal(corpo.dataOra, '2026-10-25T01:30:00.000Z');
    assert.equal(istanteDaOraDiRoma(pagina.dataOra.value).toISOString(), '2026-10-25T00:30:00.000Z');
});

test('senza fasce o con un errore il Banco inserisce data e ora a mano', async t => {
    const vuota = paginaAccordo(t, []);
    await collegaFasceAccordo(vuota.pannello, vuota.form, 'r');
    assert.match(vuota.stato.textContent, /Nessuna fascia/);
    assert.equal(vuota.agenda.children.length, 0);

    const errore = paginaAccordo(t, () => new Response('{}', { status: 500, headers: { 'Content-Type': 'application/json' } }));
    await collegaFasceAccordo(errore.pannello, errore.form, 'r');
    assert.match(errore.stato.textContent, /Fasce non disponibili/);
});

test('senza pannello (richiesta non affidata a una OPT) non chiama il server', async t => {
    const pagina = paginaAccordo(t, []);
    await collegaFasceAccordo(null, pagina.form, 'r');
    assert.deepEqual(pagina.chiamate, []);
});
