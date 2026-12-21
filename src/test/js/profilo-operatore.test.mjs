/**
 * Profilo dell'operatore: nome e cognome obbligatori, salvataggio con un PUT e nome aggiornato nel menu dell'account
 * senza ricaricare la pagina; comuni di lavoro aggiunti e tolti come pillole, salvati con il profilo.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { prossimoGiro, rispostaInSospeso, sostituisciGlobale } from './supporto/ambiente.mjs';
import { NodoFinto, OpzioneFinta } from './supporto/dom-finto.mjs';
import { collegaProfiloOperatore, iniziali } from '../../main/resources/static/js/profilo-operatore.js';
import { ErroreHttp } from '../../main/resources/static/js/area-client.js';

const MASSIMO_COMUNI = 4;
const AIUTO_COMUNI = 'Fino a 4 comuni oltre a quello scelto dal Banco.';

function documento(t) {
    sostituisciGlobale(t, 'document', {
        activeElement: null, createElement: tag => new NodoFinto(tag), createElementNS: (_, tag) => new NodoFinto(tag),
        createTextNode: testo => String(testo)
    });
}

/** Modulo del profilo e menu dell'account, come li scrive il server. */
function pagina(t, { nome = 'Maria', cognome = 'Rossi' } = {}) {
    documento(t);
    const modulo = new NodoFinto('form', { id: 'modulo-profilo-operatore' });
    const campi = {};
    for (const [chiave, valore] of Object.entries({ nome, cognome })) {
        const etichetta = new NodoFinto('label', { classe: 'campo' });
        const input = Object.assign(new NodoFinto('input'), { name: chiave, value: valore });
        input.closest = selettore => (selettore === 'label' ? etichetta : null);
        etichetta.append(input);
        modulo.append(etichetta);
        campi[chiave] = input;
    }
    const invio = new NodoFinto('button');
    invio.setAttribute('type', 'submit');
    const piede = new NodoFinto('div', { classe: 'form-submit' });
    const esito = new NodoFinto('p', { classe: 'picus-esito' });
    piede.append(invio, esito);
    modulo.append(piede);
    modulo.elements = { namedItem: chiave => campi[chiave] ?? null };

    const chi = new NodoFinto('strong');
    chi.textContent = `${nome} ${cognome}`;
    const cerchio = new NodoFinto('button', { classe: 'account-cerchio' });
    cerchio.setAttribute('aria-label', `Menu dell’account ${nome} ${cognome}`);
    const sigla = new NodoFinto('span');
    sigla.setAttribute('aria-hidden', 'true');
    sigla.textContent = iniziali(`${nome} ${cognome}`);
    cerchio.append(sigla);
    const testata = {
        '.menu-account-chi strong': [chi],
        '.testata-azioni > .account-cerchio': [cerchio],
        '.account-cerchio > span[aria-hidden="true"]': [sigla]
    };
    const doc = {
        getElementById: id => (id === 'modulo-profilo-operatore' ? modulo : null),
        querySelectorAll: selettore => testata[selettore] ?? []
    };
    return { doc, modulo, campi, invio, esito, chi, cerchio, sigla };
}

test('le iniziali prendono la prima lettera o cifra della prima e dell\'ultima parola', () => {
    assert.equal(iniziali('Maria Rosa De Luca'), 'ML');
    assert.equal(iniziali('  élodie  '), 'É');
    assert.equal(iniziali('(Anna) 2B'), 'A2');
    assert.equal(iniziali(' – '), '?');
});

test('senza nome o cognome il profilo non parte e i campi mancanti lo dicono', async t => {
    const p = pagina(t, { nome: '  ', cognome: '' });
    const chiamate = [];
    collegaProfiloOperatore(p.doc, { api: async (...argomenti) => { chiamate.push(argomenti); } });

    await p.modulo.dispatch('submit');

    assert.deepEqual(chiamate, []);
    assert.equal(p.campi.nome.getAttribute('aria-invalid'), 'true');
    assert.equal(p.campi.cognome.getAttribute('aria-invalid'), 'true');
    assert.equal(p.campi.nome.closest('label').textContent, 'Indica il tuo nome');
    assert.equal(p.campi.cognome.closest('label').textContent, 'Indica il tuo cognome');
    assert.equal(globalThis.document.activeElement, p.campi.nome);
});

