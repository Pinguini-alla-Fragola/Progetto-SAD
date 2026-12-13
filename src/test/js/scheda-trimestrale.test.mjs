/*
 * #363-#366 · Scheda trimestrale di operatori e OPT: lettura alla prima apertura della sezione, invio dei numeri
 * scritti all'italiana, controllo di formato senza rete, errori del server accanto ai campi e rettifica con la versione
 * letta. Il modulo è quello del frammento scheda-trimestrale.html, ridotto ai nodi che il codice cerca. Dati sintetici.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { ascoltatoriDocumento } from './supporto/ascoltatori-documento.mjs';
import { attendiGiri, sostituisciGlobali } from './supporto/ambiente.mjs';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';
import { initSchedaTrimestrale } from '../../main/resources/static/js/scheda-trimestrale.js';

const SCHEDE = '/api/monitoraggio/schede';
const TERZO = { anno: 2026, numero: 3 };
const SECONDO = { anno: 2026, numero: 2 };
const ID = '00000000-0000-4000-8000-000000000366';
const ATTIVITA = {
    nuclei: { incontrati: 1056, serviziPubblici: 9, serviziPrivati: 3 },
    destinatari: { donne: 31, uomini: 27 },
    eta: { minori: 12, da18a29: 9, da30a64: 29, da65: 8 },
    diCui: { disabilita: 4, paesiTerzi: 6, stranieriMinoranze: 9, senzaDimora: 2 }
};
const SCRITTI = {
    'nuclei-incontrati': '1.056', 'nuclei-serviziPubblici': '9', 'nuclei-serviziPrivati': '3',
    'destinatari-donne': '31', 'destinatari-uomini': '27',
    'eta-minori': '12', 'eta-da18a29': '9', 'eta-da30a64': '29', 'eta-da65': '8',
    'diCui-disabilita': '4', 'diCui-paesiTerzi': '6', 'diCui-stranieriMinoranze': '9', 'diCui-senzaDimora': '2'
};
const INQUADRAMENTO = { luogoNascita: 'Napoli', dataNascita: '1985-08-01', contratto: 'PART_TIME_INDETERMINATO',
    livello: 'D1', costoOrario: 18.4 };
/** Figure professionali del Banco, nell'ordine del suo elenco. */
const ASSISTENTE = '6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0001';
const PSICOLOGO = '6f1c1a52-6a8f-4c1e-9b0a-0f6d2a1e0002';
const EDUCATORE = '50000000-0000-4000-8000-000000000001';
const FIGURE = [{ id: ASSISTENTE, nome: 'Assistente sociale', attiva: true },
    { id: PSICOLOGO, nome: 'Psicologo', attiva: true }, { id: EDUCATORE, nome: 'Educatore professionale', attiva: true }];
const DICHIARATE = [{ figura: PSICOLOGO, nome: 'Psicologo', ore: 90 },
    { figura: EDUCATORE, nome: 'Educatore professionale', ore: 36.5 }];
const ANAGRAFICA = { nome: 'Marco', cognome: 'Esposito', codiceFiscale: 'SPSMRC85M01F839K' };
const CHIUSA = { stato: 'CHIUSA', scadenza: null, aperta: false };

const attendi = () => attendiGiri(8);

/** Il form del frammento con i soli nodi che il modulo cerca, nello stesso ordine. */
function formScheda(tipo) {
    const dato = (tag, nome, proprieta = {}) => {
        const nodo = Object.assign(new NodoFinto(tag), proprieta);
        nodo.setAttribute(`data-${nome}`, '');
        return nodo;
    };
    const campo = (tag, name, type = 'text') => {
        const etichetta = new NodoFinto('label');
        etichetta.append(Object.assign(new NodoFinto(tag), { name, type }));
        return etichetta;
    };
    const form = new NodoFinto('form', { id: 'scheda-trimestrale' });
    form.dataset.tipo = tipo;
    form.elements = { namedItem: nome => form.querySelector(`[name="${nome}"]`) };
    const inviata = dato('section', 'scheda-inviata', { hidden: true });
    inviata.append(dato('strong', 'inviata-quando'), dato('p', 'inviata-rettifica'), dato('button', 'rettifica'),
        dato('a', 'scarica'));
    const campi = dato('fieldset', 'scheda-campi', { disabled: true, className: 'mon-campi' });
    if (tipo === 'OPERATORE') {
        const fissi = new NodoFinto('section', { classe: 'dati-fissi' });
        fissi.append(dato('button', 'modifica-inquadramento', { hidden: true }), dato('dl', 'dati-fissi'));
        const inquadramento = dato('fieldset', 'inquadramento', { hidden: true });
        inquadramento.append(campo('input', 'luogoNascita'), campo('input', 'dataNascita', 'date'),
            campo('select', 'contratto'), campo('select', 'livello'), campo('input', 'costoOrario'));
        // Figure professionali e ore: la vista vuota e quella con le voci, ognuna con «Aggiungi una figura».
        const aggiungi = () => dato('button', 'aggiungi-figura', { type: 'button' });
        const vuote = dato('div', 'voci-vuote');
        vuote.append(aggiungi());
        const piede = dato('div', 'voci-piede', { hidden: true });
        piede.append(aggiungi(), dato('strong', 'ore-totale'));
        const figure = dato('fieldset', 'figure');
        figure.append(vuote, dato('p', 'voci-aiuto', { hidden: true }), dato('div', 'voci-intestazione', { hidden: true }),
            dato('ul', 'voci', { hidden: true }), piede);
        campi.append(fissi, inquadramento, figure);
    }
    const invio = new NodoFinto('div', { classe: 'form-submit invio' });
    invio.append(dato('p', 'invio-nota'), dato('button', 'annulla-rettifica', { hidden: true }), dato('button', 'invia'));
    campi.append(dato('div', 'attivita'), invio);
    const periodo = dato('div', 'periodo');
    const anno = dato('select', 'periodo-anno', { name: 'anno' });
    periodo.append(anno, ...[1, 2, 3, 4].map(numero => {
        const pulsante = new NodoFinto('button', { type: 'button' });
        pulsante.setAttribute('data-trimestre', String(numero));
        pulsante.dataset.trimestre = String(numero);
        return pulsante;
    }));
    // Stato ed esito hanno la classe del frammento: pulire gli errori dei campi non li toglie.
    form.append(dato('h2', 'scheda-titolo'), dato('p', 'scheda-mesi'), periodo,
        dato('p', 'scheda-stato', { className: 'picus-esito' }), inviata, campi,
        dato('p', 'scheda-esito', { className: 'picus-esito' }));
    return form;
}

