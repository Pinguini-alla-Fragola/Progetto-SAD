/**
 * Scheda «Assistenti AI» delle impostazioni del Banco: i tentativi da decidere con «Ammetti» e «Ignora», una levetta
 * per ruolo con il numero di collegati e «vedi chi», gli assistenti ammessi con la loro levetta e «Ammetti un altro
 * assistente», e dove si confermano le azioni, con il 409 che rilegge la scelta in vigore.
 */
import test from 'node:test';
import assert from 'node:assert/strict';
import { NodoFinto } from './supporto/dom-finto.mjs';
import { attendiGiri, sostituisciGlobali } from './supporto/ambiente.mjs';
import { conEventi } from './supporto/documento-eventi.mjs';
import { EVENTI, ascolta, pubblica } from '../../main/resources/static/js/eventi-area.js';
import {
    RUOLI_ASSISTENTI, descriviAmmesso, descriviRuoloAssistenti, initAssistentiBanco
} from '../../main/resources/static/js/impostazioni-assistenti.js';

const BASE = '/api/assistenti/impostazioni';
const ADESSO = Date.parse('2026-12-14T17:20:00Z');

/** Nodo che risale ai genitori con closest, come nel browser. */
class Nodo extends NodoFinto {
    closest(selettore) {
        for (let nodo = this; nodo; nodo = nodo.parentElement) if (nodo.matches?.(selettore)) return nodo;
        return null;
    }
}

const nodo = (tag, id, campi = {}) => Object.assign(new Nodo(tag, { id }), campi);

/** Server delle impostazioni: tre ruoli, gli ammessi, i tentativi e la modalità di conferma. */
function server({ ammessi = [], tentativi = [], collegati = { BANCO: 0, OPT: 0, OPERATORE: 0 } } = {}) {
    const ruoli = Object.fromEntries(RUOLI_ASSISTENTI.map(([ruolo]) =>
        [ruolo, { ruolo, attivi: false, versioneRecord: 0, aggiornataIl: null }]));
    const stato = {
        ruoli, collegati, ammessi: structuredClone(ammessi), tentativi: structuredClone(tentativi),
        conferma: { modalita: 'CHAT', versioneRecord: 3 }, rifiutaDominio: null, confermaCambiata: false
    };
    const riepilogo = () => ({
        ruoli: Object.values(ruoli).map(ruolo => ({ ...ruolo, collegati: collegati[ruolo.ruolo] })),
        ammessi: structuredClone(stato.ammessi), tentativi: structuredClone(stato.tentativi), conferma: { ...stato.conferma }
    });
    const rispondi = (metodo, url, corpo) => {
        const ruolo = url.match(/\/ruoli\/(\w+)$/)?.[1];
        if (ruolo && metodo === 'GET') return Response.json(ruoli[ruolo]);
        if (ruolo && metodo === 'PUT') {
            Object.assign(ruoli[ruolo], { attivi: corpo.attivi, versioneRecord: ruoli[ruolo].versioneRecord + 1,
                aggiornataIl: '2026-12-13T08:00:00Z' });
            return Response.json(ruoli[ruolo]);
        }
        if (url === `${BASE}/riepilogo`) return Response.json(riepilogo());
        if (url === `${BASE}/domini` && metodo === 'POST') {
            if (stato.rifiutaDominio) {
                return Response.json({ messaggio: 'Controlla l\'impostazione', campi: { dominio: stato.rifiutaDominio } },
                    { status: 400 });
            }
            stato.ammessi.push({ host: corpo.dominio, nome: null, attivo: true, collegati: 0, aggiuntoIl: '2026-12-14T17:00:00Z' });
            return Response.json(stato.ammessi);
        }
        const ammesso = url.match(/\/ammessi\/(.+)$/)?.[1];
        if (ammesso && metodo === 'PUT') {
            const trovato = stato.ammessi.find(({ host }) => host === decodeURIComponent(ammesso));
            trovato.attivo = corpo.attivo;
            return Response.json(trovato);
        }
        const tentativo = url.match(/\/tentativi\/(\w+)\/(ammissione|rifiuto)$/);
        if (tentativo) {
            const [, id, passo] = tentativo;
            const scelto = stato.tentativi.find(voce => voce.id === id);
            stato.tentativi = stato.tentativi.filter(voce => voce.id !== id);
            if (passo === 'ammissione') {
                stato.ammessi.push({ host: scelto.host, nome: scelto.nome, attivo: true, collegati: 0, aggiuntoIl: '2026-12-14T17:20:00Z' });
            }
            return Response.json(riepilogo());
        }
        if (url === `${BASE}/conferma` && metodo === 'PUT') {
            if (stato.confermaCambiata) {
                stato.conferma = { modalita: 'PICUS', versioneRecord: stato.conferma.versioneRecord + 1 };
                return Response.json({ messaggio: 'Cambiata nel frattempo' }, { status: 409 });
            }
            stato.conferma = { modalita: corpo.modalita, versioneRecord: corpo.versioneRecord + 1 };
            return Response.json(stato.conferma);
        }
        return Response.json({ messaggio: 'Non trovato' }, { status: 404 });
    };
    return { stato, rispondi };
}