test('il salvataggio manda nome e cognome ripuliti e aggiorna il menu dell\'account', async t => {
    const p = pagina(t);
    p.campi.nome.value = '  maria rosa ';
    p.campi.cognome.value = ' De Luca';
    const chiamate = [];
    collegaProfiloOperatore(p.doc, {
        api: async (url, opzioni) => {
            chiamate.push([url, opzioni]);
            assert.equal(p.invio.disabled, true, 'niente doppio invio durante il salvataggio');
            return { nome: 'Maria Rosa', cognome: 'De Luca' };
        }
    });

    await p.modulo.dispatch('submit');

    assert.deepEqual(chiamate, [['/api/operatore/profilo', { method: 'PUT', body: { nome: 'maria rosa', cognome: 'De Luca' } }]]);
    assert.equal(p.campi.nome.value, 'Maria Rosa', 'il campo mostra il nome come lo ha salvato il server');
    assert.equal(p.chi.textContent, 'Maria Rosa De Luca');
    assert.equal(p.cerchio.getAttribute('aria-label'), 'Menu dell’account Maria Rosa De Luca');
    assert.equal(p.sigla.textContent, 'ML');
    assert.equal(p.esito.textContent, '', 'il profilo salvato si vede già: resta la spunta sul pulsante');
    assert.equal(p.invio.disabled, false);
});

test('gli errori del server sui campi vanno accanto ai campi, gli altri nell\'esito con il ritorno all\'accesso', async t => {
    const p = pagina(t);
    let risposta = async () => {
        throw new ErroreHttp(400, { messaggio: 'Controlla i campi evidenziati', campi: { cognome: 'Al massimo 80 caratteri' } });
    };
    collegaProfiloOperatore(p.doc, { api: (...argomenti) => risposta(...argomenti) });

    await p.modulo.dispatch('submit');

    assert.equal(p.campi.cognome.getAttribute('aria-invalid'), 'true');
    assert.equal(p.campi.cognome.closest('label').textContent, 'Al massimo 80 caratteri');
    assert.equal(p.esito.textContent, '');
    assert.equal(p.chi.textContent, 'Maria Rossi', 'il menu resta com\'era');
    assert.equal(p.invio.disabled, false);

    risposta = async () => { throw new ErroreHttp(401, {}); };
    await p.modulo.dispatch('submit');

    assert.equal(p.campi.cognome.hasAttribute('aria-invalid'), false, 'il nuovo invio toglie gli errori di prima');
    assert.equal(p.esito.classList.contains('picus-errore'), true);
    assert.match(p.esito.textContent, /^La sessione è terminata\. .*Accedi di nuovo$/);
});

test('durante il salvataggio nome e cognome non si modificano; dopo un errore restano quelli scritti', async t => {
    const p = pagina(t);
    p.campi.nome.value = 'Maria Rosa';
    const bloccati = [];
    let risposta = async () => { throw new ErroreHttp(503, { messaggio: 'Servizio non disponibile' }); };
    collegaProfiloOperatore(p.doc, {
        api: async (...argomenti) => {
            bloccati.push([p.campi.nome.readOnly, p.campi.cognome.readOnly, p.modulo.getAttribute('aria-busy')]);
            return risposta(...argomenti);
        }
    });

    await p.modulo.dispatch('submit');

    assert.deepEqual(bloccati, [[true, true, 'true']]);
    assert.deepEqual([p.campi.nome.readOnly, p.campi.cognome.readOnly, p.modulo.getAttribute('aria-busy')],
        [false, false, 'false']);
    assert.equal(p.campi.nome.value, 'Maria Rosa', 'si riprova con i dati scritti');
    assert.equal(p.esito.textContent, 'Servizio non disponibile');

    risposta = async () => ({ nome: 'Maria Rosa', cognome: 'Rossi' });
    await p.modulo.dispatch('submit');

    assert.equal(p.esito.textContent, '', 'il profilo salvato si vede già: resta la spunta sul pulsante');
    assert.deepEqual([p.campi.nome.readOnly, p.campi.cognome.readOnly], [false, false]);
});

/**
 * Sezione «Dove lavori» come la scrive il server: il comune del Banco, i comuni già salvati e il campo per aggiungerne
 * con tutti i comuni del catalogo. Il campo con ricerca è finto: un riquadro con il suo input prima del select.
 */