/**
 * Pagina con la sezione della scheda e un server che risponde con {@code risposte[metodo]}; registra le chiamate.
 *
 * @param {Record<string, (url: string, corpo: object) => Response>} risposte per metodo
 */
function paginaScheda(t, tipo, risposte) {
    const form = formScheda(tipo);
    const sezione = new NodoFinto('section', { id: tipo === 'OPT' ? 'monitoraggio' : 'schede' });
    form.closest = selettore => (selettore === '.area-panel' ? sezione : null);
    const vista = Object.assign(new NodoFinto('div', { id: 'scheda-view-inviate' }), { hidden: true });
    const elenco = new NodoFinto('div', { id: 'schede-inviate' });
    const perId = new Map([form, vista, elenco, new NodoFinto('button', { id: 'scheda-tab-compila' })]
        .map(nodo => [nodo.id, nodo]));
    const documento = {
        getElementById: id => perId.get(id) ?? null,
        createElement: tag => new NodoFinto(tag),
        createElementNS: (_, tag) => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { _testo: String(testo) }),
        querySelector: () => null,
        body: new NodoFinto('body'),
        activeElement: null,
        ...ascoltatoriDocumento()
    };
    const chiamate = [];
    sostituisciGlobali(t, {
        document: documento,
        fetch: async (url, opzioni = {}) => {
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
            const metodo = opzioni.method ?? 'GET';
            const corpo = opzioni.body ? JSON.parse(opzioni.body) : undefined;
            chiamate.push({ metodo, url, corpo });
            return risposte[metodo](url, corpo);
        }
    });
    const iscrizioni = [];
    const modulo = initSchedaTrimestrale(documento, {
        segui: (argomento, aggiorna) => { iscrizioni.push({ argomento, aggiorna }); return () => {}; }
    });
    const controllo = nome => form.elements.namedItem(nome);
    const nodo = nome => form.querySelector(`[data-${nome}]`);
    return {
        form, modulo, chiamate, controllo, nodo, iscrizioni, vista, elenco,
        /** Novità del monitoraggio segnalata dal server. */
        segnale: () => Promise.all(iscrizioni.map(({ aggiorna }) => aggiorna({ automatica: true, segnale: true }))),
        /** La sezione diventa visibile: il modulo si legge la prima volta. */
        mostra: async () => {
            pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: sezione }, documento);
            await attendi();
        },
        scrivi: async valori => {
            for (const [nome, valore] of Object.entries(valori)) controllo(nome).value = valore;
            await form.dispatch('input', { target: controllo(Object.keys(valori)[0]) });
        },
        invia: async () => {
            await form.dispatch('submit');
            await attendi();
        },
        /** «Aggiungi una figura», quello che si vede: nella vista vuota o sotto le voci. */
        aggiungi: async () => {
            const pulsante = form.querySelectorAll('[data-aggiungi-figura]').find(nodo => !nodo.parentElement.hidden);
            await pulsante.dispatch('click');
            await attendi();
        },
        /** Il pulsante che toglie la voce in quella posizione. */
        togli: async indice => {
            await form.querySelector('[data-voci]').children[indice].querySelector('.togli').dispatch('click');
            await attendi();
        },
        voci: () => form.querySelector('[data-voci]').children,
        totale: () => form.querySelector('[data-ore-totale]').textContent,
        errore: nome => controllo(nome).parentElement.querySelector('.picus-errore')?.textContent ?? null
    };
}

/**
 * Il server manda con il modulo l'ultimo trimestre concluso, qui il terzo del 2026, e i trimestri già inviati, qui il
 * secondo: sono i soli che si aprono.
 */
const modulo = (tipo, campi = {}) => ({ tipo, trimestre: TERZO, anagrafica: null, inquadramento: null,
    figure: tipo === 'OPERATORE' ? FIGURE : [], inviata: null, rettifica: CHIUSA, ultimoConcluso: TERZO,
    primo: { anno: 2000, numero: 1 }, inviati: [SECONDO], ...campi });
/** Il pulsante di un trimestre, da 1 a 4. */
const pulsante = (pagina, numero) => pagina.nodo('periodo').querySelector(`[data-trimestre="${numero}"]`);
/** Anno e trimestre scelti nel selettore, come «2026-3». */
const periodoScelto = pagina => {
    const premuto = [...pagina.nodo('periodo').querySelectorAll('[data-trimestre]')]
        .find(nodo => nodo.getAttribute('aria-pressed') === 'true');
    return `${pagina.nodo('periodo-anno').value}-${premuto?.dataset.trimestre}`;
};
const scheda = (tipo, campi = {}) => ({ id: ID, tipo, trimestre: TERZO, inviataIl: '2026-10-05T08:30:00Z', versione: 1,
    rettificataIl: null, anagrafica: null, inquadramento: null, figure: [], ore: null, attivita: ATTIVITA, ...campi });