function pagina(t, srv, { conferma = true } = {}) {
    const chiamate = [];
    const domande = [];
    const sezione = nodo('section', 'impostazioni');
    const pannello = nodo('section', 'impostazioni-assistenti', { hidden: true });
    pannello.closest = selettore => (selettore === '.area-panel' ? sezione : null);
    const nodi = [pannello, nodo('p', 'assistenti-esito'), nodo('p', 'assistenti-riepilogo-stato'),
        nodo('button', 'riprova-riepilogo-assistenti', { hidden: true }),
        nodo('section', 'tentativi-assistenti', { hidden: true }), nodo('ul', 'tentativi-assistenti-elenco'),
        nodo('p', 'tentativi-assistenti-esito'), nodo('p', 'ammessi-assistenti-vuoto', { hidden: true }),
        nodo('p', 'ammessi-assistenti-esito'), nodo('p', 'conferma-assistenti-esito')];
    for (const [, suffisso] of RUOLI_ASSISTENTI) {
        const leva = nodo('button', `leva-assistenti-${suffisso}`, { disabled: true });
        leva.setAttribute('aria-checked', 'false');
        nodi.push(leva, nodo('p', `stato-assistenti-${suffisso}`),
            nodo('button', `riprova-assistenti-${suffisso}`, { hidden: true }));
    }
    const ammessi = nodo('ul', 'ammessi-assistenti');
    ammessi.setAttribute('aria-busy', 'true');
    const etichetta = nodo('label');
    const campo = nodo('input', null, { name: 'dominio' });
    etichetta.append(campo);
    const invio = nodo('button');
    invio.setAttribute('type', 'submit');
    const modulo = nodo('form', 'modulo-dominio-assistenti');
    modulo.append(etichetta, invio);
    modulo.elements = { namedItem: nome => (nome === 'dominio' ? campo : null) };
    modulo.reset = () => { campo.value = ''; };
    const scelta = nodo('fieldset', 'conferma-assistenti', { disabled: true });
    const radio = ['CHAT', 'PICUS'].map(valore => {
        const input = nodo('input', null, { value: valore, checked: false });
        input.setAttribute('type', 'radio');
        scelta.append(input);
        return input;
    });
    const schedaCollegati = nodo('button', 'impostazioni-tab-assistenti-collegati');
    schedaCollegati.setAttribute('role', 'tab');
    schedaCollegati.dataset.vista = 'assistenti-collegati';
    let schedaAperta = 0;
    schedaCollegati.click = () => { schedaAperta += 1; };
    nodi.push(ammessi, modulo, scelta);
    const perId = new Map(nodi.map(n => [n.id, n]));
    const documento = conEventi({
        getElementById: id => perId.get(id) ?? null,
        querySelector: selettore => (selettore === '[role="tab"][data-vista="assistenti-collegati"]' ? schedaCollegati : null),
        createElement: tag => new Nodo(tag),
        createElementNS: (_, tag) => new Nodo(tag),
        createTextNode: testo => String(testo),
        body: new Nodo('body'),
        activeElement: null
    });
    sostituisciGlobali(t, {
        document: documento,
        fetch: async (url, opzioni = {}) => {
            if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' });
            const metodo = opzioni.method ?? 'GET';
            const corpo = opzioni.body ? JSON.parse(opzioni.body) : undefined;
            chiamate.push({ metodo, url, corpo });
            return srv.rispondi(metodo, url, corpo);
        }
    });
    const byId = id => perId.get(id);
    const attendi = () => attendiGiri(8);
    return {
        byId, ammessi, campo, modulo, radio, scelta, chiamate, domande, documento, schedaAperta: () => schedaAperta,
        tentativi: () => byId('tentativi-assistenti-elenco').children,
        avvia: () => initAssistentiBanco({
            segui: () => () => {},
            adesso: () => ADESSO,
            conferma: async domanda => { domande.push(domanda); return conferma; }
        }),
        mostraScheda: async () => {
            pannello.hidden = false;
            pubblica(EVENTI.SCHEDA_MOSTRATA, { pannello }, documento);
            await attendi();
        },
        clic: async pulsante => {
            await pulsante.dispatch('click', { target: pulsante, preventDefault() {} });
            await attendi();
        },
        invia: async valore => {
            campo.value = valore;
            await modulo.dispatch('submit');
            await attendi();
        },
        scegli: async valore => {
            const input = radio.find(r => r.value === valore);
            for (const r of radio) r.checked = r === input;
            await scelta.dispatch('change', { target: input });
            await attendi();
        }
    };
}

