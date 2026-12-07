import test from 'node:test';
import assert from 'node:assert/strict';
import { aggiungiFinePeriodo, initConteggiOpt, valoreConteggio } from '../../main/resources/static/js/conteggi-opt.js';

test('mantiene esatti i conteggi nelle richieste JSON', () => {
    assert.equal(valoreConteggio('0'), 0);
    assert.equal(valoreConteggio('9007199254740991'), Number.MAX_SAFE_INTEGER);
    assert.equal(valoreConteggio('9007199254740993'), '9007199254740993');
    assert.equal(valoreConteggio('9223372036854775807'), '9223372036854775807');
    for (const valore of ['', '-1', '1.5', '1e2', '9223372036854775808']) {
        assert.throws(() => valoreConteggio(valore));
    }
});

test('aggiunge il periodo finale solo quando entrambi i campi sono presenti', () => {
    const params = new URLSearchParams({ anno: '2025', trimestre: '2' });
    aggiungiFinePeriodo(params, '', '');
    assert.equal(params.toString(), 'anno=2025&trimestre=2');
    assert.throws(() => aggiungiFinePeriodo(params, '2026', ''));
    assert.throws(() => aggiungiFinePeriodo(params, '', '1'));
    assert.equal(params.toString(), 'anno=2025&trimestre=2');
    aggiungiFinePeriodo(params, '2026', '1');
    assert.equal(params.toString(), 'anno=2025&trimestre=2&annoFine=2026&trimestreFine=1');
});

class Elemento {
    children = [];
    eventi = {};
    dataset = {};
    value = '';
    classList = { add() {} };

    constructor(tag = '') { this.tag = tag; }
    get parentElement() { return this.padre ?? null; }
    get childElementCount() { return this.children.length; }
    get nextElementSibling() { return this.padre.children[this.padre.children.indexOf(this) + 1]; }
    get previousElementSibling() { return this.padre.children[this.padre.children.indexOf(this) - 1]; }
    get options() { return this.children; }
    get textContent() { return this.testo ?? this.children.map(figlio => figlio.textContent).join(''); }
    set textContent(valore) { this.testo = String(valore); this.children = []; }
    append(...nodi) {
        for (const nodo of nodi) {
            nodo.padre = this;
            this.children.push(nodo);
        }
    }
    add(nodo) { this.append(nodo); }
    replaceChildren(...nodi) { this.children = []; this.append(...nodi); }
    remove() { this.padre.children.splice(this.padre.children.indexOf(this), 1); }
    focus() { document.activeElement = this; }
    querySelector(selettore) { return this.querySelectorAll(selettore)[0]; }
    querySelectorAll(selettore) {
        const corrisponde = nodo => selettore.startsWith('.')
            ? (nodo.className ?? '').split(' ').includes(selettore.slice(1))
            : selettore === `${nodo.tag}[name="${nodo.name}"]`;
        return this.children.flatMap(nodo => [
            ...(corrisponde(nodo) ? [nodo] : []), ...nodo.querySelectorAll(selettore)
        ]);
    }
    setAttribute() {}
    removeAttribute() {}
    closest() { return null; }
    contains(nodo) { return this === nodo || this.children.some(figlio => figlio.contains(nodo)); }
    addEventListener(evento, azione) { this.eventi[evento] = azione; }
    invia() { return this.eventi.submit({ preventDefault() {} }); }
}

/**
 * Monta la vista con il server simulato. rispostaConteggi risponde alle letture dei conteggi; per il Banco le righe
 * ricevute finiscono nel riepilogo insieme ai totali che totaliDi ricava da quelle righe e dall'URL della richiesta.
 */