test('un’OPT legge il trimestre alla prima apertura, invia i conteggi e li vede in sola lettura', async t => {
    const pagina = paginaScheda(t, 'OPT', {
        GET: () => Response.json(modulo('OPT')),
        POST: () => Response.json(scheda('OPT'), { status: 201 })
    });
    assert.deepEqual(pagina.chiamate, [], 'finché la sezione è nascosta non si legge nulla');

    await pagina.mostra();
    assert.deepEqual(pagina.chiamate.map(({ metodo, url }) => [metodo, url]), [['GET', `${SCHEDE}/modulo`]]);
    assert.equal(pagina.nodo('scheda-titolo').textContent, 'Conteggi del 3º trimestre 2026');
    assert.equal(pagina.nodo('scheda-mesi').textContent, 'Luglio, agosto e settembre');
    assert.equal(periodoScelto(pagina), '2026-3');
    assert.equal(pagina.nodo('scheda-campi').disabled, false);
    assert.equal(pagina.nodo('scheda-inviata').hidden, true);
    assert.equal(pagina.nodo('invia').textContent, 'Invia i conteggi');

    await pagina.scrivi(SCRITTI);
    const somma = pagina.form.querySelector('.somma strong');
    assert.equal(somma.textContent, '58');
    const verifica = pagina.form.querySelector('.verifica');
    assert.equal(verifica.textContent, 'Le fasce d’età fanno 58, come donne più uomini.');
    assert.ok(verifica.classList.contains('verifica-ok'));

    await pagina.invia();
    const invio = pagina.chiamate.at(-1);
    assert.equal(invio.metodo, 'POST');
    assert.equal(invio.url, `${SCHEDE}?anno=2026&trimestre=3`);
    assert.deepEqual(invio.corpo, { attivita: ATTIVITA }, '«1.056» arriva come 1056 e le OPT non mandano altro');
    assert.equal(pagina.nodo('scheda-esito').textContent, 'Conteggi inviati.');
    assert.equal(pagina.nodo('scheda-campi').disabled, true);
    assert.equal(pagina.nodo('scheda-inviata').hidden, false);
    assert.match(pagina.nodo('inviata-quando').textContent, /^Inviata il .*2026/);
    assert.equal(pagina.nodo('inviata-rettifica').textContent,
        'Il Banco non ha aperto le rettifiche: i conteggi inviati restano come sono.');
    assert.equal(pagina.nodo('rettifica').disabled, true);
    assert.equal(pagina.nodo('scarica').href, `${SCHEDE}/${ID}/excel`);
    assert.equal(pagina.form.querySelector('.invio').hidden, true);

    await pagina.mostra();
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'GET').length, 1, 'riaprire la sezione non rilegge');
});

test('un numero scritto male si segnala sul campo e non parte nessuna richiesta', async t => {
    const pagina = paginaScheda(t, 'OPT', { GET: () => Response.json(modulo('OPT')) });
    await pagina.mostra();
    await pagina.scrivi({ ...SCRITTI, 'destinatari-uomini': 'ventisette', 'diCui-senzaDimora': '1,5' });
    await pagina.invia();

    assert.deepEqual(pagina.chiamate.map(({ metodo }) => metodo), ['GET']);
    assert.equal(pagina.controllo('destinatari-uomini').getAttribute('aria-invalid'), 'true');
    assert.equal(pagina.errore('destinatari-uomini'), 'Usa un numero intero, anche 0.');
    assert.equal(pagina.errore('diCui-senzaDimora'), 'Usa un numero intero, anche 0.');
    assert.equal(pagina.nodo('scheda-esito').textContent, 'Controlla i campi evidenziati.');
    assert.equal(pagina.form.querySelector('.somma strong').textContent, '—', 'senza tutti i numeri non c’è somma');
});

test('l’operatore ritrova i suoi dati, e gli errori del server vanno sulle fasce e sull’inquadramento', async t => {
    const pagina = paginaScheda(t, 'OPERATORE', {
        GET: () => Response.json(modulo('OPERATORE', { anagrafica: ANAGRAFICA, inquadramento: INQUADRAMENTO })),
        POST: () => Response.json({ messaggio: 'Controlla i campi evidenziati.', campi: {
            'attivita.eta': 'Le fasce d\'età fanno 57: devono fare 58, come donne più uomini.',
            'inquadramento.costoOrario': 'Usa un importo fino a 9.999,99 €, con al massimo due decimali.'
        } }, { status: 400 })
    });
    await pagina.mostra();

    assert.equal(pagina.nodo('scheda-titolo').textContent, 'Scheda del 3º trimestre 2026');
    assert.equal(pagina.nodo('inquadramento').hidden, true, 'un inquadramento già noto resta chiuso');
    assert.equal(pagina.nodo('modifica-inquadramento').hidden, false);
    const fissi = pagina.nodo('dati-fissi').children.map(riga => riga.children.map(nodo => nodo.textContent));
    assert.deepEqual(fissi, [['Nome e cognome', 'Marco Esposito'], ['Codice fiscale', 'SPSMRC85M01F839K'],
        ['Nato a', 'Napoli, 1 agosto 1985'], ['Contratto', 'Dipendente part-time, indeterminato'], ['Livello', 'D1'],
        ['Costo orario lordo', '18,40 €']]);
    assert.equal(pagina.controllo('costoOrario').value, '18,4', 'il costo si riscrive con la virgola');

    await pagina.aggiungi();
    await pagina.scrivi({ ...SCRITTI, 'figura-0': PSICOLOGO, 'ore-0': '126,5' });
    await pagina.invia();
    const invio = pagina.chiamate.at(-1);
    assert.equal(invio.metodo, 'POST');
    assert.deepEqual(invio.corpo, { inquadramento: INQUADRAMENTO, figure: [{ figura: PSICOLOGO, ore: 126.5 }],
        attivita: ATTIVITA });

    const verifica = pagina.form.querySelector('.verifica');
    assert.equal(verifica.textContent, 'Le fasce d\'età fanno 57: devono fare 58, come donne più uomini.');
    assert.ok(verifica.classList.contains('verifica-no'));
    assert.equal(pagina.controllo('eta-da65').getAttribute('aria-invalid'), 'true');
    assert.equal(pagina.nodo('inquadramento').hidden, false, 'l’errore sull’inquadramento lo riapre');
    assert.equal(pagina.errore('costoOrario'), 'Usa un importo fino a 9.999,99 €, con al massimo due decimali.');
    assert.equal(pagina.nodo('scheda-esito').textContent, 'Controlla i campi evidenziati.');
    assert.equal(pagina.nodo('scheda-campi').disabled, false, 'i dati scritti restano da correggere');
});