const pulsanteDi = (riga, testo) => riga.querySelectorAll('button').find(b => b.textContent === testo);

test('stato sotto ogni ruolo e sotto ogni assistente ammesso', () => {
    assert.equal(descriviRuoloAssistenti({ attivi: false }, 0), 'Spenti · nessuno può collegarne uno');
    assert.equal(descriviRuoloAssistenti({ attivi: true }, 1), 'Accesi · 1 assistente collegato');
    assert.equal(descriviRuoloAssistenti({ attivi: true }, 4), 'Accesi · 4 assistenti collegati');
    assert.equal(descriviRuoloAssistenti({ attivi: true }), 'Accesi');
    assert.equal(descriviRuoloAssistenti({ attivi: false }, 2), 'Spenti · 2 assistenti collegati, che non ricevono risposte');
    assert.equal(descriviAmmesso({ host: 'assistente.example', nome: 'Assistente Esempio', collegati: 3 }),
        ' · assistente.example · 3 collegati');
    assert.equal(descriviAmmesso({ host: 'assistente.example', nome: null, collegati: 0 }), ' · nessuno collegato');
});

test('la scheda legge i tre ruoli e il riepilogo solo quando si vede', async t => {
    const p = pagina(t, server({ collegati: { BANCO: 1, OPT: 4, OPERATORE: 0 } }));
    await p.avvia();
    assert.deepEqual(p.chiamate, []);

    await p.mostraScheda();
    assert.deepEqual(p.chiamate.map(({ url }) => url).sort(), [
        `${BASE}/riepilogo`, `${BASE}/ruoli/BANCO`, `${BASE}/ruoli/OPERATORE`, `${BASE}/ruoli/OPT`]);
    for (const [, suffisso] of RUOLI_ASSISTENTI) assert.equal(p.byId(`leva-assistenti-${suffisso}`).disabled, false);
    assert.equal(p.byId('stato-assistenti-operatore').textContent, 'Spenti · nessuno può collegarne uno');
    assert.match(p.byId('stato-assistenti-opt').textContent, /^Spenti · 4 assistenti collegati, che non ricevono risposte · vedi chi$/);
    assert.equal(p.byId('tentativi-assistenti').hidden, true, '«Da decidere» nascosto senza tentativi');
    assert.equal(p.byId('ammessi-assistenti-vuoto').hidden, false);
    assert.equal(p.ammessi.hasAttribute('aria-busy'), false);
    assert.equal(p.scelta.disabled, false);
    assert.equal(p.radio[0].checked, true);
});

test('accendere un ruolo salva subito, senza dialog, e tiene il numero di collegati', async t => {
    const p = pagina(t, server({ collegati: { BANCO: 1, OPT: 0, OPERATORE: 0 } }));
    await p.avvia();
    await p.mostraScheda();

    await p.clic(p.byId('leva-assistenti-banco'));
    assert.deepEqual(p.chiamate.at(-1), { metodo: 'PUT', url: `${BASE}/ruoli/BANCO`, corpo: { attivi: true, versioneRecord: 0 } });
    assert.deepEqual(p.domande, []);
    assert.equal(p.byId('leva-assistenti-banco').getAttribute('aria-checked'), 'true');
    assert.match(p.byId('stato-assistenti-banco').textContent, /^Accesi · 1 assistente collegato · vedi chi$/);
    assert.equal(p.byId('stato-assistenti-banco').dataset.tono, 'ok');
});