async function schermata(t, area, rispostaConteggi, totaliDi = () => []) {
    const nodi = new Map();
    const nodo = id => {
        if (!nodi.has(id)) nodi.set(id, new Elemento());
        return nodi.get(id);
    };
    const idForm = area === 'opt' ? 'filtro-conteggi-opt' : 'riepilogo-opt';
    const filtro = nodo(idForm);
    filtro.elements = { anno: { value: '2025' }, trimestre: { value: '1' },
        annoFine: { value: '' }, trimestreFine: { value: '' } };
    const salva = nodo('conteggi');
    salva.elements = { anno: { value: '2025' }, trimestre: { value: '2' }, misuraId: { value: '1' } };
    const dettagliSalvataggio = new Map([
        ['select[name="misuraId"]', new Elemento()],
        ['button[type="submit"]', new Elemento()],
        ['.picus-esito', new Elemento()]
    ]);
    salva.querySelector = selettore => dettagliSalvataggio.get(selettore);
    const righe = nodo('voci-conteggi');

    const globali = {
        document: { body: { dataset: { utente: 'opt-di-prova' } }, getElementById: nodo,
            createElement: tag => new Elemento(tag), activeElement: null },
        Option: Elemento
    };
    for (const [nome, valore] of Object.entries(globali)) {
        const prima = Object.getOwnPropertyDescriptor(globalThis, nome);
        Object.defineProperty(globalThis, nome, { value: valore, configurable: true });
        t.after(() => prima ? Object.defineProperty(globalThis, nome, prima) : delete globalThis[nome]);
    }
    t.mock.method(globalThis, 'fetch', async (url, opzioni) => {
        if (url.startsWith('/api/monitoraggio/categorie')) {
            return Response.json([
                { codice: 'MINORI', descrizione: 'Minori' },
                { codice: 'ANZIANI', descrizione: 'Anziani' },
                { codice: 'NUCLEI_FAMILIARI', descrizione: 'Nuclei familiari' }
            ]);
        }
        if (url === '/api/catalogo/misure' || url === '/api/catalogo/misure/tutte') {
            return Response.json([{ id: 1, nome: 'Misura sintetica' }]);
        }
        if (url.startsWith('/api/utenze/rubrica?ruolo=OPT&')) {
            return Response.json({ elementi: [], pagina: 0, dimensione: 100, totale: 0 });
        }
        if (url === '/api/auth/csrf') return Response.json({ headerName: 'X-CSRF-TOKEN', token: 'prova' });
        const indirizzo = new URL(url, 'http://picus.test');
        // Disponibilità di «Correggi invio» (#419) dopo ogni consultazione di un trimestre con righe: chiusa.
        if (indirizzo.pathname === '/api/monitoraggio/conteggi-opt/rettifica') {
            return Response.json({ finestra: { stato: 'CHIUSA', scadenza: null, aperta: false }, ammessa: false });
        }
        if (indirizzo.pathname === '/api/monitoraggio/conteggi-opt/riepilogo') {
            const risposta = await rispostaConteggi(indirizzo, opzioni);
            if (!risposta.ok) return risposta;
            const righe = await risposta.json();
            return Response.json({ righe, totali: totaliDi(righe, indirizzo) });
        }
        return rispostaConteggi(indirizzo, opzioni);
    });

    await initConteggiOpt(area);
    if (area === 'opt') {
        righe.querySelector('select[name="voce"]').value = 'MINORI';
        righe.querySelector('input[name="valore"]').value = '7';
    }
    return {
        filtro, salva, righe, aggiungi: nodo('altra-voce-opt'),
        messaggioSalvataggio: dettagliSalvataggio.get('.picus-esito'),
        lista: nodo(area === 'opt' ? 'conteggi-lista' : 'riepilogo-opt-lista'),
        totali: nodo('riepilogo-opt-totali'),
        esito: nodo(area === 'opt' ? 'conteggi-lettura-esito' : 'riepilogo-opt-esito'),
        riprova: nodo(area === 'opt' ? 'conteggi-riprova' : 'riepilogo-opt-riprova')
    };
}

function conteggio(valore) {
    return Response.json([{ optId: 'opt-di-prova', conteggio: { misuraId: 1, voce: 'MINORI', valore } }]);
}

for (const area of ['banco', 'opt']) {
    test(`${area} mostra solo l’ultima consultazione anche con risposte fuori ordine`, async t => {
        const risposte = new Map(['1', '2', '3'].map(trimestre => [trimestre, Promise.withResolvers()]));
        const ui = await schermata(t, area, url => risposte.get(url.searchParams.get('trimestre')).promise);

        const prima = ui.filtro.invia();
        ui.filtro.elements.trimestre.value = '2';
        const seconda = ui.filtro.invia();
        ui.filtro.elements.trimestre.value = '3';
        const ultima = ui.filtro.invia();

        risposte.get('3').resolve(conteggio(333));
        await ultima;
        risposte.get('1').resolve(conteggio(111));
        risposte.get('2').resolve(Response.json({}, { status: 503 }));
        await Promise.all([prima, seconda]);

        assert.match(ui.lista.textContent, /333/);
        assert.doesNotMatch(ui.lista.textContent, /111/);
        assert.equal(ui.lista.hidden, false);
        assert.equal(ui.esito.textContent, '');
        assert.equal(ui.riprova.hidden, true);
    });
}