function sezioneComuni(p, { salvati = [['portici', 'Portici']], catalogo = ['napoli', 'portici', 'pozzuoli', 'ercolano'] } = {}) {
    const nomi = { napoli: 'Napoli', portici: 'Portici', pozzuoli: 'Pozzuoli', ercolano: 'Ercolano' };
    const elenco = new NodoFinto('ul', { classe: 'comuni-lavoro' });
    const banco = new NodoFinto('li', { classe: 'comune-lavoro comune-lavoro-fisso' });
    banco.dataset.codice = 'napoli';
    elenco.append(banco);
    for (const [codice, nome] of salvati) {
        const voce = new NodoFinto('li', { classe: 'comune-lavoro' });
        voce.dataset.codice = codice;
        const togli = new NodoFinto('button', { classe: 'comune-lavoro-togli' });
        voce.append(new NodoFinto('span'), togli);
        voce.children[0].textContent = nome;
        elenco.append(voce);
    }
    const gruppo = new NodoFinto('div', { classe: 'campo-aggiungi-comune' });
    gruppo.dataset.comuni = '';
    gruppo.dataset.massimo = String(MASSIMO_COMUNI);
    const riquadro = new NodoFinto('div', { classe: 'comune-box' });
    const testo = new NodoFinto('input');
    riquadro.append(testo);
    const select = new NodoFinto('select');
    select.append(new OpzioneFinta('Scrivi il comune', ''));
    for (const codice of catalogo) {
        const opzione = new OpzioneFinta(nomi[codice], codice);
        opzione.dataset.nome = nomi[codice];
        select.append(opzione);
    }
    select.previousElementSibling = riquadro;
    const aiuto = new NodoFinto('span', { classe: 'campo-aiuto' });
    aiuto.textContent = AIUTO_COMUNI;
    gruppo.append(riquadro, select, aiuto);
    const annuncio = new NodoFinto('p');
    annuncio.dataset.annuncioComuni = '';
    p.modulo.children.splice(p.modulo.children.length - 1, 0, elenco, gruppo, annuncio);
    for (const nodo of [elenco, gruppo, annuncio]) nodo.parentElement = p.modulo;
    const collegati = [];
    return {
        elenco, gruppo, select, testo, aiuto, annuncio, collegati,
        collegaComune: (campo, opzioni) => collegati.push([campo, opzioni]),
        codici: () => elenco.querySelectorAll('.comune-lavoro').map(voce => voce.dataset.codice),
        opzioni: () => select.children.map(opzione => opzione.value),
        scegli(codice) {
            select.value = codice;
            select.dispatchEvent(new Event('change'));
        },
        togli(codice) {
            const voce = elenco.querySelectorAll('.comune-lavoro').find(v => v.dataset.codice === codice);
            const pulsante = voce.querySelector('.comune-lavoro-togli');
            pulsante.closest = selettore => (selettore === '.comune-lavoro-togli' ? pulsante : voce);
            elenco.dispatchEvent({ type: 'click', target: pulsante });
        }
    };
}

test('i comuni già scelti e quello del Banco non si offrono; un comune scelto diventa una pillola da salvare', t => {
    const p = pagina(t);
    const c = sezioneComuni(p);
    // Il browser, togliendo e rimettendo le opzioni, può lasciarne scelta una: il campo deve partire vuoto.
    c.select.value = 'ercolano';
    collegaProfiloOperatore(p.doc, { api: async () => ({}), collegaComune: c.collegaComune });

    assert.equal(c.collegati.length, 1, 'il campo con ricerca si collega al select');
    assert.deepEqual(c.opzioni(), ['', 'pozzuoli', 'ercolano']);
    assert.equal(c.select.value, '');

    c.scegli('pozzuoli');

    assert.deepEqual(c.codici(), ['napoli', 'portici', 'pozzuoli']);
    const pillola = c.elenco.children.at(-1);
    assert.equal(pillola.textContent, 'Pozzuoli');
    assert.equal(pillola.querySelector('.comune-lavoro-togli').getAttribute('aria-label'), 'Togli Pozzuoli');
    assert.deepEqual(c.opzioni(), ['', 'ercolano']);
    assert.equal(c.select.value, '', 'il campo torna vuoto per aggiungerne un altro');
    assert.equal(c.annuncio.textContent, 'Pozzuoli aggiunto.');
    assert.equal(p.esito.textContent, '', 'la pillola nuova basta: nessun testo sotto');
});

