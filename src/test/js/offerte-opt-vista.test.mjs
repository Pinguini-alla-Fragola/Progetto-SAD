/**
 * #168, criterio 2: verifica da interfaccia dell'offerta OPT (US #47, viste collegate con la #167).
 *
 * - Lato OPT (offerte-lato-opt.js): la OPT vede l'offerta corrente, spunta una o più misure attive e le
 *   aggiunge insieme con la modalità scelta (quelle già nell'offerta sono spente), cambia la modalità dalla
 *   riga e ritira una misura solo dopo la conferma; gli errori del server sono mostrati senza perdere il modulo.
 * - Lato Banco (offerte-lato-banco.js): il Banco consulta in sola lettura l'offerta corrente di
 *   un'organizzazione, anche dopo un ritiro, e una risposta tardiva non sovrascrive la scelta più recente.
 * - Avvio dalle dashboard (avvio-dashboard.js): le due viste si collegano con l'avvio normale della
 *   pagina, non solo chiamando direttamente i moduli.
 *
 * La finestra di conferma del ritiro è un dialog nativo: il test verifica che i pulsanti siano submit
 * di un form method="dialog" con i valori attesi e li preme come farebbe il browser, cioè impostando
 * returnValue al valore del pulsante e chiudendo il dialog.
 *
 * I moduli girano su un DOM minimo; fetch è sostituito da un piccolo server finto con lo stato
 * dell'offerta, e ogni chiamata viene registrata, così ogni caso verifica anche che cosa parte verso
 * il server. Le pagine generate dal server sono verificate in OffertaOptVisteTest.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto, OsservatoreFinto } from './supporto/dom-finto.mjs';
import { attendiGiri, rispostaInSospeso, sostituisciGlobali } from './supporto/ambiente.mjs';
import { dimenticaElenchi } from '../../main/resources/static/js/catalogo-condiviso.js';
import { dimenticaTokenCsrf } from '../../main/resources/static/js/area-client.js';
import { EVENTI, pubblica } from '../../main/resources/static/js/eventi-area.js';
import { PRIMA_LETTURA_ENTRO } from '../../main/resources/static/js/aggiornamenti.js';

const CSRF = { headerName: 'X-CSRF-TOKEN', token: 'csrf-168' };
const MISURE = [
    { id: 1, dati: { codice: 'M01', nome: 'Accoglienza e ascolto' }, attiva: true },
    { id: 2, dati: { codice: 'M02', nome: 'Informazione consulenza e orientamento' }, attiva: true },
    { id: 3, dati: { codice: 'M03', nome: 'Accompagnamento ai servizi' }, attiva: false }
];

/** Select con options e selectedIndex, come quelli del browser. */
class SelectFinto extends NodoFinto {
    get options() { return this.children; }
    get selectedIndex() { return this.children.findIndex(opzione => String(opzione.value) === String(this.value)); }
}

class OpzioneFinta extends NodoFinto {
    constructor(testo = '', valore = '') {
        super('option');
        this.textContent = testo;
        this.value = String(valore);
    }
}

/**
 * Server finto dell'offerta: risponde alle letture e ai comandi delle viste sullo stato indicato.
 * Le misure con attiva=false sono rifiutate come dal server reale.
 */
function serverFinto({ misure = MISURE, offerte = {}, altreLetture = false } = {}) {
    const stato = {
        misure: misure.map(m => structuredClone(m)),
        offerte: Object.fromEntries(Object.entries(offerte).map(([opt, voci]) => [opt, new Map(
            voci.map(v => [String(v.misuraId), { ...v }]))])),
        chiamate: [],
        trattieni: new Map(),
        rifiuta: new Map(),
        // Rubrica delle OPT come la restituisce /api/utenze/rubrica.
        rubricaOpt: [
            { id: 'opt-a', nome: 'OPT Alfa', riferimento: '', stato: 'ATTIVO', omonimo: false },
            { id: 'opt-b', nome: 'OPT Beta', riferimento: '', stato: 'ATTIVO', omonimo: false }
        ]
    };
    const json = (dati, status = 200) => Response.json(dati, { status });
    stato.fetch = async (url, opzioni = {}) => {
        const metodo = opzioni.method ?? 'GET';
        if (url === '/api/auth/csrf') return json(CSRF);
        stato.chiamate.push({ url, metodo, headers: opzioni.headers ?? {}, body: opzioni.body });
        const attesa = stato.trattieni.get(url);
        if (attesa) await attesa;
        const rifiuto = metodo !== 'GET' && stato.rifiuta.get(url);
        if (rifiuto) return json({ codice: 'NON_DISPONIBILE', messaggio: 'Servizio momentaneamente non disponibile', campi: {} }, rifiuto);

        if (metodo === 'GET' && url === '/api/catalogo/misure') {
            return json(stato.misure.filter(m => m.attiva));
        }
        if (metodo === 'GET' && url === '/api/catalogo/misure/tutte') return json(stato.misure);
        if (metodo === 'GET' && url.startsWith('/api/catalogo/misure?ids=')) {
            const ids = decodeURIComponent(url.split('=')[1]).split(',');
            return json(stato.misure.filter(m => ids.includes(String(m.id))));
        }
        if (metodo === 'GET' && url.startsWith('/api/utenze/rubrica?') && stato.rubricaNonDisponibile) {
            return json({ codice: 'SERVICE_UNAVAILABLE', messaggio: 'Servizio non disponibile', campi: {} }, 503);
        }
        if (metodo === 'GET' && url.startsWith('/api/utenze/rubrica?')) {
            const parametri = new URLSearchParams(url.split('?')[1]);
            const voci = parametri.get('ruolo') === 'OPT' ? stato.rubricaOpt : [];
            return json({ elementi: voci, totale: voci.length, pagina: 0, dimensione: 100 });
        }
        const lettura = url.match(/^\/api\/catalogo\/offerte-opt\/([^/]+)$/);
        if (metodo === 'GET' && lettura) {
            if (stato.vietata === lettura[1]) return new Response(null, { status: 403 });
            // Voci in ordine di inserimento, non per misura: così l'ordinamento fatto dalla vista è decisivo.
            return json([...(stato.offerte[lettura[1]]?.values() ?? [])]);
        }
        // Più misure in un solo comando: tutte o nessuna, come nel server reale.
        if (metodo === 'PUT' && url === '/api/catalogo/offerte-opt/misure') {
            const offerta = (stato.offerte['opt-a'] ??= new Map());
            const { misure: scelte, tramiteProfessionista, fascePerMisura } = JSON.parse(opzioni.body);
            if (!scelte.every(id => stato.misure.find(m => m.id === id)?.attiva)) {
                return json({ codice: 'BAD_REQUEST', messaggio: 'Misura non selezionabile',
                    campi: { misuraId: 'Seleziona una misura attiva del catalogo' } }, 400);
            }
            for (const id of scelte) offerta.set(String(id), { misuraId: id, tramiteProfessionista, fasce: fascePerMisura[id] });
            return new Response(null, { status: 204 });
        }
        const comando = url.match(/^\/api\/catalogo\/offerte-opt\/misure\/(\d+)$/);
        if (comando) {
            const offerta = (stato.offerte['opt-a'] ??= new Map());
            const id = comando[1];
            if (metodo === 'PUT') {
                const misura = stato.misure.find(m => String(m.id) === id);
                if (!misura?.attiva) {
                    return json({ codice: 'BAD_REQUEST', messaggio: 'Misura non selezionabile',
                        campi: { misuraId: 'Seleziona una misura attiva del catalogo' } }, 400);
                }
                const { tramiteProfessionista, fasce } = JSON.parse(opzioni.body);
                offerta.set(id, { misuraId: Number(id), tramiteProfessionista, fasce });
                return new Response(null, { status: 204 });
            }
            if (metodo === 'DELETE') {
                if (!offerta.delete(id)) {
                    return json({ codice: 'NOT_FOUND', messaggio: 'Offerta corrente non trovata', campi: {} }, 404);
                }
                return new Response(null, { status: 204 });
            }
        }
        // All'avvio di una dashboard partono anche le letture delle altre sezioni: qui restano vuote.
        if (altreLetture && metodo === 'GET') return json([]);
        throw new Error(`Chiamata imprevista: ${metodo} ${url}`);
    };
    stato.comandi = () => stato.chiamate.filter(c => c.metodo !== 'GET');
    stato.letture = url => stato.chiamate.filter(c => c.metodo === 'GET' && c.url === url).length;
    return stato;
}