test('«vedi chi» apre gli assistenti collegati filtrati sul ruolo', async t => {
    const p = pagina(t, server({ collegati: { BANCO: 0, OPT: 2, OPERATORE: 0 } }));
    const ricevuti = [];
    await p.avvia();
    await p.mostraScheda();
    ascolta(EVENTI.ASSISTENTI_COLLEGATI_RUOLO, dettaglio => ricevuti.push(dettaglio), { documento: p.documento });

    const vedi = p.byId('stato-assistenti-opt').querySelector('a');
    await p.clic(vedi);
    assert.deepEqual(ricevuti.at(-1), { ruolo: 'OPT' });
    assert.equal(p.schedaAperta(), 1);
});

test('«Da decidere»: un tentativo con account, assistente, sito e ora; «Ammetti» lo porta tra gli ammessi', async t => {
    const p = pagina(t, server({ tentativi: [{ id: 't1', host: 'assistente.example', nome: 'Assistente Esempio',
        account: { id: 9, nome: 'Organizzazione di Prova' }, ruolo: 'OPT', tentatoIl: '2026-12-14T16:52:00Z' }] }));
    await p.avvia();
    await p.mostraScheda();

    assert.equal(p.byId('tentativi-assistenti').hidden, false);
    const [riga] = p.tentativi();
    assert.match(riga.textContent,
        /Organizzazione di Prova ha provato a collegare Assistente Esempio, che non è tra gli assistenti ammessi\./);
    assert.match(riga.textContent, /Oggi alle 17:52 · sito assistente\.example · OPT/);

    await p.clic(pulsanteDi(riga, 'Ammetti'));
    assert.deepEqual(p.chiamate.at(-1), { metodo: 'POST', url: `${BASE}/tentativi/t1/ammissione`, corpo: undefined });
    assert.equal(p.byId('tentativi-assistenti').hidden, true);
    assert.equal(p.ammessi.children.length, 1);
    assert.match(p.ammessi.children[0].textContent, /Assistente Esempio/);
    assert.equal(p.byId('tentativi-assistenti-esito').textContent,
        'Assistente Esempio ora è tra gli assistenti ammessi. Organizzazione di Prova può riprovare a collegarlo.');
});

test('«Ignora» toglie il tentativo senza ammettere l’assistente', async t => {
    const p = pagina(t, server({ tentativi: [{ id: 't1', host: 'assistente.example', nome: null,
        account: { id: 9, nome: 'Organizzazione di Prova' }, ruolo: 'OPT', tentatoIl: '2026-12-14T16:52:00Z' }] }));
    await p.avvia();
    await p.mostraScheda();

    await p.clic(pulsanteDi(p.tentativi()[0], 'Ignora'));
    assert.deepEqual(p.chiamate.at(-1), { metodo: 'POST', url: `${BASE}/tentativi/t1/rifiuto`, corpo: undefined });
    assert.equal(p.ammessi.children.length, 0);
    assert.equal(p.byId('tentativi-assistenti-esito').textContent, 'Ignorato. assistente.example resta fuori.');
});

test('un assistente ammesso ha nome, collegati e levetta; spegnerlo con collegati chiede conferma', async t => {
    const p = pagina(t, server({ ammessi: [{ host: 'assistente.example', nome: 'Assistente Esempio', attivo: true,
        collegati: 3, aggiuntoIl: '2026-12-01T08:00:00Z' }] }));
    await p.avvia();
    await p.mostraScheda();

    const [riga] = p.ammessi.children;
    assert.match(riga.textContent, /Assistente Esempio · assistente\.example · 3 collegati/);
    const leva = riga.querySelector('.leva');
    assert.equal(leva.getAttribute('aria-checked'), 'true');
    assert.equal(leva.getAttribute('role'), 'switch');

    await p.clic(leva);
    assert.equal(p.domande[0].titolo, 'Spegnere Assistente Esempio?');
    assert.equal(p.domande[0].pericolo, true);
    assert.deepEqual(p.chiamate.at(-1), { metodo: 'PUT', url: `${BASE}/ammessi/assistente.example`, corpo: { attivo: false } });
    assert.equal(leva.getAttribute('aria-checked'), 'false');
    assert.equal(p.byId('ammessi-assistenti-esito').textContent, 'Assistente Esempio è spento.');
});