test('con le rettifiche aperte la scheda inviata si corregge con la versione letta, e Annulla la ripristina', async t => {
    const inviata = scheda('OPERATORE', { versione: 2, anagrafica: ANAGRAFICA, inquadramento: INQUADRAMENTO,
        figure: DICHIARATE, ore: 126.5 });
    const aperta = { stato: 'APERTA', scadenza: null, aperta: true };
    const pagina = paginaScheda(t, 'OPERATORE', {
        GET: () => Response.json(modulo('OPERATORE', { anagrafica: ANAGRAFICA, inquadramento: INQUADRAMENTO, inviata,
            rettifica: aperta })),
        PUT: (_, corpo) => Response.json({ ...inviata, ...corpo, versione: 3, rettificataIl: '2026-10-20T09:00:00Z' })
    });
    await pagina.mostra();
    assert.equal(pagina.nodo('scheda-campi').disabled, true);
    assert.equal(pagina.nodo('inviata-rettifica').textContent,
        'Puoi correggere la scheda inviata: il Banco non ha fissato una scadenza.');
    assert.equal(pagina.nodo('rettifica').disabled, false);
    assert.equal(String(pagina.controllo('nuclei-incontrati').value), '1056');
    assert.deepEqual([pagina.controllo('figura-0').value, pagina.controllo('ore-0').value], [PSICOLOGO, '90']);
    assert.deepEqual([pagina.controllo('figura-1').value, pagina.controllo('ore-1').value], [EDUCATORE, '36,5']);
    assert.equal(pagina.totale(), '126,5');

    await pagina.nodo('rettifica').dispatch('click');
    assert.equal(pagina.nodo('scheda-campi').disabled, false);
    assert.equal(pagina.nodo('invia').textContent, 'Salva la rettifica');
    assert.equal(pagina.nodo('annulla-rettifica').hidden, false);
    await pagina.scrivi({ 'nuclei-serviziPubblici': '10' });
    await pagina.togli(0);
    assert.equal(pagina.voci().length, 1);
    await pagina.nodo('annulla-rettifica').dispatch('click');
    assert.equal(String(pagina.controllo('nuclei-serviziPubblici').value), '9', 'Annulla rimette i dati inviati');
    assert.equal(pagina.voci().length, 2, 'e anche la voce tolta');
    assert.equal(pagina.controllo('figura-0').value, PSICOLOGO);
    assert.equal(pagina.nodo('scheda-campi').disabled, true);

    await pagina.nodo('rettifica').dispatch('click');
    await pagina.scrivi({ 'nuclei-serviziPubblici': '10' });
    await pagina.invia();
    const rettifica = pagina.chiamate.at(-1);
    assert.equal(rettifica.metodo, 'PUT');
    assert.equal(rettifica.url, `${SCHEDE}/${ID}?versione=2`);
    assert.equal(rettifica.corpo.attivita.nuclei.serviziPubblici, 10);
    assert.equal(pagina.nodo('scheda-esito').textContent, 'Rettifica salvata.');
    assert.match(pagina.nodo('inviata-quando').textContent, /, rettificata il .*2026/);
    assert.equal(pagina.nodo('invia').textContent, 'Invia la scheda');
    assert.equal(pagina.modulo.modulo.inviata.versione, 3, 'la prossima rettifica parte dalla nuova versione');
});

/** Server delle OPT con il modulo del trimestre chiesto e un invio che risponde solo quando il test lo decide. */
function paginaConInvioSospeso(t) {
    const invio = {};
    const pagina = paginaScheda(t, 'OPT', {
        GET: url => Response.json(modulo('OPT', url.includes('trimestre=2') ? { trimestre: SECONDO } : {})),
        POST: () => new Promise(risolvi => { invio.rispondi = risolvi; })
    });
    return { pagina, invio };
}

test('durante il salvataggio né il menu né il registro delle schede inviate cambiano trimestre', async t => {
    const { pagina, invio } = paginaConInvioSospeso(t);
    await pagina.mostra();
    await pagina.scrivi(SCRITTI);
    await pagina.invia();
    assert.equal(pagina.chiamate.at(-1).metodo, 'POST');
    assert.equal(pagina.nodo('scheda-campi').disabled, true, 'mentre salva i numeri non si cambiano');
    assert.equal(pulsante(pagina, 2).disabled, true);

    await pulsante(pagina, 2).dispatch('click');
    await pagina.modulo.apri(SECONDO);
    await attendi();
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'GET').length, 1, 'nessun altro trimestre si legge');
    assert.equal(periodoScelto(pagina), '2026-3');

    invio.rispondi(Response.json(scheda('OPT'), { status: 201 }));
    await attendi();
    assert.equal(pagina.nodo('scheda-esito').textContent, 'Conteggi inviati.');
    assert.equal(pagina.nodo('scheda-inviata').hidden, false);
    assert.equal(pulsante(pagina, 2).disabled, false, 'dopo l’esito si torna a scegliere il trimestre');
});

for (const [esito, risposta] of [
    ['l’invio riuscito', () => Response.json(scheda('OPT'), { status: 201 })],
    ['un errore', () => Response.json({ messaggio: 'Controlla i campi evidenziati.',
        campi: { 'attivita.nuclei.incontrati': 'Usa un numero intero, anche 0.' } }, { status: 400 })]]) {
    test(`${esito} del trimestre precedente non tocca il modulo letto nel frattempo`, async t => {
        const { pagina, invio } = paginaConInvioSospeso(t);
        await pagina.mostra();
        await pagina.scrivi(SCRITTI);
        await pagina.invia();
        await pagina.modulo.carica(SECONDO);
        await pagina.scrivi({ 'nuclei-incontrati': '7' });

        invio.rispondi(risposta());
        await attendi();
        assert.equal(pagina.nodo('scheda-titolo').textContent, 'Conteggi del 2º trimestre 2026');
        assert.equal(periodoScelto(pagina), '2026-2');
        assert.equal(String(pagina.controllo('nuclei-incontrati').value), '7', 'quanto scritto resta');
        assert.equal(pagina.controllo('nuclei-incontrati').getAttribute('aria-invalid'), null);
        assert.equal(pagina.nodo('scheda-esito').textContent, '');
        assert.equal(pagina.nodo('scheda-campi').disabled, false);
        assert.equal(pagina.nodo('scheda-inviata').hidden, true);
    });
}