test('«Togli» toglie la pillola, rimette il comune nell’elenco e porta il fuoco alla pillola seguente', t => {
    const p = pagina(t);
    const c = sezioneComuni(p, { salvati: [['portici', 'Portici'], ['ercolano', 'Ercolano']] });
    collegaProfiloOperatore(p.doc, { api: async () => ({}), collegaComune: c.collegaComune });

    c.togli('portici');

    assert.deepEqual(c.codici(), ['napoli', 'ercolano']);
    assert.deepEqual(c.opzioni(), ['', 'portici', 'pozzuoli']);
    assert.equal(globalThis.document.activeElement, c.elenco.children.at(-1).querySelector('.comune-lavoro-togli'));
    assert.equal(c.annuncio.textContent, 'Portici tolto.');

    c.togli('ercolano');
    assert.equal(globalThis.document.activeElement, c.testo, 'senza altre pillole il fuoco va al campo per aggiungere');
});

test('il salvataggio manda i comuni aggiunti, senza quello del Banco, e mostra quelli salvati dal server', async t => {
    const p = pagina(t);
    const c = sezioneComuni(p);
    const chiamate = [];
    collegaProfiloOperatore(p.doc, {
        collegaComune: c.collegaComune,
        api: async (url, opzioni) => {
            chiamate.push(opzioni.body);
            assert.equal(c.testo.disabled, true, 'durante il salvataggio non si aggiungono comuni');
            assert.equal(c.elenco.querySelector('.comune-lavoro-togli').disabled, true);
            return {
                nome: 'Maria', cognome: 'Rossi',
                altriComuni: [{ codice: 'ercolano', nome: 'Ercolano' }, { codice: 'portici', nome: 'Portici' }]
            };
        }
    });
    c.scegli('ercolano');

    await p.modulo.dispatch('submit');

    assert.deepEqual(chiamate, [{ nome: 'Maria', cognome: 'Rossi', comuni: ['portici', 'ercolano'] }]);
    assert.deepEqual(c.codici(), ['napoli', 'ercolano', 'portici'], 'l’ordine è quello del server');
    assert.equal(c.testo.disabled, false);
    assert.equal(p.esito.textContent, '', 'il profilo salvato si vede già: resta la spunta sul pulsante');
});

test('un errore sui comuni va accanto al campo per aggiungere e i comuni restano quelli scelti', async t => {
    const p = pagina(t);
    const c = sezioneComuni(p);
    collegaProfiloOperatore(p.doc, {
        collegaComune: c.collegaComune,
        api: async () => { throw new ErroreHttp(400, { messaggio: 'Controlla i campi evidenziati', campi: { comuni: "Scegli i comuni dall'elenco" } }); }
    });
    c.scegli('pozzuoli');

    await p.modulo.dispatch('submit');

    assert.equal(c.gruppo.querySelector('.picus-errore').textContent, "Scegli i comuni dall'elenco");
    assert.equal(p.esito.textContent, '');
    assert.deepEqual(c.codici(), ['napoli', 'portici', 'pozzuoli']);
    assert.equal(globalThis.document.activeElement, c.testo);
});

test('salvare solo il nome non rimanda i comuni: quelli aggiunti da un’altra scheda restano', async t => {
    const p = pagina(t);
    const c = sezioneComuni(p);
    const chiamate = [];
    collegaProfiloOperatore(p.doc, {
        collegaComune: c.collegaComune,
        api: async (url, opzioni) => {
            chiamate.push(opzioni.body);
            return {
                nome: 'Maria', cognome: 'Bianchi',
                altriComuni: [{ codice: 'ercolano', nome: 'Ercolano' }, { codice: 'portici', nome: 'Portici' }]
            };
        }
    });
    p.campi.cognome.value = 'Bianchi';
    // Aggiunto e poi tolto: i comuni sono di nuovo quelli letti.
    c.scegli('pozzuoli');
    c.togli('pozzuoli');

    await p.modulo.dispatch('submit');

    assert.deepEqual(chiamate, [{ nome: 'Maria', cognome: 'Bianchi' }]);
    assert.deepEqual(c.codici(), ['napoli', 'ercolano', 'portici'], 'si vedono i comuni salvati sul server');
});

test('togliere tutti i comuni manda una lista vuota', async t => {
    const p = pagina(t);
    const c = sezioneComuni(p);
    const chiamate = [];
    collegaProfiloOperatore(p.doc, {
        collegaComune: c.collegaComune,
        api: async (url, opzioni) => {
            chiamate.push(opzioni.body);
            return { nome: 'Maria', cognome: 'Rossi', altriComuni: [] };
        }
    });
    c.togli('portici');

    await p.modulo.dispatch('submit');

    assert.deepEqual(chiamate, [{ nome: 'Maria', cognome: 'Rossi', comuni: [] }]);
    assert.deepEqual(c.codici(), ['napoli']);
});