/** Installa document, Option e fetch per la durata del test e ripristina tutto alla fine. */
function installaAmbiente(t, { body, nodi, server }) {
    // Gli eventi tra i moduli della pagina passano dal documento, come nel browser.
    const eventi = new EventTarget();
    const doc = {
        body,
        activeElement: null,
        addEventListener: (...argomenti) => eventi.addEventListener(...argomenti),
        dispatchEvent: evento => eventi.dispatchEvent(evento),
        getElementById: id => nodi.get(id) ?? body.querySelector('#' + id),
        querySelector: selettore => body.querySelector(selettore),
        querySelectorAll: selettore => body.querySelectorAll(selettore),
        createElement: tag => new NodoFinto(tag),
        createTextNode: testo => Object.assign(new NodoFinto('#text'), { textContent: String(testo) })
    };
    sostituisciGlobali(t, { document: doc, Option: OpzioneFinta });
    t.mock.method(globalThis, 'fetch', server.fetch);
    // Elenchi e token sono memorizzati dai moduli condivisi: ogni test parte da una pagina nuova.
    dimenticaElenchi();
    dimenticaTokenCsrf();
    return doc;
}

// -------------------------------------------------------------------------------------------------
// Lato OPT
// -------------------------------------------------------------------------------------------------

/**
 * Nodi della vista OPT come in opt/dashboard.html: elenco dell'offerta e modulo di dichiarazione, con le misure come
 * caselle da spuntare in #offerta-misure e il riquadro data-misuraId che raccoglie l'errore sul campo.
 */
function costruisciVistaOpt() {
    const body = new NodoFinto('body');
    body.dataset = { utente: 'opt-a', area: 'opt' };
    const lista = new NodoFinto('div', { id: 'offerta-opt' });
    const esitoLista = new NodoFinto('p', { id: 'offerta-opt-esito', classe: 'picus-esito' });

    const form = new NodoFinto('form', { id: 'dichiara-offerta' });
    const campi = new NodoFinto('fieldset', { classe: 'campi-form modulo' });
    campi.disabled = true;
    const riquadroMisure = new NodoFinto('fieldset', { classe: 'modulo-riquadro' });
    riquadroMisure.setAttribute('data-misuraId', '');
    const misure = new NodoFinto('div', { id: 'offerta-misure', classe: 'scelte' });
    riquadroMisure.append(misure);
    const etichettaModalita = new NodoFinto('div', { classe: 'campo' });
    const modalita = new SelectFinto('select');
    modalita.name = 'tramiteProfessionista';
    modalita.append(new OpzioneFinta('La vostra organizzazione', 'false'), new OpzioneFinta('Un professionista esterno', 'true'));
    modalita.value = 'false';
    etichettaModalita.append(modalita);
    const invio = new NodoFinto('div', { classe: 'form-submit' });
    const salva = new NodoFinto('button');
    salva.type = 'submit';
    const conteggio = new NodoFinto('span', { id: 'offerta-selezionate' });
    const esitoForm = new NodoFinto('p', { classe: 'picus-esito' });
    invio.append(salva, conteggio, esitoForm);
    const orari = new NodoFinto('div', { id: 'offerta-orari' });
    campi.append(riquadroMisure, etichettaModalita, orari, invio);
    form.append(campi);
    form.elements = { tramiteProfessionista: modalita };
    body.append(esitoLista, lista, form);

    const nodi = new Map([[lista.id, lista], [esitoLista.id, esitoLista], [form.id, form]]);
    return { body, nodi, lista, esitoLista, form, orari, campi, riquadroMisure, misure, modalita, salva, conteggio, esitoForm };
}

/**
 * Preme un pulsante della finestra di conferma come il browser: il pulsante deve essere un submit di un
 * form method="dialog", che imposta returnValue al valore del pulsante e chiude il dialog.
 */