test('rinunciare allo spegnimento non chiama il server; accendere non chiede nulla', async t => {
    const srv = server({ ammessi: [
        { host: 'assistente.example', nome: 'Assistente Esempio', attivo: true, collegati: 1, aggiuntoIl: '2026-12-01T08:00:00Z' },
        { host: 'altro.example', nome: null, attivo: false, collegati: 0, aggiuntoIl: '2026-12-01T08:00:00Z' }] });
    const p = pagina(t, srv, { conferma: false });
    await p.avvia();
    await p.mostraScheda();
    const prima = p.chiamate.length;

    await p.clic(p.ammessi.children[0].querySelector('.leva'));
    assert.equal(p.chiamate.length, prima);
    assert.equal(p.ammessi.children[0].querySelector('.leva').getAttribute('aria-checked'), 'true');

    await p.clic(p.ammessi.children[1].querySelector('.leva'));
    assert.equal(p.domande.length, 1);
    assert.deepEqual(p.chiamate.at(-1), { metodo: 'PUT', url: `${BASE}/ammessi/altro.example`, corpo: { attivo: true } });
});

test('«Ammetti un altro assistente»: il sito vuoto si segnala sul campo, quello valido entra nell’elenco', async t => {
    const p = pagina(t, server());
    await p.avvia();
    await p.mostraScheda();
    const prima = p.chiamate.length;

    await p.invia('   ');
    assert.equal(p.chiamate.length, prima);
    assert.equal(p.campo.getAttribute('aria-invalid'), 'true');

    await p.invia(' assistente.example ');
    assert.deepEqual(p.chiamate.at(-1), { metodo: 'POST', url: `${BASE}/domini`, corpo: { dominio: 'assistente.example' } });
    assert.equal(p.ammessi.children.length, 1);
    assert.equal(p.byId('ammessi-assistenti-vuoto').hidden, true);
    assert.equal(p.byId('ammessi-assistenti-esito').textContent, 'assistente.example è ammesso.');
    assert.equal(p.campo.value, '');
});

test('un sito che il server rifiuta mostra il suo messaggio sul campo', async t => {
    const srv = server();
    srv.stato.rifiutaDominio = 'Scrivi solo il sito, per esempio assistente.example.';
    const p = pagina(t, srv);
    await p.avvia();
    await p.mostraScheda();

    await p.invia('https://assistente.example/percorso');
    assert.equal(p.campo.getAttribute('aria-invalid'), 'true');
    assert.match(p.campo.parentElement.textContent, /Scrivi solo il sito/);
    assert.equal(p.campo.value, 'https://assistente.example/percorso', 'il testo resta da correggere');
});

test('«Sempre in PICUS» si salva con la revisione letta', async t => {
    const p = pagina(t, server());
    await p.avvia();
    await p.mostraScheda();

    await p.scegli('PICUS');
    assert.deepEqual(p.chiamate.at(-1), { metodo: 'PUT', url: `${BASE}/conferma`, corpo: { modalita: 'PICUS', versioneRecord: 3 } });
    assert.equal(p.radio[1].checked, true);
    assert.equal(p.byId('conferma-assistenti-esito').textContent, 'Da ora ogni azione si conferma in PICUS.');
});

test('se un altro account ha cambiato la conferma, si rilegge quella in vigore e lo si dice', async t => {
    const srv = server();
    srv.stato.confermaCambiata = true;
    const p = pagina(t, srv);
    await p.avvia();
    await p.mostraScheda();

    await p.scegli('CHAT');
    assert.equal(p.chiamate.filter(({ url }) => url === `${BASE}/conferma`).length, 0, 'già quella in vigore: niente da salvare');
    await p.scegli('PICUS');
    assert.equal(p.chiamate.at(-1).url, `${BASE}/riepilogo`);
    assert.equal(p.radio[1].checked, true);
    assert.match(p.byId('conferma-assistenti-esito').textContent, /Un altro account del Banco ha cambiato/);
});