test('dopo un salvataggio i comuni salvati diventano il riferimento; dopo un errore si rimandano', async t => {
    const p = pagina(t);
    const c = sezioneComuni(p);
    const chiamate = [];
    let risposta = async () => { throw new ErroreHttp(503, { messaggio: 'Servizio non disponibile' }); };
    collegaProfiloOperatore(p.doc, {
        collegaComune: c.collegaComune,
        api: async (url, opzioni) => {
            chiamate.push(opzioni.body);
            return risposta();
        }
    });
    c.scegli('ercolano');

    await p.modulo.dispatch('submit');
    risposta = async () => ({
        nome: 'Maria', cognome: 'Rossi',
        altriComuni: [{ codice: 'ercolano', nome: 'Ercolano' }, { codice: 'portici', nome: 'Portici' }]
    });
    await p.modulo.dispatch('submit');
    p.campi.nome.value = 'Maria Rosa';
    await p.modulo.dispatch('submit');

    assert.deepEqual(chiamate, [
        { nome: 'Maria', cognome: 'Rossi', comuni: ['portici', 'ercolano'] },
        { nome: 'Maria', cognome: 'Rossi', comuni: ['portici', 'ercolano'] },
        { nome: 'Maria Rosa', cognome: 'Rossi' }
    ]);
});

test('con tutti i comuni che la pagina ammette il campo si ferma e dice come aggiungerne un altro', t => {
    const p = pagina(t);
    const catalogo = ['napoli', ...Array.from({ length: MASSIMO_COMUNI + 1 }, (_, i) => 'c' + i)];
    const salvati = Array.from({ length: MASSIMO_COMUNI - 1 }, (_, i) => ['c' + i, 'Comune ' + i]);
    const c = sezioneComuni(p, { salvati, catalogo });
    collegaProfiloOperatore(p.doc, { api: async () => ({}), collegaComune: c.collegaComune });
    assert.equal(c.testo.disabled, false);

    c.scegli('c' + (MASSIMO_COMUNI - 1));
    assert.equal(c.testo.disabled, true);
    assert.equal(c.aiuto.textContent, `Hai ${MASSIMO_COMUNI} comuni: per aggiungerne un altro togline uno.`);
    c.scegli('c' + MASSIMO_COMUNI);
    assert.equal(c.codici().length, MASSIMO_COMUNI + 1, 'oltre il massimo la scelta non aggiunge nulla');

    c.togli('c0');
    assert.equal(c.testo.disabled, false);
    assert.equal(c.aiuto.textContent, AIUTO_COMUNI);
});

test('un profilo cambiato da un altro dispositivo si rilegge da solo, ma non sopra quello che si sta scrivendo', async t => {
    const p = pagina(t);
    const iscrizioni = [];
    const chiamate = [];
    let letto = { nome: 'Maria Rosa', cognome: 'Rossi', altriComuni: [] };
    collegaProfiloOperatore(p.doc, {
        api: async (...argomenti) => { chiamate.push(argomenti); return letto; },
        segui: (argomento, aggiorna) => { iscrizioni.push({ argomento, aggiorna }); return () => {}; }
    });
    assert.deepEqual(iscrizioni.map(({ argomento }) => argomento), ['utenze']);
    const [{ aggiorna }] = iscrizioni;

    await aggiorna({ automatica: true, segnale: true });
    assert.deepEqual(chiamate.map(([url, { automatica, signal }]) => [url, automatica, signal instanceof AbortSignal]),
        [['/api/operatore/profilo', true, true]], 'lettura automatica, annullabile da un salvataggio');
    assert.equal(p.campi.nome.value, 'Maria Rosa');
    assert.equal(p.chi.textContent, 'Maria Rosa Rossi', 'anche il menu dell’account mostra il nome nuovo');

    p.campi.cognome.value = 'Bianchi';
    letto = { nome: 'Anna', cognome: 'Verdi', altriComuni: [] };
    await aggiorna({ automatica: true, segnale: true });
    assert.equal(chiamate.length, 1, 'con un campo cambiato e non salvato non si rilegge');
    assert.equal(p.campi.cognome.value, 'Bianchi');
});