async function premiNelDialog(dialog, valore) {
    const moduli = dialog.querySelectorAll('form');
    assert.equal(moduli.length, 1, 'la conferma ha un solo modulo');
    assert.equal(moduli[0].method, 'dialog', 'solo un form method="dialog" chiude il dialog nativo con il valore premuto');
    const pulsanti = moduli[0].querySelectorAll('button');
    assert.deepEqual(pulsanti.map(p => [p.type, p.value, p.textContent]), [
        ['submit', 'annulla', 'Indietro'],
        ['submit', 'conferma', 'Ritira']
    ]);
    const premuto = pulsanti.find(p => p.value === valore);
    assert.ok(premuto, `pulsante con valore ${valore}`);
    dialog.returnValue = premuto.value;
    dialog.open = false;
    await dialog.dispatch('close');
}

/** Comandi e letture sulla vista OPT già avviata. */
function interfacciaOpt(dom, doc) {
    const { lista, form, misure } = dom;
    const caselle = () => misure.querySelectorAll('input');
    const righe = () => lista.querySelectorAll('article.record');
    const riga = id => righe().find(r => r.dataset.misuraId === String(id));
    const pulsante = (id, testo) => riga(id)?.querySelectorAll('button').find(b => b.textContent === testo);
    return {
        ...dom, doc,
        righe, riga, pulsante,
        ordineRighe: () => righe().map(r => r.dataset.misuraId),
        /** Le misure da spuntare: identificativo, testo, spuntata, spenta perché già nell'offerta. */
        scelte: () => misure.querySelectorAll('label').map(voce => {
            const casella = voce.querySelector('input');
            return [casella.value, voce.textContent, casella.checked, casella.disabled];
        }),
        /** Clic sulle caselle delle misure indicate, come farebbe la OPT. */
        spunta: (...ids) => {
            for (const casella of caselle().filter(c => ids.includes(c.value))) casella.checked = !casella.checked;
            return misure.dispatch('change');
        },
        erroreMisure: () => dom.riquadroMisure.querySelector('.picus-errore'),
        invia: () => form.dispatch('submit', { preventDefault() {} }),
        /** Clic su «Ritira» e pressione del pulsante della conferma con il valore indicato. */
        ritira: async (id, scelta) => {
            const clic = pulsante(id, 'Ritira').dispatch('click');
            const dialog = doc._dialog;
            assert.ok(dialog?.open, 'la conferma del ritiro deve aprirsi prima di qualsiasi comando');
            const testoDialog = dialog.textContent;
            doc._dialog = null;
            await premiNelDialog(dialog, scelta);
            await clic;
            return testoDialog;
        }
    };
}

async function preparaVistaOpt(t, server) {
    const dom = costruisciVistaOpt();
    const doc = installaAmbiente(t, { body: dom.body, nodi: dom.nodi, server });
    const { initOfferteLatoOpt } = await import(
        '../../main/resources/static/js/offerte-lato-opt.js?test168=' + Math.random()
    );
    const iscrizioni = [];
    await initOfferteLatoOpt({ segui: seguiSubito(iscrizioni) });
    return { ...interfacciaOpt(dom, doc), iscrizioni };
}

/** Aggiornamenti finti: la prima lettura parte subito e le iscrizioni restano a disposizione del test. */
function seguiSubito(iscrizioni) {
    return (argomento, aggiorna, { primaLettura } = {}) => {
        iscrizioni.push({ argomento, aggiorna });
        return primaLettura?.();
    };
}

const mattina = { giorno: 1, inizio: '09:00', fine: '11:00' };
const pomeriggio = { giorno: 1, inizio: '14:00', fine: '16:00' };
const mercoledi = { giorno: 3, inizio: '09:15', fine: '11:30' };

function compila(riga, fascia) {
    riga.querySelector('select').value = String(fascia.giorno);
    const [inizio, fine] = riga.querySelectorAll('input');
    inizio.value = fascia.inizio;
    fine.value = fascia.fine;
}

function completaOrari(ui) {
    for (const gruppo of ui.orari.children) compila(gruppo.querySelector('.orari-riga'), mattina);
}

function dichiarazione(misure, tramiteProfessionista) {
    const fascePerMisura = Object.fromEntries(misure.map(id => [id, [mattina]]));
    return JSON.stringify({ misure, tramiteProfessionista, fascePerMisura });
}

const offerteIniziali = () => ({ 'opt-a': [
    { misuraId: 3, tramiteProfessionista: true },
    { misuraId: 1, tramiteProfessionista: false, fasce: [mattina] }
] });

test('lato OPT: mostra l’offerta corrente e abilita il modulo con le sole misure attive', async t => {
    const server = serverFinto({ offerte: offerteIniziali() });
    const ui = await preparaVistaOpt(t, server);

    assert.equal(ui.campi.disabled, false, 'il modulo si abilita dopo il caricamento');
    assert.equal(server.letture('/api/catalogo/offerte-opt/opt-a'), 1, 'la vista legge l’offerta della OPT autenticata');
    assert.deepEqual(ui.ordineRighe(), ['1', '3']);
    assert.match(ui.riga(1).textContent, /Accoglienza e ascolto/);
    assert.match(ui.riga(1).textContent, /Attiva/);
    // La misura disattivata resta nell'offerta con il suo nome, letto per identificativo.
    assert.equal(server.letture('/api/catalogo/misure?ids=3'), 1);
    assert.match(ui.riga(3).textContent, /Accompagnamento ai servizi/);
    assert.match(ui.riga(3).textContent, /Disattivata/);
    assert.match(ui.riga(3).textContent, /Tramite professionista esterno/);

    assert.deepEqual(ui.scelte(), [
        ['1', 'M01 · Accoglienza e ascoltoGià nell’offerta', true, true],
        ['2', 'M02 · Informazione consulenza e orientamento', false, false]
    ], 'nel modulo compaiono solo le misure attive; quelle già dichiarate sono spuntate e spente');
    assert.equal(ui.salva.disabled, true, 'senza misure scelte non c’è niente da salvare');
    assert.equal(ui.conteggio.textContent, 'Nessuna misura selezionata');
    assert.deepEqual(server.comandi(), [], 'il caricamento non modifica l’offerta');
});