test('cambiare trimestre con numeri non inviati chiede conferma: «Indietro» li tiene, «Cambia» legge l’altro', async t => {
    const pagina = paginaScheda(t, 'OPT', {
        GET: url => Response.json(modulo('OPT', url.includes('trimestre=2') ? { trimestre: SECONDO } : {}))
    });
    await pagina.mostra();
    await pagina.scrivi(SCRITTI);
    const scegli = async () => {
        const cambio = pulsante(pagina, 2).dispatch('click');
        await attendi();
        const dialog = document._dialog;
        delete document._dialog;
        return { dialog, cambio };
    };

    const primo = await scegli();
    const testo = attributo => primo.dialog.querySelector('#' + primo.dialog.getAttribute(attributo)).textContent;
    assert.equal(testo('aria-labelledby'), 'Cambiare trimestre?');
    assert.equal(testo('aria-describedby'), 'I dati scritti per il 3º trimestre 2026 e non ancora inviati andranno persi.');
    assert.deepEqual(primo.dialog.querySelectorAll('button').map(p => [p.textContent, p.className]),
        [['Indietro', 'btn btn-secondary'], ['Cambia', 'btn btn-danger']], 'perdere i numeri scritti toglie qualcosa');
    primo.dialog.returnValue = 'annulla';
    primo.dialog.dispatchEvent({ type: 'close' });
    await primo.cambio;
    await attendi();
    assert.equal(periodoScelto(pagina), '2026-3', 'con «Indietro» il selettore torna al trimestre aperto');
    assert.equal(pagina.chiamate.filter(({ metodo }) => metodo === 'GET').length, 1);

    const secondo = await scegli();
    secondo.dialog.returnValue = 'conferma';
    secondo.dialog.dispatchEvent({ type: 'close' });
    await secondo.cambio;
    await attendi();
    assert.match(pagina.chiamate.at(-1).url, /trimestre=2$/);
    assert.equal(pagina.nodo('scheda-titolo').textContent, 'Conteggi del 2º trimestre 2026');
});

test('si compila solo l’ultimo trimestre concluso: quelli prima si aprono solo se già inviati, anche di un altro anno', async t => {
    const QUARTO_2025 = { anno: 2025, numero: 4 };
    const pagina = paginaScheda(t, 'OPT', {
        GET: url => Response.json(modulo('OPT', {
            inviati: [SECONDO, QUARTO_2025],
            ...(url.includes('anno=2025') ? { trimestre: QUARTO_2025 } : {})
        }))
    });
    await pagina.mostra();
    const anno = pagina.nodo('periodo-anno');
    assert.deepEqual(anno.children.map(voce => voce.value), ['2026', '2025'], 'gli anni dal più recente');
    assert.equal(periodoScelto(pagina), '2026-3');
    assert.equal(pulsante(pagina, 1).disabled, true, 'un trimestre passato mai inviato non si compila');
    assert.equal(pulsante(pagina, 2).disabled, false, 'un trimestre inviato si riapre');
    assert.ok(pulsante(pagina, 2).hasAttribute('data-inviato'));
    assert.equal(pulsante(pagina, 3).disabled, false);
    assert.ok(!pulsante(pagina, 3).hasAttribute('data-inviato'));
    assert.equal(pulsante(pagina, 4).disabled, true, 'il trimestre in corso non si compila');

    await pulsante(pagina, 1).dispatch('click');
    await attendi();
    assert.equal(pagina.chiamate.length, 1, 'un trimestre spento non si legge');

    anno.value = '2025';
    await anno.dispatch('change');
    await attendi();
    assert.equal(pagina.chiamate.at(-1).url, `${SCHEDE}/modulo?anno=2025&trimestre=4`);
    assert.equal(pagina.nodo('scheda-titolo').textContent, 'Conteggi del 4º trimestre 2025');
    assert.equal(periodoScelto(pagina), '2025-4');
    assert.equal(pulsante(pagina, 3).disabled, true, 'nel 2025 si apre solo il trimestre inviato');
});

test('con le rettifiche aperte si apre anche un trimestre passato mai inviato, per recuperarlo', async t => {
    const APERTA = { stato: 'APERTA', scadenza: null, aperta: true };
    const pagina = paginaScheda(t, 'OPT', {
        GET: url => Response.json(modulo('OPT', {
            rettifica: APERTA, primo: { anno: 2025, numero: 1 },
            ...(url.includes('trimestre=1') ? { trimestre: { anno: 2026, numero: 1 } } : {})
        }))
    });
    await pagina.mostra();
    assert.deepEqual(pagina.nodo('periodo-anno').children.map(voce => voce.value), ['2026', '2025']);
    assert.equal(pulsante(pagina, 1).disabled, false, 'il trimestre saltato si recupera');
    assert.equal(pulsante(pagina, 4).disabled, true, 'il trimestre in corso no');
    await pulsante(pagina, 1).dispatch('click');
    await attendi();
    assert.equal(pagina.chiamate.at(-1).url, `${SCHEDE}/modulo?anno=2026&trimestre=1`);
    assert.equal(periodoScelto(pagina), '2026-1');
});

test('un invio da un altro dispositivo si vede da solo, ma i numeri che si stanno scrivendo non si toccano', async t => {
    let risposta = modulo('OPT');
    const pagina = paginaScheda(t, 'OPT', { GET: () => Response.json(risposta) });
    assert.deepEqual(pagina.iscrizioni.map(({ argomento }) => argomento), ['monitoraggio']);
    await pagina.segnale();
    assert.deepEqual(pagina.chiamate, [], 'prima della prima apertura una novità non legge nulla');

    await pagina.mostra();
    risposta = modulo('OPT', { inviata: scheda('OPT') });
    await pagina.segnale();
    await attendi();
    assert.deepEqual(pagina.chiamate.map(({ url }) => url), [`${SCHEDE}/modulo`, `${SCHEDE}/modulo?anno=2026&trimestre=3`]);
    assert.equal(pagina.nodo('scheda-inviata').hidden, false, 'i conteggi inviati altrove compaiono in sola lettura');
    assert.equal(pagina.nodo('scheda-stato').textContent, '', 'nessun «Caricamento in corso» per una rilettura automatica');

    const altra = paginaScheda(t, 'OPT', { GET: () => Response.json(modulo('OPT')) });
    await altra.mostra();
    await altra.scrivi(SCRITTI);
    await altra.segnale();
    assert.equal(altra.chiamate.length, 1, 'con numeri scritti e non inviati il modulo non si rilegge');
});

/** Testo del server quando il servizio del monitoraggio non risponde: 503 con Retry-After. */
const SERVIZIO_GIU = 'Il monitoraggio non è disponibile in questo momento. Riprova tra qualche minuto.';
const nonDisponibile = () => Response.json({ messaggio: SERVIZIO_GIU }, { status: 503, headers: { 'Retry-After': '120' } });
const APERTA = { stato: 'APERTA', scadenza: null, aperta: true };
/** Il conflitto di un invio o di una rettifica, con la scheda che il server ha già registrato se c'è. */
const conflitto = (messaggio, schedaRegistrata) => Response.json(
    { codice: 'CONFLICT', messaggio, campi: {}, ...(schedaRegistrata ? { schedaRegistrata } : {}) }, { status: 409 });