/** Profilo collegato con un'API che conta le letture e una sola iscrizione agli aggiornamenti, da chiamare a mano. */
function profiloSeguito(p, risposta) {
    const letture = [];
    let aggiorna;
    collegaProfiloOperatore(p.doc, {
        api: async (...argomenti) => { letture.push(argomenti); return risposta(); },
        segui: (_, funzione) => { aggiorna = funzione; return () => {}; }
    });
    return { letture, segnale: () => aggiorna({ automatica: true, segnale: true }) };
}

/** Il fuoco esce da un campo verso {@code verso}: null se lascia il modulo. */
async function esci(p, verso = null) {
    p.doc.activeElement = verso;
    await p.modulo.dispatch('focusout', { relatedTarget: verso });
}

test('un segnale arrivato con il cursore in un campo si recupera con una sola lettura quando il fuoco esce dal modulo',
    async t => {
        const p = pagina(t);
        const s = profiloSeguito(p, () => ({ nome: 'Anna', cognome: 'Verdi', altriComuni: [] }));

        p.doc.activeElement = p.campi.nome;
        await s.segnale();
        assert.equal(s.letture.length, 0, 'con il cursore nel modulo non si rilegge');

        await esci(p, p.campi.cognome);
        assert.equal(s.letture.length, 0, 'passare da un campo all’altro non è uscire dal modulo');

        await esci(p);
        assert.equal(s.letture.length, 1);
        assert.equal(p.campi.nome.value, 'Anna');
        assert.equal(p.campi.cognome.value, 'Verdi');

        p.doc.activeElement = p.campi.nome;
        await esci(p);
        assert.equal(s.letture.length, 1, 'senza un nuovo segnale l’uscita dal modulo non rilegge');
    });

test('se il cursore entra nel modulo durante la lettura, la risposta aspetta e si rilegge all’uscita', async t => {
    const p = pagina(t);
    let rispondi;
    const s = profiloSeguito(p, () => new Promise(risolvi => { rispondi = risolvi; }));

    const lettura = s.segnale();
    p.doc.activeElement = p.campi.cognome;
    rispondi({ nome: 'Anna', cognome: 'Verdi', altriComuni: [] });
    await lettura;
    assert.equal(p.campi.nome.value, 'Maria', 'la risposta non scrive nel modulo in uso');

    const uscita = esci(p);
    rispondi({ nome: 'Anna', cognome: 'Bianchi', altriComuni: [] });
    await uscita;
    assert.equal(s.letture.length, 2);
    assert.equal(p.campi.cognome.value, 'Bianchi');
});

test('una bozza non salvata resta anche dopo l’uscita dal modulo, con il segnale in attesa', async t => {
    const p = pagina(t);
    const s = profiloSeguito(p, () => ({ nome: 'Anna', cognome: 'Verdi', altriComuni: [] }));

    p.doc.activeElement = p.campi.cognome;
    await s.segnale();
    p.campi.cognome.value = 'Esposito';
    await esci(p);
    assert.equal(s.letture.length, 0);
    assert.equal(p.campi.cognome.value, 'Esposito');
    assert.equal(p.campi.nome.value, 'Maria');
});

test('una lettura partita prima di un salvataggio e arrivata dopo non riporta il valore vecchio', async t => {
    const p = pagina(t);
    const letture = [];
    const { risposta: rispostaVecchia, consegna: rispondiVecchia } = rispostaInSospeso();
    let server = { nome: 'Maria', cognome: 'Rossi', altriComuni: [] };
    let aggiorna;
    collegaProfiloOperatore(p.doc, {
        api: async (url, opzioni = {}) => {
            if (opzioni.method === 'PUT') {
                server = { ...server, ...opzioni.body };
                return server;
            }
            letture.push(opzioni);
            if (letture.length === 1) return rispostaVecchia;
            return server;
        },
        segui: (_, funzione) => { aggiorna = funzione; return () => {}; }
    });

    const vecchia = aggiorna({ automatica: true, segnale: true });
    const lettaPrima = { ...server };
    p.campi.cognome.value = 'Bianchi';
    await p.modulo.dispatch('submit');
    assert.equal(letture[0].signal.aborted, true, 'il salvataggio annulla la lettura in corso');
    rispondiVecchia(lettaPrima);
    await vecchia;
    await prossimoGiro();

    assert.equal(p.campi.cognome.value, 'Bianchi', 'il valore salvato resta');
    assert.equal(p.chi.textContent, 'Maria Bianchi');
    assert.equal(letture.length, 2, 'il segnale rimasto in attesa si rilegge una volta, dopo la scrittura');
});