test('#655 · gli errori restano sulla misura incompleta e la pausa sopravvive al salvataggio', async t => {
    const server = serverFinto();
    const ui = await preparaVistaOpt(t, server);
    await ui.spunta('1', '2');
    const [prima, seconda] = ui.orari.children;
    compila(prima.querySelector('.orari-riga'), mattina);
    await prima.querySelectorAll('button').find(b => b.textContent === 'Aggiungi fascia').dispatch('click');
    compila(prima.querySelectorAll('.orari-riga')[1], pomeriggio);
    await ui.invia();
    assert.match(ui.esitoForm.textContent, /M02/);
    assert.match(seconda.querySelector('p').textContent, /giorno/);
    compila(seconda.querySelector('.orari-riga'), { ...mercoledi, fine: '09:15' });
    await ui.invia();
    assert.match(seconda.querySelector('p').textContent, /successiva/);
    assert.deepEqual(server.comandi(), []);
    compila(seconda.querySelector('.orari-riga'), mercoledi);
    await ui.invia();
    assert.deepEqual(JSON.parse(server.comandi()[0].body).fascePerMisura, {
        1: [mattina, pomeriggio], 2: [mercoledi]
    });
    assert.match(ui.riga(1).textContent, /Lunedì 09:00–11:00, 14:00–16:00/);
    assert.match(ui.riga(2).textContent, /Mercoledì 09:15–11:30/);
});

test('#655 · una rilettura automatica non stacca i campi orari durante la digitazione', async t => {
    const server = serverFinto();
    const ui = await preparaVistaOpt(t, server);
    await ui.spunta('1', '2');
    const dalle = ui.orari.children[1].querySelector('input');
    dalle.focus();
    dalle.value = '10:15';
    // Il DOM finto conserva il focus anche se si stacca e reinserisce lo stesso nodo.
    const modifiche = t.mock.fn();
    new OsservatoreFinto(modifiche).observe(ui.orari, { childList: true });

    await ui.iscrizioni[0].aggiorna({ automatica: true });
    assert.equal(modifiche.mock.callCount(), 0);
    assert.equal(ui.doc.activeElement, dalle);
    assert.equal(dalle.value, '10:15');

    server.misure[0].attiva = false;
    await ui.iscrizioni[0].aggiorna({ automatica: true });
    assert.equal(ui.orari.children.length, 1);
    assert.equal(ui.orari.querySelector('input'), dalle);
    assert.equal(ui.doc.activeElement, dalle);
    assert.equal(ui.conteggio.textContent, '1 misura selezionata');
});

test('lato OPT: una novità del catalogo rilegge offerta e misure senza messaggi né modulo spento', async t => {
    const server = serverFinto({ offerte: offerteIniziali() });
    const ui = await preparaVistaOpt(t, server);
    assert.deepEqual(ui.iscrizioni.map(({ argomento }) => argomento), ['catalogo']);

    // Il Banco disattiva M01 e riattiva M03 da un'altra scheda.
    server.misure[0].attiva = false;
    server.misure[2].attiva = true;
    await ui.iscrizioni[0].aggiorna({ automatica: true, segnale: true });

    assert.equal(server.letture('/api/catalogo/offerte-opt/opt-a'), 2);
    assert.match(ui.riga(1).textContent, /Disattivata/);
    assert.match(ui.riga(3).textContent, /Attiva/);
    assert.deepEqual(ui.scelte().map(([id]) => id), ['2', '3'], 'il modulo offre le misure attive di adesso');
    assert.equal(ui.campi.disabled, false);
    const automatiche = server.chiamate.filter(c => new Headers(c.headers).get('X-Lettura-Automatica'));
    assert.ok(automatiche.length > 0, 'le letture dicono al server che sono automatiche');
});

test('lato OPT: dichiara una misura attiva con la modalità scelta e la mostra nell’offerta', async t => {
    const server = serverFinto({ offerte: offerteIniziali() });
    const ui = await preparaVistaOpt(t, server);

    await ui.spunta('2');
    assert.equal(ui.salva.disabled, false);
    assert.equal(ui.salva.textContent, 'Salva nell’offerta');
    assert.equal(ui.conteggio.textContent, '1 misura selezionata');
    ui.modalita.value = 'true';
    completaOrari(ui);
    await ui.invia();

    assert.deepEqual(server.comandi().map(c => [c.metodo, c.url, c.body]), [
        ['PUT', '/api/catalogo/offerte-opt/misure', dichiarazione([2], true)]
    ]);
    assert.equal(server.comandi()[0].headers['X-CSRF-TOKEN'], 'csrf-168');
    assert.equal(ui.esitoForm.textContent,
        'M02 · Informazione consulenza e orientamento aggiunta all’offerta (Tramite professionista esterno).');
    assert.equal(ui.esitoForm.classList.contains('picus-errore'), false);
    assert.equal(server.letture('/api/catalogo/offerte-opt/opt-a'), 2, 'dopo il salvataggio l’offerta viene riletta');
    assert.deepEqual(ui.ordineRighe(), ['1', '2', '3']);
    assert.equal(ui.pulsante(2, 'Professionista esterno').getAttribute('aria-pressed'), 'true');
    assert.equal(ui.pulsante(2, 'Diretta').getAttribute('aria-pressed'), 'false');
    assert.deepEqual(ui.scelte().find(([id]) => id === '2'),
        ['2', 'M02 · Informazione consulenza e orientamentoGià nell’offerta', true, true]);
    assert.equal(ui.salva.disabled, true, 'dopo il salvataggio non resta niente di scelto');
});

test('lato OPT: più misure spuntate partono insieme in un solo comando con la stessa modalità', async t => {
    const server = serverFinto({ offerte: { 'opt-a': [] } });
    const ui = await preparaVistaOpt(t, server);

    await ui.spunta('1', '2');
    assert.equal(ui.conteggio.textContent, '2 misure selezionate');
    assert.equal(ui.salva.textContent, 'Salva 2 misure nell’offerta');
    await ui.spunta('1');
    assert.equal(ui.salva.textContent, 'Salva nell’offerta', 'un secondo clic toglie la misura');
    await ui.spunta('1');
    completaOrari(ui);
    await ui.invia();

    assert.deepEqual(server.comandi().map(c => [c.metodo, c.url, c.body]), [
        ['PUT', '/api/catalogo/offerte-opt/misure', dichiarazione([1, 2], false)]
    ]);
    assert.equal(ui.esitoForm.textContent, '2 misure aggiunte all’offerta (Direttamente dall’organizzazione).');
    assert.deepEqual(ui.ordineRighe(), ['1', '2']);
    assert.deepEqual(ui.scelte().map(([id, , spuntata, spenta]) => [id, spuntata, spenta]),
        [['1', true, true], ['2', true, true]], 'tutte e due sono ora nell’offerta, grigie');
});