test('un GET fallito lascia confermato il POST e il pulsante ripete solo la lettura', async t => {
    const chiamate = [];
    const ui = await schermata(t, 'opt', (url, { method }) => {
        chiamate.push({ method, trimestre: url.searchParams.get('trimestre') });
        if (method === 'POST') return new Response(null, { status: 204 });
        return chiamate.length === 2 ? Response.json({}, { status: 503 }) : conteggio(707);
    });

    await ui.salva.invia();
    assert.match(ui.messaggioSalvataggio.textContent, /salvati correttamente/);
    assert.match(ui.esito.textContent, /Riprova/);
    assert.equal(ui.riprova.hidden, false);
    assert.equal(ui.lista.hidden, true);

    await ui.riprova.eventi.click();
    await new Promise(r => setImmediate(r));
    assert.deepEqual(chiamate, [
        { method: 'POST', trimestre: null },
        { method: 'GET', trimestre: '2' },
        { method: 'GET', trimestre: '2' }
    ]);
    assert.match(ui.messaggioSalvataggio.textContent, /salvati correttamente/);
    assert.equal(ui.esito.textContent, '');
    assert.equal(ui.riprova.hidden, true);
    assert.equal(ui.lista.hidden, false);
    assert.match(ui.lista.textContent, /707/);
});

for (const area of ['banco', 'opt']) {
    test(`${area} nasconde la riprova del periodo fallito quando il filtro cambia`, async t => {
        const trimestri = [];
        const ui = await schermata(t, area, url => {
            const trimestre = url.searchParams.get('trimestre');
            trimestri.push(trimestre);
            return trimestre === '1' ? Response.json({}, { status: 503 }) : conteggio(222);
        });

        await ui.filtro.invia();
    await new Promise(r => setImmediate(r));
        assert.equal(ui.riprova.hidden, false);

        ui.filtro.elements.trimestre.value = '2';
        ui.filtro.eventi.input();
        assert.equal(ui.riprova.hidden, true);
        assert.equal(ui.esito.textContent, '');
        await ui.riprova.eventi.click();
    await new Promise(r => setImmediate(r));
        assert.deepEqual(trimestri, ['1']);

        await ui.filtro.invia();
    await new Promise(r => setImmediate(r));
        assert.deepEqual(trimestri, ['1', '2']);
        assert.equal(ui.lista.hidden, false);
        assert.match(ui.lista.textContent, /222/);
    });
}

test('una modifica al filtro invalida la lettura in corso e il salvataggio preserva il periodo in modifica', async t => {
    const lettura = Promise.withResolvers();
    const chiamate = [];
    const ui = await schermata(t, 'opt', (url, { method }) => {
        chiamate.push(method);
        return method === 'POST' ? new Response(null, { status: 204 }) : lettura.promise;
    });

    const inCorso = ui.filtro.invia();
    ui.filtro.elements.trimestre.value = '3';
    ui.filtro.eventi.input();

    lettura.resolve(conteggio(111));
    await inCorso;
    assert.equal(ui.lista.hidden, true);

    await ui.salva.invia();
    assert.deepEqual(chiamate, ['GET', 'POST']);
    assert.equal(ui.filtro.elements.trimestre.value, '3');
    assert.match(ui.messaggioSalvataggio.textContent, /salvati correttamente/);
});

