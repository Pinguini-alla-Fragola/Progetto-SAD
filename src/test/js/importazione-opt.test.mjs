/*
 * Importazione CSV delle OPT dentro «Nuova OPT»: appena scelto, il file si controlla sul server senza salvare nulla;
 * l'importazione si avvia solo per il file controllato e con almeno una riga da creare o aggiornare.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { NodoFinto, OpzioneFinta } from './supporto/dom-finto.mjs';
import { attendiGiri, rispostaInSospeso, sostituisciGlobali } from './supporto/ambiente.mjs';
import { initImportazioneOpt, riepilogoVerifica } from '../../main/resources/static/js/importazione-opt.js';

test('riepilogo del controllo: conta gli esiti previsti e dice quando non c’è niente da importare', () => {
    const righe = [{ esito: 'CREATA' }, { esito: 'CREATA' }, { esito: 'AGGIORNATA' }, { esito: 'INVARIATA' }, { esito: 'SCARTATA' }];
    assert.deepEqual(riepilogoVerifica(righe), {
        testo: 'Su 5 righe: 2 nuove, 1 da aggiornare, 1 invariata, 1 con errori.', daImportare: 3
    });
    assert.deepEqual(riepilogoVerifica([{ esito: 'SCARTATA' }]), {
        testo: 'Su 1 riga: 0 nuove, 0 da aggiornare, 0 invariate, 1 con errori. '
            + 'Non c’è niente da importare. Correggi il file e caricalo di nuovo.',
        daImportare: 0
    });
    assert.deepEqual(riepilogoVerifica([]), { testo: 'Il file non contiene righe da importare.', daImportare: 0 });
});

function prepara(t, risposte) {
    const form = new NodoFinto('form', { id: 'csv' });
    const fieldset = new NodoFinto('fieldset', { classe: 'campi-form' });
    fieldset.disabled = true;
    const etichetta = new NodoFinto('label', { classe: 'area-file' });
    const file = Object.assign(new NodoFinto('input'), { type: 'file', name: 'file', files: [] });
    const nomeFile = Object.assign(new NodoFinto('span'), { hidden: true });
    nomeFile.setAttribute('data-nome-file', '');
    etichetta.append(nomeFile, file);
    const pronto = new NodoFinto('p', { id: 'csv-file-pronto' });
    pronto.setAttribute('data-csv-passo', '');
    const pulsanti = new NodoFinto('div', { classe: 'form-submit' });
    const invio = Object.assign(new NodoFinto('button'), { type: 'submit' });
    const esito = new NodoFinto('p', { classe: 'picus-esito' });
    const annulla = new NodoFinto('button', { id: 'csv-annulla' });
    annulla.setAttribute('data-csv-annulla', '');
    pulsanti.append(invio, annulla, esito);
    fieldset.append(etichetta, pronto, pulsanti);
    form.append(fieldset);
    form.reset = () => { file.files = []; };
    const rapporto = Object.assign(new NodoFinto('div', { id: 'rapporto-csv' }), { hidden: true });

    sostituisciGlobali(t, {
        document: {
            activeElement: null,
            createElement: tag => new NodoFinto(tag),
            createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: String(testo) }),
            getElementById: id => ({ csv: form, 'rapporto-csv': rapporto })[id] ?? null
        },
        FormData: class { append(nome, valore) { this[nome] = valore; } },
        Option: OpzioneFinta,
        CustomEvent: class { constructor(tipo, opzioni) { Object.assign(this, { type: tipo }, opzioni); } }
    });
    const chiamate = [];
    t.mock.method(globalThis, 'fetch', async (url, opzioni = {}) => {
        if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
        chiamate.push({ url, metodo: opzioni.method, file: opzioni.body?.file,
            controllo: opzioni.headers['X-Picus-Controllo-CSV'] });
        const risposta = risposte[url];
        if (!risposta) throw new Error('URL imprevisto: ' + url);
        return typeof risposta === 'function' ? risposta() : risposta.clone();
    });
    const mutazioni = [];
    initImportazioneOpt({ onMutazioneConfermata: async () => mutazioni.push('account') });
    const scegli = async (nome, dimensione = 120) => {
        file.files = nome ? [{ name: nome, size: dimensione }] : [];
        await file.dispatch('change');
        await attendiGiri();
    };
    return { form, fieldset, file, nomeFile, pronto, invio, annulla, esito, rapporto, chiamate, mutazioni, scegli };
}

const CONFRONTO = {
    codiceStruttura: 'A-01', nome: { attuale: 'Ente', nelFile: '<Ente nuovo>' },
    comune: { attuale: 'napoli', nelFile: 'portici' }, rimuoveSede: true,
    email: { attuale: 'attuale@picus.test', nelFile: 'nuova@picus.test' }
};

test('Il Banco confronta i valori, annulla e sostituisce il file senza confermare o conservare i dati precedenti', async t => {
    const risposte = [
        { righe: [{ numeroRiga: 2, esito: 'AGGIORNATA' }], confronti: { 2: CONFRONTO } },
        { righe: [{ numeroRiga: 2, esito: 'SCARTATA', motivi: ['Email occupata'] }], confronti: {} }
    ];
    const ui = prepara(t, { '/api/opt/importazioni/verifica': () => Response.json(risposte.shift()) });
    await ui.scegli('vecchio.csv');
    assert.match(ui.rapporto.textContent, /A-01.*Attuale in PICUS.*Ente.*Nel file.*<Ente nuovo>/);
    assert.match(ui.rapporto.textContent, /napoli.*portici.*indirizzo e coordinate/);
    assert.match(ui.rapporto.textContent, /attuale@picus.test.*nuova@picus.test.*dettaglio/);
    assert.equal(ui.invio.disabled, false);
    await ui.annulla.dispatch('click');
    assert.equal(ui.rapporto.hidden, true);
    assert.equal(ui.rapporto.textContent, '');
    assert.ok(document.activeElement === ui.file);
    assert.equal(ui.invio.disabled, true);
    await ui.scegli('scarto.csv');
    assert.match(ui.rapporto.textContent, /Email occupata/);
    assert.doesNotMatch(ui.rapporto.textContent, /Nel file|A-01/);
    assert.equal(ui.invio.disabled, true);
    assert.equal(ui.chiamate.length, 2);
    assert.notEqual(ui.chiamate[0].controllo, ui.chiamate[1].controllo);
    assert.deepEqual(ui.mutazioni, []);
});

test('La sola differenza di email non abilita la conferma e un controllo annullato resta chiuso', async t => {
    const lenta = rispostaInSospeso();
    const confronto = { ...CONFRONTO, nome: { attuale: 'A', nelFile: 'A' },
        comune: { attuale: 'napoli', nelFile: 'napoli' }, rimuoveSede: false };
    const risposte = [Response.json({ righe: [{ numeroRiga: 2, esito: 'INVARIATA' }], confronti: { 2: confronto } }),
        lenta.risposta];
    const ui = prepara(t, { '/api/opt/importazioni/verifica': () => risposte.shift() });
    await ui.scegli('email.csv');
    assert.match(ui.rapporto.textContent, /da gestire separatamente/);
    assert.doesNotMatch(ui.rapporto.textContent, /rimuoverà/);
    assert.equal(ui.invio.disabled, true);
    await ui.scegli('altro.csv');
    assert.equal(ui.rapporto.hidden, true);
    await ui.annulla.dispatch('click');
    lenta.consegna(Response.json(PREVISTE));
    await attendiGiri();
    assert.equal(ui.invio.disabled, true);
    assert.equal(ui.annulla.hidden, true);
    assert.equal(ui.rapporto.hidden, true);
});

const PREVISTE = {
    righe: [
        { numeroRiga: 2, esito: 'CREATA', motivi: [] },
        { numeroRiga: 3, esito: 'SCARTATA', motivi: ['Il comune indicato non esiste nel catalogo'] }
    ]
};

const UN_MIB = 1024 * 1024;

test('le istruzioni e il manuale dicono i due limiti del file, per le OPT e per gli operatori', () => {
    const limiti = /1 MB e 1\.000 righe/g;
    for (const pagina of ['banco/dashboard.html', 'aiuto/manuale-banco.html']) {
        const testo = readFileSync(new URL('../../main/resources/templates/' + pagina, import.meta.url), 'utf8')
            .replace(/\s+/g, ' ');
        assert.equal(testo.match(limiti)?.length, 2, pagina);
    }
});

test('#672 · un CSV da 1 MiB arriva al controllo del Banco', async t => {
    const ui = prepara(t, { '/api/opt/importazioni/verifica': Response.json(PREVISTE) });

    await ui.scegli('al-limite.csv', UN_MIB);

    assert.deepEqual(ui.chiamate.map(c => c.url), ['/api/opt/importazioni/verifica'], 'solo il controllo');
    assert.equal(ui.invio.disabled, false, 'la riga valida si può importare');
});

test('#672 · un byte in più ferma il file nel browser e indica il limite sul campo', async t => {
    const ui = prepara(t, {});

    await ui.scegli('eccessivo.csv', UN_MIB + 1);

    assert.equal(ui.file.getAttribute('aria-invalid'), 'true', 'campo segnalato come non valido');
    assert.match(ui.file.parentElement.textContent, /1 MB/, 'limite visibile');
    assert.equal(ui.invio.disabled, true, 'conferma indisponibile');
    assert.deepEqual(ui.chiamate, [], 'nessun invio al server');
});

test('#672 · sostituire il CSV verificato con uno omonimo richiede il nuovo confronto prima di confermare', async t => {
    const seconda = rispostaInSospeso();
    const risposte = [
        Response.json({ righe: [{ numeroRiga: 2, esito: 'AGGIORNATA' }], confronti: { 2: CONFRONTO } }),
        seconda.risposta
    ];
    const ui = prepara(t, {
        '/api/opt/importazioni/verifica': () => risposte.shift(),
        '/api/opt/importazioni': Response.json(PREVISTE)
    });
    await ui.scegli('opt.csv');
    assert.equal(ui.invio.disabled, false, 'il primo file è confermabile');

    await ui.scegli('opt.csv');
    await ui.form.dispatch('submit');

    assert.equal(ui.rapporto.hidden, true, 'il confronto precedente scompare');
    assert.equal(ui.invio.disabled, true, 'in attesa del secondo confronto');
    assert.deepEqual(ui.chiamate.map(c => c.url), ['/api/opt/importazioni/verifica', '/api/opt/importazioni/verifica'],
        'neanche il submit diretto conferma il file in attesa');
    seconda.consegna(Response.json(PREVISTE));
    await attendiGiri();
    await ui.form.dispatch('submit');

    const [prima, nuova, conferma] = ui.chiamate;
    assert.notEqual(nuova.controllo, prima.controllo, 'verifiche distinte');
    assert.equal(conferma.url, '/api/opt/importazioni', 'conferma dell’importazione');
    assert.equal(conferma.file, nuova.file, 'esattamente il secondo file');
    assert.equal(conferma.controllo, nuova.controllo, 'identificativo del secondo controllo');
});

test('scelto il file, il controllo mostra l’esito previsto di ogni riga e abilita l’importazione', async t => {
    const ui = prepara(t, { '/api/opt/importazioni/verifica': Response.json(PREVISTE) });
    assert.equal(ui.fieldset.disabled, false);
    assert.equal(ui.invio.disabled, true, 'senza file controllato non si importa');

    await ui.scegli('opt.csv');

    assert.equal(ui.chiamate.length, 1);
    const [{ controllo, ...richiesta }] = ui.chiamate;
    assert.ok(controllo);
    assert.deepEqual(richiesta, { url: '/api/opt/importazioni/verifica', metodo: 'POST', file: ui.file.files[0] });
    assert.equal(ui.nomeFile.textContent, 'opt.csv', 'il campo file è invisibile: il nome scelto compare nella zona');
    assert.equal(ui.nomeFile.hidden, false);
    assert.equal(ui.pronto.textContent, 'Su 2 righe: 1 nuova, 0 da aggiornare, 0 invariate, 1 con errori.');
    assert.equal(ui.rapporto.hidden, false);
    assert.match(ui.rapporto.textContent, /Riga 2.*Nuova/);
    assert.match(ui.rapporto.textContent, /Riga 3.*Con errori.*Il comune indicato non esiste nel catalogo/);
    assert.equal(ui.invio.disabled, false);
});

test('un file senza righe da importare resta bloccato: si corregge e si carica di nuovo', async t => {
    const ui = prepara(t, {
        '/api/opt/importazioni/verifica': Response.json({ righe: [{ numeroRiga: 2, esito: 'INVARIATA', motivi: [] }] })
    });
    await ui.scegli('opt.csv');

    assert.match(ui.pronto.textContent, /Non c’è niente da importare/);
    assert.equal(ui.invio.disabled, true);
    await ui.form.dispatch('submit');
    assert.equal(ui.chiamate.filter(chiamata => chiamata.url === '/api/opt/importazioni').length, 0);
});

test('un file illeggibile: il motivo del server compare sul campo e l’importazione resta bloccata', async t => {
    const ui = prepara(t, {
        '/api/opt/importazioni/verifica': Response.json({ messaggio: 'Manca la colonna email.' }, { status: 400 })
    });
    await ui.scegli('rotto.csv');

    assert.equal(ui.file.getAttribute('aria-invalid'), 'true');
    assert.match(ui.file.parentElement.textContent, /Manca la colonna email\./);
    assert.equal(ui.invio.disabled, true);
});

test('la risposta di un controllo superato da un file scelto dopo non conta', async t => {
    const primo = rispostaInSospeso();
    let chiamata = 0;
    const ui = prepara(t, {
        '/api/opt/importazioni/verifica': () => (++chiamata === 1
            ? primo.risposta
            : Response.json({ righe: [{ numeroRiga: 2, esito: 'SCARTATA', motivi: ['Email non valida'] }] }))
    });
    const primoControllo = ui.scegli('vecchio.csv');
    await ui.scegli('nuovo.csv');
    primo.consegna(Response.json(PREVISTE));
    await primoControllo;

    assert.match(ui.pronto.textContent, /^Su 1 riga: 0 nuove/);
    assert.equal(ui.invio.disabled, true, 'vale il controllo del file scelto per ultimo');
});

test('un controllo che finisce dopo il passaggio a «Una alla volta» non mostra il rapporto sotto l’altro modulo', async t => {
    const sospesa = rispostaInSospeso();
    const ui = prepara(t, { '/api/opt/importazioni/verifica': () => sospesa.risposta });
    const controllo = ui.scegli('opt.csv');
    ui.form.hidden = true;
    sospesa.consegna(Response.json(PREVISTE));
    await controllo;

    assert.equal(ui.rapporto.hidden, true, 'il rapporto appartiene alla modalità CSV');
    assert.match(ui.rapporto.textContent, /Riga 2.*Nuova/, 'resta pronto per il rientro in modalità CSV');
    assert.equal(ui.file.files[0].name, 'opt.csv', 'il file scelto si conserva');
    assert.equal(ui.invio.disabled, false);
});

test('importato il file controllato, l’elenco Account si aggiorna e per un altro file serve un nuovo controllo', async t => {
    const ui = prepara(t, {
        '/api/opt/importazioni/verifica': Response.json(PREVISTE),
        '/api/opt/importazioni': Response.json(PREVISTE)
    });
    await ui.scegli('opt.csv');
    await ui.form.dispatch('submit');

    assert.deepEqual(ui.chiamate.map(chiamata => chiamata.url), ['/api/opt/importazioni/verifica', '/api/opt/importazioni']);
    assert.ok(ui.chiamate[0].controllo);
    assert.equal(ui.chiamate[1].controllo, ui.chiamate[0].controllo);
    assert.equal(ui.esito.textContent, 'Importazione completata su 2 righe: 1 creata, 0 aggiornate, 0 invariate, 1 scartata.');
    assert.match(ui.rapporto.textContent, /Riga 2.*Creata/);
    assert.deepEqual(ui.mutazioni, ['account']);
    assert.equal(ui.invio.disabled, true);
    assert.equal(ui.pronto.textContent, 'Prima dell’importazione vedi quante righe sono valide e quali hanno errori.');
    assert.equal(ui.nomeFile.hidden, true);
});