test('lato OPT: durante il salvataggio il modulo è fermo e una spunta arrivata nell’attesa non va persa', async t => {
    const server = serverFinto({ offerte: { 'opt-a': [] } });
    const ui = await preparaVistaOpt(t, server);
    const { risposta: salvataggioLento, consegna: rilascia } = rispostaInSospeso();
    server.trattieni.set('/api/catalogo/offerte-opt/misure', salvataggioLento);

    await ui.spunta('1');
    completaOrari(ui);
    const invio = ui.invia();
    await attendiGiri();
    assert.equal(ui.campi.disabled, true, 'caselle, modalità e pulsante sono fermi finché il server non risponde');
    assert.equal(ui.form.getAttribute('aria-busy'), 'true');
    assert.equal(ui.salva.disabled, true);
    // Una spunta che arriva comunque durante l'attesa, come nella prova di revisione: il comando è già partito.
    await ui.spunta('2');
    rilascia();
    await invio;

    assert.deepEqual(server.comandi().map(c => c.body), [dichiarazione([1], false)],
        'parte soltanto ciò che era scelto al momento del salvataggio');
    assert.deepEqual(ui.scelte().map(([id, , spuntata, spenta]) => [id, spuntata, spenta]),
        [['1', true, true], ['2', true, false]], 'la misura salvata è nell’offerta, l’altra resta scelta');
    assert.equal(ui.campi.disabled, false);
    assert.equal(ui.form.getAttribute('aria-busy'), 'false');
    assert.equal(ui.conteggio.textContent, '1 misura selezionata');
    assert.equal(ui.salva.disabled, false, 'la misura rimasta si può salvare subito');
});

test('lato OPT: se il salvataggio non riesce le misure scelte restano spuntate per riprovare', async t => {
    const server = serverFinto({ offerte: { 'opt-a': [] } });
    const ui = await preparaVistaOpt(t, server);
    server.rifiuta.set('/api/catalogo/offerte-opt/misure', 503);

    await ui.spunta('1', '2');
    completaOrari(ui);
    await ui.invia();

    assert.equal(ui.esitoForm.textContent, 'Servizio momentaneamente non disponibile');
    assert.equal(ui.esitoForm.classList.contains('picus-errore'), true);
    assert.deepEqual(ui.scelte().map(([id, , spuntata, spenta]) => [id, spuntata, spenta]),
        [['1', true, false], ['2', true, false]], 'le scelte non si perdono');
    assert.equal(ui.campi.disabled, false, 'il modulo torna utilizzabile');
    assert.equal(ui.salva.disabled, false);
    assert.equal(ui.salva.textContent, 'Salva 2 misure nell’offerta');

    server.rifiuta.clear();
    completaOrari(ui);
    await ui.invia();
    assert.deepEqual(server.comandi().map(c => c.body), [
        dichiarazione([1, 2], false),
        dichiarazione([1, 2], false)
    ], 'riprovando parte lo stesso comando');
    assert.deepEqual(ui.ordineRighe(), ['1', '2']);
});

test('lato OPT: senza misura selezionata non parte nessun comando e il campo è segnalato', async t => {
    const server = serverFinto({ offerte: offerteIniziali() });
    const ui = await preparaVistaOpt(t, server);

    completaOrari(ui);
    await ui.invia();

    assert.deepEqual(server.comandi(), []);
    const errore = ui.erroreMisure();
    assert.equal(errore?.textContent, 'Seleziona almeno una misura da aggiungere.');
    assert.equal(errore.getAttribute('role'), 'alert');

    await ui.spunta('2');
    assert.equal(ui.erroreMisure(), null, 'scegliendo una misura l’errore sparisce');
});

test('lato OPT: il rifiuto del server su una misura non più attiva è mostrato e l’offerta non cambia', async t => {
    const server = serverFinto({ offerte: offerteIniziali() });
    const ui = await preparaVistaOpt(t, server);
    // Il Banco disattiva la misura dopo che la OPT ha aperto il modulo.
    server.misure.find(m => m.id === 2).attiva = false;

    await ui.spunta('2');
    completaOrari(ui);
    await ui.invia();

    assert.deepEqual(server.comandi().map(c => [c.metodo, c.url]), [['PUT', '/api/catalogo/offerte-opt/misure']]);
    assert.equal(ui.esitoForm.textContent, 'Misura non selezionabile');
    assert.equal(ui.esitoForm.classList.contains('picus-errore'), true);
    assert.equal(ui.erroreMisure()?.textContent, 'Seleziona una misura attiva del catalogo');
    assert.equal(server.letture('/api/catalogo/offerte-opt/opt-a'), 2, 'dopo l’errore sul campo l’offerta viene riletta');
    assert.deepEqual(ui.ordineRighe(), ['1', '3']);
    assert.deepEqual(ui.scelte().map(([id]) => id), ['1'], 'la misura disattivata non si può più scegliere');
    assert.equal(ui.campi.disabled, false, 'il modulo resta utilizzabile');
});

test('lato OPT: il dialogo conserva la modalità aggiornata e non riattiva una misura ritirata', async t => {
    const server = serverFinto({ offerte: offerteIniziali() });
    const ui = await preparaVistaOpt(t, server);
    const voci = server.offerte['opt-a'];
    for (const ritirata of [false, true]) {
        await ui.pulsante(1, 'Modifica orari').dispatch('click');
        const dialogo = ui.doc._dialog;
        dialogo.close = () => dialogo.dispatch('close');
        compila(dialogo.querySelector('.orari-riga'), pomeriggio);
        if (ritirata) voci.delete('1');
        else voci.get('1').tramiteProfessionista = true;
        await ui.iscrizioni[0].aggiorna({ automatica: true });
        await dialogo.querySelectorAll('button').find(b => b.textContent === 'Salva orari').dispatch('click');
        assert.equal(server.comandi().length, 1);
        assert.deepEqual(JSON.parse(server.comandi()[0].body), { tramiteProfessionista: true, fasce: [pomeriggio] });
        if (ritirata) assert.match(dialogo.textContent, /Misura ritirata/);
    }
});