test('il form OPT rimuove una voce e invia soltanto quelle rimaste', async t => {
    const invii = [];
    const ui = await schermata(t, 'opt', (_url, { method, body }) => {
        if (method === 'GET') return conteggio(707);
        invii.push(JSON.parse(body));
        return new Response(null, { status: 204 });
    });
    const [prima] = ui.righe.children;
    assert.equal(prima.querySelector('.rimuovi-voce').hidden, true);

    ui.aggiungi.eventi.click();
    const seconda = ui.righe.children[1];
    seconda.querySelector('select[name="voce"]').value = 'ANZIANI';
    seconda.querySelector('input[name="valore"]').value = '29';
    ui.aggiungi.eventi.click();
    const terza = ui.righe.children[2];
    terza.querySelector('select[name="voce"]').value = 'NUCLEI_FAMILIARI';
    terza.querySelector('input[name="valore"]').value = '0';

    const rimuoviSeconda = seconda.querySelector('.rimuovi-voce');
    assert.equal(rimuoviSeconda.type, 'button');
    assert.equal(rimuoviSeconda.hidden, false);
    rimuoviSeconda.eventi.click();
    assert.deepEqual(ui.righe.children, [prima, terza]);
    assert.equal(document.activeElement, terza.querySelector('select[name="voce"]'));

    await ui.salva.invia();
    await new Promise(r => setImmediate(r));
    assert.equal(invii.length, 1);
    assert.deepEqual(invii[0].voci, [
        { misuraId: 1, voce: 'MINORI', valore: 7 },
        { misuraId: 1, voce: 'NUCLEI_FAMILIARI', valore: 0 }
    ]);

    terza.querySelector('.rimuovi-voce').eventi.click();
    assert.deepEqual(ui.righe.children, [prima]);
    assert.equal(prima.querySelector('.rimuovi-voce').hidden, true);
});

test('i totali delle OPT arrivano dal server per misura e voce e il browser li mostra senza ricalcolarli', async t => {
    const riga = (optId, misuraId, voce, valore) => ({ optId, conteggio: { misuraId, voce, valore } });
    let dati = [
        riga('opt-1', 1, 'MINORI', '9007199254740993'), riga('opt-2', 1, 'MINORI', 2),
        riga('opt-1', 1, 'ANZIANI', 0), riga('opt-2', 2, 'MINORI', 40)
    ];
    let totali = [
        { misuraId: 1, voce: 'MINORI', valore: '9007199254740995' }, { misuraId: 1, voce: 'ANZIANI', valore: 0 },
        { misuraId: 2, voce: 'MINORI', valore: 40 }
    ];
    const misureLette = [];
    const letture = [];
    const ui = await schermata(t, 'banco', url => {
        if (url.pathname !== '/api/catalogo/misure') {
            letture.push(url.pathname + url.search);
            return Response.json(dati);
        }
        misureLette.push(url.searchParams.get('ids'));
        return Response.json([]);
    }, () => totali);
    await ui.filtro.invia();
    await new Promise(r => setImmediate(r));

    assert.equal(ui.esito.textContent, '');
    assert.deepEqual(misureLette, ['2'], 'la misura sconosciuta si legge in una sola richiesta in blocco');
    assert.deepEqual(letture, ['/api/monitoraggio/conteggi-opt/riepilogo?anno=2025&trimestre=1'],
        'righe e totali di tutte le OPT arrivano con una sola richiesta, per il periodo della consultazione');
    assert.equal(ui.totali.hidden, false);
    const gruppi = ui.totali.querySelectorAll('.totali-misura').map(gruppo =>
        gruppo.children.map(tr => tr.children.map(cella => cella.textContent)));
    assert.equal(gruppi.length, 2);
    assert.deepEqual(gruppi.flat().map(celle => celle.slice(-2)),
        [['Minori', '40'], ['Minori', '9007199254740995'], ['Anziani', '0']]);
    assert.doesNotMatch(ui.totali.textContent, /Nuclei familiari/);

    ui.filtro.eventi.input();
    assert.equal(ui.totali.hidden, true);
    dati = [];
    totali = [];
    await ui.filtro.invia();
    await new Promise(r => setImmediate(r));
    assert.match(ui.totali.textContent, /Nessun conteggio registrato/);
});

test('se il riepilogo non si legge, il Banco non vede né righe né totali parziali e può riprovare', async t => {
    const letture = [];
    const ui = await schermata(t, 'banco', url => {
        letture.push(url.pathname);
        return Response.json({ codice: 'ERRORE_INTERNO', messaggio: 'Riepilogo non disponibile.' }, { status: 500 });
    });
    await ui.filtro.invia();
    await new Promise(r => setImmediate(r));

    assert.deepEqual(letture, ['/api/monitoraggio/conteggi-opt/riepilogo']);
    assert.equal(ui.esito.textContent, 'Riepilogo non disponibile.');
    assert.equal(ui.riprova.hidden, false);
    assert.equal(ui.lista.hidden, true);
    assert.equal(ui.totali.hidden, true);
});