test('senza i dati anagrafici l’operatore lo legge al posto di nome e codice fiscale, e «Invia» resta spento', async t => {
    let risposta = modulo('OPERATORE', { anagraficaDisponibile: false, anagrafica: null, inquadramento: INQUADRAMENTO });
    const pagina = paginaScheda(t, 'OPERATORE', {
        GET: () => Response.json(risposta),
        POST: () => Response.json(scheda('OPERATORE'), { status: 201 })
    });
    await pagina.mostra();
    const fissi = () => pagina.nodo('dati-fissi').children.map(riga => riga.children.map(nodo => nodo.textContent));
    assert.deepEqual(fissi()[0], ['Nome, cognome e codice fiscale', 'Dati anagrafici non disponibili in questo momento']);
    assert.equal(pagina.nodo('dati-fissi').children[0].children[1].className, 'manca');
    assert.equal(fissi().flat().some(testo => testo.startsWith('Manca')), false,
        'non si chiede al Banco di aggiungere dati che il profilo ha già');
    assert.equal(pagina.nodo('scheda-campi').disabled, false, 'i numeri si scrivono lo stesso');
    assert.equal(pagina.nodo('invia').disabled, true);

    await pagina.scrivi(SCRITTI);
    assert.equal(pagina.nodo('invia').disabled, true, 'scrivere non riaccende «Invia»');
    await pagina.invia();
    assert.deepEqual(pagina.chiamate.map(({ metodo }) => metodo), ['GET'], 'nessun invio parte, neppure con Invio');

    // Il percorso locale non manda il campo: i dati ci sono.
    risposta = modulo('OPERATORE', { anagrafica: ANAGRAFICA, inquadramento: INQUADRAMENTO });
    await pagina.modulo.carica(TERZO);
    await attendi();
    assert.deepEqual(fissi().slice(0, 2), [['Nome e cognome', 'Marco Esposito'], ['Codice fiscale', 'SPSMRC85M01F839K']]);
    assert.equal(pagina.nodo('invia').disabled, false);
});

for (const [tipo, testo] of [['OPERATORE', 'La tua scheda è stata ricevuta il'],
    ['OPT', 'I tuoi conteggi sono stati ricevuti il']]) {
    test(`${tipo}: se il trimestre era già stato ricevuto (409), si vede quanto è arrivato e quando, ora di Roma`, async t => {
        const conDati = tipo === 'OPERATORE' ? { anagrafica: ANAGRAFICA, inquadramento: INQUADRAMENTO } : {};
        const registrata = scheda(tipo, { ...conDati,
            ...(tipo === 'OPERATORE' ? { figure: [DICHIARATE[0]], ore: 90 } : {}) });
        const pagina = paginaScheda(t, tipo, {
            GET: () => Response.json(modulo(tipo, conDati)),
            POST: () => conflitto('La scheda di questo trimestre è già stata inviata.', registrata)
        });
        await pagina.mostra();
        await pagina.scrivi({ ...SCRITTI, 'nuclei-incontrati': '7' });
        await pagina.invia();

        const esito = pagina.nodo('scheda-esito');
        assert.equal(esito.textContent, `${testo} 5 ott 2026, 10:30`);
        assert.equal(esito.classList.contains('picus-errore'), false, 'non è un errore: la scheda c’è');
        assert.equal(document.activeElement, esito);
        assert.equal(pagina.nodo('scheda-inviata').hidden, false, 'come una scheda già inviata letta con il modulo');
        assert.equal(pagina.nodo('inviata-quando').textContent, 'Inviata il 5 ott 2026, 10:30');
        assert.equal(pagina.nodo('scheda-campi').disabled, true);
        assert.equal(pagina.form.querySelector('.invio').hidden, true);
        assert.equal(String(pagina.controllo('nuclei-incontrati').value), '1056', 'i numeri sono quelli ricevuti');
        if (tipo === 'OPERATORE') assert.equal(pagina.controllo('ore-0').value, '90');
        assert.equal(pagina.nodo('scarica').href, `${SCHEDE}/${ID}/excel`);
    });
}

test('un conflitto senza scheda registrata resta l’errore di sempre: testo del server e dati scritti da correggere', async t => {
    const messaggio = 'I dati sono cambiati nel frattempo.';
    const inviata = scheda('OPT', { versione: 2 });
    const pagina = paginaScheda(t, 'OPT', {
        GET: url => Response.json(modulo('OPT', url.includes('trimestre=2')
            ? { trimestre: SECONDO, inviata, rettifica: APERTA } : {})),
        POST: () => conflitto(messaggio),
        PUT: () => conflitto(messaggio)
    });
    await pagina.mostra();
    await pagina.scrivi({ ...SCRITTI, 'nuclei-incontrati': '7' });
    await pagina.invia();
    assert.equal(pagina.nodo('scheda-esito').textContent, messaggio);
    assert.ok(pagina.nodo('scheda-esito').classList.contains('picus-errore'));
    assert.equal(pagina.nodo('scheda-campi').disabled, false);
    assert.equal(pagina.nodo('scheda-inviata').hidden, true);
    assert.equal(String(pagina.controllo('nuclei-incontrati').value), '7');

    await pagina.modulo.carica(SECONDO);
    await attendi();
    await pagina.nodo('rettifica').dispatch('click');
    await pagina.scrivi({ 'nuclei-incontrati': '8' });
    await pagina.invia();
    assert.equal(pagina.nodo('scheda-esito').textContent, messaggio);
    assert.equal(pagina.nodo('invia').textContent, 'Salva la rettifica', 'la rettifica resta aperta');
    assert.equal(String(pagina.controllo('nuclei-incontrati').value), '8');
    assert.equal(pagina.modulo.modulo.inviata.versione, 2);
});