test('lato OPT: cambiare la modalità dalla riga invia la nuova modalità per quella misura', async t => {
    const server = serverFinto({ offerte: offerteIniziali() });
    const ui = await preparaVistaOpt(t, server);
    assert.equal(ui.pulsante(1, 'Diretta').getAttribute('aria-pressed'), 'true');

    await ui.pulsante(1, 'Professionista esterno').dispatch('click');

    assert.deepEqual(server.comandi().map(c => [c.metodo, c.url, c.body]), [
        ['PUT', '/api/catalogo/offerte-opt/misure/1', JSON.stringify({ tramiteProfessionista: true, fasce: [mattina] })]
    ]);
    assert.equal(ui.pulsante(1, 'Professionista esterno').getAttribute('aria-pressed'), 'true');
    assert.equal(ui.esitoLista.textContent, 'M01 · Accoglienza e ascolto: Tramite professionista esterno.');
});

test('lato OPT: annullando la conferma il ritiro non parte e la misura resta nell’offerta', async t => {
    const server = serverFinto({ offerte: offerteIniziali() });
    const ui = await preparaVistaOpt(t, server);

    const testo = await ui.ritira(1, 'annulla');

    assert.match(testo, /Ritirare «M01 · Accoglienza e ascolto» dall’offerta\?/);
    assert.match(testo, /Non comparirà più nelle nuove ricerche\. Lo storico delle pratiche resta\./);
    assert.deepEqual(server.comandi(), [], 'senza conferma non parte la DELETE');
    assert.deepEqual(ui.ordineRighe(), ['1', '3']);
    assert.equal(ui.pulsante(1, 'Ritira').disabled, false, 'i pulsanti della riga tornano utilizzabili');
    assert.equal(ui.body.children.some(n => n.tagName === 'DIALOG'), false, 'la finestra di conferma viene rimossa');
});

test('lato OPT: confermando il ritiro la misura esce dall’offerta corrente', async t => {
    const server = serverFinto({ offerte: offerteIniziali() });
    const ui = await preparaVistaOpt(t, server);

    await ui.ritira(1, 'conferma');

    assert.deepEqual(server.comandi().map(c => [c.metodo, c.url, c.body]), [
        ['DELETE', '/api/catalogo/offerte-opt/misure/1', undefined]
    ]);
    assert.equal(server.comandi()[0].headers['X-CSRF-TOKEN'], 'csrf-168');
    assert.deepEqual(ui.ordineRighe(), ['3']);
    assert.equal(ui.esitoLista.textContent, 'M01 · Accoglienza e ascolto ritirata dall’offerta.');
    assert.deepEqual(ui.scelte().find(([id]) => id === '1'), ['1', 'M01 · Accoglienza e ascolto', false, false],
        'la misura ritirata si può dichiarare di nuovo');
});

test('lato OPT: una misura disattivata non offre il cambio di modalità ma si può ritirare', async t => {
    const server = serverFinto({ offerte: offerteIniziali() });
    const ui = await preparaVistaOpt(t, server);

    assert.equal(ui.pulsante(3, 'Diretta'), undefined);
    assert.equal(ui.pulsante(3, 'Professionista esterno'), undefined);
    await ui.ritira(3, 'conferma');

    assert.deepEqual(server.comandi().map(c => [c.metodo, c.url]), [['DELETE', '/api/catalogo/offerte-opt/misure/3']]);
    assert.deepEqual(ui.ordineRighe(), ['1']);
});

test('lato OPT: se il server rifiuta il ritiro l’errore compare sulla riga e i pulsanti tornano attivi', async t => {
    const server = serverFinto({ offerte: offerteIniziali() });
    const ui = await preparaVistaOpt(t, server);
    // La misura è già stata ritirata da un'altra sessione della stessa OPT.
    server.offerte['opt-a'].delete('1');

    await ui.ritira(1, 'conferma');

    const esitoRiga = ui.riga(1).querySelector('p.picus-esito');
    assert.equal(esitoRiga.textContent, 'La risorsa richiesta non è disponibile.');
    assert.equal(esitoRiga.classList.contains('picus-errore'), true);
    assert.equal(ui.pulsante(1, 'Ritira').disabled, false);
});

// -------------------------------------------------------------------------------------------------
// Lato Banco
// -------------------------------------------------------------------------------------------------

/** Nodi della vista Banco come in banco/dashboard.html: scelta dell'organizzazione e offerta. */
function costruisciVistaBanco() {
    const body = new NodoFinto('body');
    body.dataset = { utente: 'banco-1', area: 'banco' };
    const form = new NodoFinto('form', { id: 'consulta-offerta' });
    const campi = new NodoFinto('fieldset', { classe: 'campi-form' });
    const etichetta = new NodoFinto('label', { classe: 'campo' });
    const select = new SelectFinto('select');
    select.name = 'optId';
    // Come in banco/dashboard.html: solo la voce vuota, le organizzazioni arrivano dalla rubrica.
    select.append(new OpzioneFinta('Seleziona un’organizzazione', ''));
    etichetta.append(select);
    const consulta = new NodoFinto('button');
    consulta.type = 'submit';
    campi.append(etichetta, consulta);
    const esito = new NodoFinto('p', { classe: 'picus-esito' });
    form.append(campi, esito);
    form.elements = { optId: select };
    const lista = new NodoFinto('div', { id: 'offerta-banco' });
    lista.hidden = true;
    body.append(form, lista);
    const nodi = new Map([[form.id, form], [lista.id, lista]]);
    return { body, nodi, form, select, esito, lista };
}

/** Comandi e letture sulla vista Banco già avviata. */
function interfacciaBanco(dom) {
    const { form, select, lista } = dom;
    const voci = () => lista.querySelectorAll('article.offerta-voce').filter(v => !v.hidden);
    return {
        ...dom, voci,
        testoVoci: () => voci().map(v => v.textContent),
        codiciVoci: () => voci().map(v => v.querySelector('.misura-codice').textContent),
        scegli: async valore => {
            select.value = valore;
            await select.dispatch('change');
            await attendiGiri();
        },
        consulta: () => form.dispatch('submit', { preventDefault() {} })
    };
}

/** La scheda delle offerte è visibile: chi si iscrive dopo riceve l'ultimo valore pubblicato. */
function mostraSchedaOfferte(doc) {
    pubblica(EVENTI.SCHEDA_MOSTRATA, { pannello: { id: 'catalogo-view-offerte' } }, doc);
}

async function preparaVistaBanco(t, server, { schedaVisibile = true } = {}) {
    const dom = costruisciVistaBanco();
    const doc = installaAmbiente(t, { body: dom.body, nodi: dom.nodi, server });
    if (schedaVisibile) mostraSchedaOfferte(doc);
    const { initOfferteLatoBanco } = await import(
        '../../main/resources/static/js/offerte-lato-banco.js?test168=' + Math.random()
    );
    initOfferteLatoBanco();
    await attendiGiri();
    return interfacciaBanco(dom);
}

test('lato Banco: le organizzazioni si leggono dalla rubrica solo quando la scheda delle offerte è visibile', async t => {
    const server = serverFinto();
    server.rubricaOpt = [
        { id: 'opt-b', nome: 'OPT Beta', riferimento: 'B-1', stato: 'REVOCATO', omonimo: false },
        { id: 'opt-a', nome: 'OPT Alfa', riferimento: '', stato: 'ATTIVO', omonimo: false }
    ];
    const ui = await preparaVistaBanco(t, server, { schedaVisibile: false });

    assert.equal(server.chiamate.filter(c => c.url.startsWith('/api/utenze/rubrica')).length, 0,
        'nessuna lettura con la scheda nascosta');
    assert.deepEqual(ui.select.options.map(o => o.value), ['']);

    mostraSchedaOfferte(globalThis.document);
    await attendiGiri();

    assert.deepEqual(server.chiamate.filter(c => c.url.startsWith('/api/utenze/rubrica')).map(c => c.url),
        ['/api/utenze/rubrica?ruolo=OPT&pagina=0&dimensione=100']);
    assert.deepEqual(ui.select.options.map(o => [o.value, o.textContent]), [
        ['', 'Seleziona un’organizzazione'],
        ['opt-a', 'OPT Alfa'],
        ['opt-b', 'OPT Beta · B-1 · Account revocato']
    ]);
});

test('lato Banco: senza la rubrica l’errore è mostrato, e gli omonimi arrivano segnati dal server', async t => {
    const server = serverFinto();
    server.rubricaNonDisponibile = true;
    const ui = await preparaVistaBanco(t, server);

    assert.equal(ui.esito.classList.contains('picus-errore'), true);
    assert.match(ui.esito.textContent, /Impossibile leggere l’elenco delle organizzazioni/);
    assert.deepEqual(ui.select.options.map(o => o.value), [''], 'nessun elenco ricavato dalla pagina');

    server.rubricaNonDisponibile = false;
    // L'omonima di OPT Alfa sta in un'altra pagina della rubrica: lo sa solo il server.
    server.rubricaOpt = [
        { id: 'opt-a', nome: 'OPT Alfa', riferimento: 'A-1', stato: 'ATTIVO', omonimo: true },
        { id: 'opt-c', nome: 'OPT Gamma', riferimento: '', stato: 'ATTIVO', omonimo: false }
    ];
    mostraSchedaOfferte(globalThis.document);
    await attendiGiri();

    assert.equal(ui.esito.textContent, '');
    assert.deepEqual(ui.select.options.map(o => o.textContent),
        ['Seleziona un’organizzazione', 'OPT Alfa · A-1 · ID opt-a', 'OPT Gamma']);
});

test('lato Banco: consulta in sola lettura l’offerta corrente di un’organizzazione', async t => {
    const server = serverFinto({ offerte: { 'opt-a': [
        { misuraId: 1, tramiteProfessionista: false, fasce: [pomeriggio, mercoledi, mattina] },
        { misuraId: 3, tramiteProfessionista: true }
    ] } });
    const ui = await preparaVistaBanco(t, server);

    await ui.scegli('opt-a');

    assert.equal(server.letture('/api/catalogo/offerte-opt/opt-a'), 1);
    assert.equal(ui.lista.hidden, false);
    assert.deepEqual(ui.testoVoci(), [
        'M01Accoglienza e ascoltoLunedì 09:00–11:00, 14:00–16:00Mercoledì 09:15–11:30Modalità dichiarataDirettamente dall’organizzazioneStato in catalogoAttiva',
        'M03Accompagnamento ai serviziOrari da completareModalità dichiarataTramite professionista esternoStato in catalogoDisattivata'
    ]);
    assert.equal(ui.esito.textContent, 'OPT Alfa: 2 misure dichiarate.');
    assert.equal(ui.lista.querySelectorAll('article.offerta-voce button').length, 0, 'nessuna azione sull’offerta');
    assert.deepEqual(server.comandi(), [], 'la consultazione non invia comandi');
});

test('lato Banco: dopo il ritiro della OPT la nuova consultazione mostra solo l’offerta corrente', async t => {
    const server = serverFinto({ offerte: { 'opt-a': [
        { misuraId: 1, tramiteProfessionista: false },
        { misuraId: 2, tramiteProfessionista: true }
    ] } });
    const ui = await preparaVistaBanco(t, server);
    await ui.scegli('opt-a');
    assert.equal(ui.voci().length, 2);

    server.offerte['opt-a'].delete('1');
    await ui.consulta();

    assert.equal(server.letture('/api/catalogo/offerte-opt/opt-a'), 2, 'ogni consultazione rilegge l’offerta dal server');
    assert.deepEqual(ui.codiciVoci(), ['M02']);
    assert.equal(ui.esito.textContent, 'OPT Alfa: 1 misura dichiarata.');
});

test('lato Banco: un’organizzazione senza misure ha un’offerta vuota dichiarata', async t => {
    const server = serverFinto();
    const ui = await preparaVistaBanco(t, server);

    await ui.scegli('opt-b');

    assert.equal(ui.esito.textContent, 'Nessuna misura dichiarata da OPT Beta.');
    assert.equal(ui.voci().length, 0);
    assert.match(ui.lista.textContent, /Nessuna misura attualmente dichiarata dall’organizzazione selezionata\./);
});