test('una rettifica rifiutata (409) mostra i dati in vigore, con il testo di sempre, e la prossima parte dalla loro versione', async t => {
    const inviata = scheda('OPERATORE', { versione: 2, anagrafica: ANAGRAFICA, inquadramento: INQUADRAMENTO,
        figure: DICHIARATE, ore: 126.5 });
    const inVigore = { ...inviata, versione: 4, rettificataIl: '2026-10-20T09:00:00Z',
        attivita: { ...ATTIVITA, nuclei: { ...ATTIVITA.nuclei, serviziPubblici: 12 } } };
    const messaggio = 'La scheda è stata rettificata nel frattempo: controlla i dati e riprova.';
    let rifiuta = true;
    const pagina = paginaScheda(t, 'OPERATORE', {
        GET: () => Response.json(modulo('OPERATORE', { anagrafica: ANAGRAFICA, inquadramento: INQUADRAMENTO, inviata,
            rettifica: APERTA })),
        PUT: (_, corpo) => (rifiuta ? conflitto(messaggio, inVigore)
            : Response.json({ ...inVigore, ...corpo, versione: 5, rettificataIl: '2026-10-21T09:00:00Z' }))
    });
    await pagina.mostra();
    await pagina.nodo('rettifica').dispatch('click');
    await pagina.scrivi({ 'nuclei-serviziPubblici': '10' });
    await pagina.invia();

    assert.equal(pagina.chiamate.at(-1).url, `${SCHEDE}/${ID}?versione=2`);
    assert.equal(pagina.nodo('scheda-esito').textContent, messaggio);
    assert.ok(pagina.nodo('scheda-esito').classList.contains('picus-errore'));
    assert.equal(String(pagina.controllo('nuclei-serviziPubblici').value), '12', 'si vedono i dati in vigore');
    assert.equal(pagina.nodo('inviata-quando').textContent, 'Inviata il 5 ott 2026, 10:30, rettificata il 20 ott 2026, 11:00');
    assert.equal(pagina.modulo.modulo.inviata.versione, 4);
    assert.equal(pagina.nodo('scheda-campi').disabled, true, 'si torna a leggere la scheda in vigore');
    assert.equal(pagina.nodo('rettifica').hidden, false);
    assert.equal(pagina.nodo('rettifica').disabled, false, 'le rettifiche restano aperte');

    rifiuta = false;
    await pagina.nodo('rettifica').dispatch('click');
    await pagina.scrivi({ 'nuclei-serviziPubblici': '10' });
    await pagina.invia();
    assert.equal(pagina.chiamate.at(-1).url, `${SCHEDE}/${ID}?versione=4`);
    assert.equal(pagina.nodo('scheda-esito').textContent, 'Rettifica salvata.');
});

test('con il monitoraggio non disponibile (503) il modulo mostra il testo del server, non un errore generico', async t => {
    const pagina = paginaScheda(t, 'OPERATORE', { GET: () => nonDisponibile() });
    await pagina.mostra();
    assert.equal(pagina.nodo('scheda-stato').textContent, SERVIZIO_GIU);
    assert.ok(pagina.nodo('scheda-stato').classList.contains('picus-errore'));
    assert.equal(pagina.nodo('scheda-campi').disabled, true);
});

test('un invio o una rettifica con il servizio non disponibile (503) mostrano il testo del server e i dati restano', async t => {
    const inviata = scheda('OPT', { versione: 2 });
    const pagina = paginaScheda(t, 'OPT', {
        GET: url => Response.json(modulo('OPT', url.includes('trimestre=2')
            ? { trimestre: SECONDO, inviata, rettifica: APERTA } : {})),
        POST: () => nonDisponibile(),
        PUT: () => nonDisponibile()
    });
    await pagina.mostra();
    await pagina.scrivi(SCRITTI);
    await pagina.invia();
    assert.equal(pagina.nodo('scheda-esito').textContent, SERVIZIO_GIU);
    assert.ok(pagina.nodo('scheda-esito').classList.contains('picus-errore'));
    assert.equal(pagina.nodo('scheda-campi').disabled, false, 'si può riprovare senza riscrivere');
    assert.equal(String(pagina.controllo('nuclei-incontrati').value), '1.056');

    await pagina.modulo.carica(SECONDO);
    await attendi();
    await pagina.nodo('rettifica').dispatch('click');
    await pagina.scrivi({ 'nuclei-incontrati': '8' });
    await pagina.invia();
    assert.equal(pagina.chiamate.at(-1).metodo, 'PUT');
    assert.equal(pagina.nodo('scheda-esito').textContent, SERVIZIO_GIU);
    assert.equal(String(pagina.controllo('nuclei-incontrati').value), '8');
});

test('l’elenco delle schede inviate con il servizio non disponibile (503) mostra il testo del server', async t => {
    const pagina = paginaScheda(t, 'OPERATORE', {
        GET: url => (url.startsWith(`${SCHEDE}/mie`) ? nonDisponibile() : Response.json(modulo('OPERATORE')))
    });
    pagina.vista.hidden = false;
    await pagina.mostra();
    assert.ok(pagina.chiamate.some(({ url }) => url.startsWith(`${SCHEDE}/mie`)));
    assert.equal(pagina.elenco.querySelector('.picus-errore')?.textContent, SERVIZIO_GIU);
});