test('lato Banco: senza organizzazione scelta non parte la lettura e il campo è segnalato', async t => {
    const server = serverFinto();
    const ui = await preparaVistaBanco(t, server);

    ui.select.value = '';
    await ui.consulta();

    assert.equal(server.chiamate.filter(c => c.url.startsWith('/api/catalogo/offerte-opt/')).length, 0);
    assert.equal(ui.select.getAttribute('aria-invalid'), 'true');
    assert.equal(ui.select.parentElement.querySelector('.picus-errore')?.textContent,
        'Seleziona un’organizzazione per consultarne l’offerta.');
});

test('lato Banco: una risposta tardiva non sostituisce l’offerta dell’organizzazione scelta dopo', async t => {
    const server = serverFinto({ offerte: {
        'opt-a': [{ misuraId: 1, tramiteProfessionista: false }],
        'opt-b': [{ misuraId: 2, tramiteProfessionista: true }]
    } });
    const { risposta: lettaTardi, consegna: rilascia } = rispostaInSospeso();
    server.trattieni.set('/api/catalogo/offerte-opt/opt-a', lettaTardi);
    const ui = await preparaVistaBanco(t, server);

    ui.select.value = 'opt-a';
    await ui.select.dispatch('change');
    await ui.scegli('opt-b');
    rilascia();
    await attendiGiri();

    assert.deepEqual(ui.codiciVoci(), ['M02']);
    assert.equal(ui.esito.textContent, 'OPT Beta: 1 misura dichiarata.');
});

test('lato Banco: un rifiuto del server è mostrato come errore senza voci', async t => {
    const server = serverFinto({ offerte: { 'opt-a': [{ misuraId: 1, tramiteProfessionista: false }] } });
    server.vietata = 'opt-a';
    const ui = await preparaVistaBanco(t, server);

    await ui.scegli('opt-a');

    assert.equal(ui.esito.classList.contains('picus-errore'), true);
    assert.match(ui.esito.textContent, /Non hai il permesso/);
    assert.equal(ui.voci().length, 0);
    assert.equal(ui.lista.hidden, true);
});

// -------------------------------------------------------------------------------------------------
// Avvio dalle dashboard
// -------------------------------------------------------------------------------------------------

/** Aggiunge la cornice che avvio-dashboard.js si aspetta: uscita, esito, menu e pannello della sezione. */
function aggiungiCorniceDashboard(body, area, sezione) {
    body.dataset.area = area;
    const voce = new NodoFinto('a');
    voce.hash = '#' + sezione;
    const menu = new NodoFinto('nav', { classe: 'area-nav' });
    menu.append(voce);
    body.append(
        new NodoFinto('button', { id: 'logout' }),
        new NodoFinto('p', { id: 'area-esito' }),
        new NodoFinto('a', { classe: 'skip-link' }),
        new NodoFinto('main', { id: 'contenuto' }),
        menu,
        new NodoFinto('section', { id: sezione })
    );
}

/** window, location e history minimi per la navigazione; il promemoria periodico non parte davvero. */
function installaBrowser(t) {
    sostituisciGlobali(t, {
        window: { addEventListener() {}, matchMedia: () => ({ matches: false, addEventListener() {} }), scrollTo() {} },
        location: { hash: '' },
        history: { pushState() {} }
    });
    // Il promemoria periodico e l'attesa della prima lettura avanzano solo quando il test lo chiede.
    t.mock.timers.enable({ apis: ['setInterval', 'setTimeout'] });
}

async function avviaDashboardDi(t, dom, server, area, sezione, primaDellAvvio = () => {}) {
    aggiungiCorniceDashboard(dom.body, area, sezione);
    const doc = installaAmbiente(t, { body: dom.body, nodi: dom.nodi, server });
    installaBrowser(t);
    primaDellAvvio(doc);
    const { avviaDashboard } = await import('../../main/resources/static/js/avvio-dashboard.js');
    avviaDashboard();
    await attendiGiri(20);
    return doc;
}

test('avvio della dashboard OPT: il modulo dell’offerta si attiva e la dichiarazione raggiunge il server', async t => {
    const server = serverFinto({ offerte: { 'opt-a': [] }, altreLetture: true });
    const dom = costruisciVistaOpt();
    const doc = await avviaDashboardDi(t, dom, server, 'opt', 'offerta');
    const ui = interfacciaOpt(dom, doc);
    // Senza flusso degli aggiornamenti la prima lettura parte comunque, entro il tempo massimo.
    t.mock.timers.tick(PRIMA_LETTURA_ENTRO);
    await attendiGiri(20);

    assert.equal(ui.campi.disabled, false, 'l’avvio della dashboard abilita il modulo dell’offerta');
    assert.equal(server.letture('/api/catalogo/offerte-opt/opt-a'), 1);
    assert.deepEqual(ui.scelte().map(([id, testo]) => [id, testo]), [
        ['1', 'M01 · Accoglienza e ascolto'],
        ['2', 'M02 · Informazione consulenza e orientamento']
    ]);

    await ui.spunta('1');
    ui.modalita.value = 'false';
    completaOrari(ui);
    await ui.invia();

    assert.deepEqual(server.comandi().map(c => [c.metodo, c.url, c.body]), [
        ['PUT', '/api/catalogo/offerte-opt/misure', dichiarazione([1], false)]
    ]);
    assert.deepEqual(ui.ordineRighe(), ['1']);
});

test('avvio della dashboard Banco: la consultazione dell’offerta di un’organizzazione è collegata', async t => {
    const server = serverFinto({ offerte: { 'opt-a': [{ misuraId: 1, tramiteProfessionista: true }] }, altreLetture: true });
    const dom = costruisciVistaBanco();
    await avviaDashboardDi(t, dom, server, 'banco', 'catalogo', mostraSchedaOfferte);
    const ui = interfacciaBanco(dom);

    await ui.scegli('opt-a');

    assert.equal(server.letture('/api/catalogo/offerte-opt/opt-a'), 1);
    assert.equal(ui.lista.hidden, false);
    assert.deepEqual(ui.codiciVoci(), ['M01']);
    assert.match(ui.testoVoci()[0], /Tramite professionista esterno/);
    assert.equal(ui.esito.textContent, 'OPT Alfa: 1 misura dichiarata.');
    assert.deepEqual(server.comandi(), []);
});