test('l’operatore parte senza voci, ne aggiunge una per figura con le sue ore e il totale è la somma', async t => {
    const pagina = paginaScheda(t, 'OPERATORE', {
        GET: () => Response.json(modulo('OPERATORE', { anagrafica: ANAGRAFICA, inquadramento: INQUADRAMENTO })),
        POST: (_, corpo) => Response.json(scheda('OPERATORE', { ...corpo, anagrafica: ANAGRAFICA }), { status: 201 })
    });
    await pagina.mostra();
    assert.equal(pagina.voci().length, 0, 'la scheda nuova non ha voci');
    assert.equal(pagina.nodo('voci-vuote').hidden, false);
    assert.equal(pagina.nodo('voci').hidden, true);
    assert.equal(pagina.totale(), '0');

    await pagina.aggiungi();
    assert.equal(pagina.nodo('voci-vuote').hidden, true);
    assert.equal(pagina.nodo('voci').hidden, false);
    assert.equal(pagina.nodo('voci-piede').hidden, false);
    assert.deepEqual(pagina.controllo('figura-0').options.map(voce => voce.textContent),
        ['Scegli', 'Assistente sociale', 'Psicologo', 'Educatore professionale'], 'le figure nell’ordine del Banco');
    assert.equal(document.activeElement, pagina.controllo('figura-0'), 'il fuoco va sulla scelta della figura');
    assert.equal(pagina.modulo.modificato, true, 'una voce aggiunta è un dato da non perdere');
    await pagina.scrivi({ 'figura-0': PSICOLOGO, 'ore-0': '90' });
    assert.equal(pagina.totale(), '90');

    await pagina.aggiungi();
    const psicologo = pagina.controllo('figura-1').options.find(voce => voce.value === PSICOLOGO);
    assert.equal(psicologo.disabled, true, 'una figura già nella scheda non si sceglie di nuovo');
    assert.equal(psicologo.dataset.descrizione, 'già nella scheda');
    await pagina.scrivi({ 'figura-1': EDUCATORE, 'ore-1': '36,5' });
    assert.equal(pagina.totale(), '126,5');
    assert.equal(pagina.voci()[1].querySelector('.togli').getAttribute('aria-label'),
        'Togli la voce Educatore professionale');

    await pagina.togli(0);
    assert.equal(pagina.voci().length, 1);
    assert.deepEqual([pagina.controllo('figura-0').value, pagina.controllo('ore-0').value], [EDUCATORE, '36,5'],
        'la voce rimasta prende la prima posizione, come negli errori del server');
    assert.equal(pagina.controllo('figura-1'), null);
    assert.equal(pagina.totale(), '36,5');
    assert.equal(pagina.controllo('figura-0').options.find(voce => voce.value === PSICOLOGO).disabled, false,
        'la figura tolta torna sceglibile');
    assert.equal(document.activeElement, pagina.controllo('figura-0'), 'il fuoco va sulla voce che prende il posto');

    await pagina.scrivi(SCRITTI);
    await pagina.invia();
    assert.deepEqual(pagina.chiamate.at(-1).corpo.figure, [{ figura: EDUCATORE, ore: 36.5 }]);
    assert.equal(pagina.nodo('scheda-esito').textContent, 'Scheda inviata.');
    assert.equal(pagina.voci().length, 1, 'la scheda inviata mostra le sue voci');
});

test('con tutte le figure nella scheda «Aggiungi una figura» si spegne; togliendo l’ultima voce torna la vista vuota', async t => {
    const pagina = paginaScheda(t, 'OPERATORE', { GET: () => Response.json(modulo('OPERATORE')) });
    await pagina.mostra();
    for (let voce = 0; voce < FIGURE.length; voce++) await pagina.aggiungi();
    const pulsanti = pagina.form.querySelectorAll('[data-aggiungi-figura]');
    assert.ok(pulsanti.every(pulsante => pulsante.disabled), 'non ci sono altre figure da aggiungere');

    for (let voce = FIGURE.length - 1; voce >= 0; voce--) await pagina.togli(voce);
    assert.equal(pagina.nodo('voci-vuote').hidden, false);
    assert.equal(pagina.nodo('voci').hidden, true);
    assert.ok(pulsanti.every(pulsante => !pulsante.disabled));
    assert.equal(document.activeElement, pulsanti[0], 'il fuoco va su «Aggiungi una figura» della vista vuota');
});

test('ore scritte male restano sulla voce senza rete; gli errori del server vanno sulla voce o sull’elenco', async t => {
    const pagina = paginaScheda(t, 'OPERATORE', {
        GET: () => Response.json(modulo('OPERATORE', { anagrafica: ANAGRAFICA, inquadramento: INQUADRAMENTO })),
        POST: () => Response.json({ messaggio: 'Controlla i campi evidenziati.', campi: {
            'figure[1].figura': 'Scegli la figura professionale.',
            figure: 'Le ore delle figure fanno 2.300,00: in un trimestre non possono superare 2.208.'
        } }, { status: 400 })
    });
    await pagina.mostra();
    await pagina.aggiungi();
    await pagina.aggiungi();
    await pagina.scrivi({ ...SCRITTI, 'figura-0': ASSISTENTE, 'ore-0': 'tante' });
    await pagina.invia();
    assert.deepEqual(pagina.chiamate.map(({ metodo }) => metodo), ['GET'], 'nessun invio con ore scritte male');
    assert.equal(pagina.controllo('ore-0').getAttribute('aria-invalid'), 'true');
    assert.equal(pagina.errore('ore-0'), 'Usa un numero, per esempio 126,5.');

    await pagina.scrivi({ 'ore-0': '2.300' });
    await pagina.invia();
    assert.deepEqual(pagina.chiamate.at(-1).corpo.figure, [{ figura: ASSISTENTE, ore: 2300 }, { figura: null, ore: null }],
        'una voce senza figura parte vuota: lo dice il server');
    assert.equal(pagina.controllo('figura-1').getAttribute('aria-invalid'), 'true');
    assert.equal(pagina.errore('figura-1'), 'Scegli la figura professionale.');
    assert.equal(pagina.nodo('figure').children.find(nodo => nodo.classList.contains('picus-errore'))?.textContent,
        'Le ore delle figure fanno 2.300,00: in un trimestre non possono superare 2.208.', 'l’errore dell’elenco sotto le voci');

    await pagina.togli(1);
    assert.equal(pagina.form.querySelectorAll('[data-voci] .picus-errore').length, 0, 'la voce tolta porta via il suo errore');
});

test('una figura spenta dal Banco resta nella scheda che la dichiara, con il suo nome', async t => {
    const SPENTA = '50000000-0000-4000-8000-000000000009';
    const inviata = scheda('OPERATORE', { anagrafica: ANAGRAFICA, inquadramento: INQUADRAMENTO, ore: 12,
        figure: [{ figura: SPENTA, nome: 'Animatore di comunità', ore: 12 }] });
    const pagina = paginaScheda(t, 'OPERATORE', {
        GET: () => Response.json(modulo('OPERATORE', { anagrafica: ANAGRAFICA, inquadramento: INQUADRAMENTO, inviata,
            figure: [...FIGURE, { id: SPENTA, nome: 'Animatore di comunità', attiva: false }] }))
    });
    await pagina.mostra();
    const scelta = pagina.controllo('figura-0');
    assert.equal(scelta.value, SPENTA);
    assert.equal(scelta.options.find(voce => voce.value === SPENTA).textContent, 'Animatore di comunità');
    assert.equal(pagina.totale(), '12');
});
