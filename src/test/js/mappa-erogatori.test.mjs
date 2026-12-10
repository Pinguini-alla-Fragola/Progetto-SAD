import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import { geoArea, geoMercator, geoPath } from '../../main/resources/static/js/vendor/d3-geo.js';
import { avviaMappaErogatori, fermaMappaErogatori } from '../../main/resources/static/js/mappa-erogatori.js';
import { calcolaAdiacenzeComuni, calcolaConfini, classificaComuneSuMappa } from '../../main/resources/static/js/mappa-dati.js';
import { avviaCoordinamento } from '../../main/resources/static/js/coordinamento-richiesta.js';

const GEOJSON_REALE = JSON.parse(
    fs.readFileSync(new URL('../../main/resources/static/dati/comuni-campania-istat-2026.json', import.meta.url), 'utf8')
);

function creaNodo({ tagName = 'DIV', id = '' } = {}) {
    const nodo = {
        tagName: tagName.toUpperCase(),
        id,
        children: [],
        dataset: {},
        attributes: {},
        eventi: {},
        hidden: false,
        disabled: false,
        value: '',
        textContent: '',
        tabIndex: -1,
        parentElement: null,
        classList: {
            _set: new Set(),
            add(...nomi) { nomi.forEach(n => this._set.add(n)); },
            remove(...nomi) { nomi.forEach(n => this._set.delete(n)); },
            toggle(nome, stato) {
                if (stato === undefined) {
                    if (this._set.has(nome)) this._set.delete(nome);
                    else this._set.add(nome);
                } else if (stato) this._set.add(nome);
                else this._set.delete(nome);
            },
            contains(nome) { return this._set.has(nome); }
        },
        setAttribute(k, v) {
            this.attributes[k] = String(v);
            if (k === 'class') {
                this.className = String(v);
                this.classList._set = new Set(String(v).split(/\s+/).filter(Boolean));
            }
        },
        getAttribute(k) { return this.attributes[k] ?? null; },
        removeAttribute(k) { delete this.attributes[k]; },
        addEventListener(nome, fn, opzioni = {}) {
            this.eventi[nome] ??= [];
            this.eventi[nome].push(fn);
            opzioni?.signal?.addEventListener?.('abort', () => {
                this.eventi[nome] = (this.eventi[nome] || []).filter(f => f !== fn);
            }, { once: true });
        },
        dispatchEvent(evt) {
            for (const fn of [...(this.eventi[evt.type] || [])]) fn(evt);
        },
        add(opt) {
            this.append(opt);
        },
        append(...nodi) {
            for (const n of nodi) {
                if (typeof n === 'string') {
                    this.children.push({ tagName: '#text', textContent: n, children: [], contains: () => false });
                } else if (n && typeof n === 'object') {
                    if (n.nodeType === 11) {
                        for (const c of n.children) this.append(c);
                    } else {
                        n.parentElement = this;
                        this.children.push(n);
                    }
                }
            }
        },
        prepend(...nodi) {
            for (const n of nodi.slice().reverse()) {
                if (n && typeof n === 'object') {
                    n.parentElement = this;
                    this.children.unshift(n);
                }
            }
        },
        remove() {
            if (this.parentElement) {
                this.parentElement.children = this.parentElement.children.filter(c => c !== this);
                this.parentElement = null;
            }
        },
        replaceChildren(...nodi) {
            this.children = [];
            this.append(...nodi);
        },
        contains(target) {
            if (target === this) return true;
            return this.children.some(c => c === target || (c.contains && c.contains(target)));
        },
        focus() {
            globalThis.document.activeElement = this;
        },
        closest() { return null; },
        querySelector(sel) { return this.querySelectorAll(sel)[0] || null; },
        querySelectorAll(sel) {
            const risultati = [];
            const visita = n => {
                for (const c of n.children || []) {
                    if (combacia(c, sel)) risultati.push(c);
                    if (c.children) visita(c);
                }
            };
            visita(this);
            return risultati;
        }
    };
    Object.defineProperty(nodo, 'className', {
        get() { return Array.from(nodo.classList._set).join(' '); },
        set(val) { nodo.classList._set = new Set(String(val || '').split(/\s+/).filter(Boolean)); }
    });
    Object.defineProperty(nodo, 'options', {
        get() { return nodo.children.filter(c => c.tagName === 'OPTION'); }
    });
    return nodo;
}

function combacia(nodo, selettore) {
    if (!nodo || nodo.tagName === '#text') return false;
    return selettore.split(',').some(parte => {
        const s = parte.trim();
        if (s === 'button') return nodo.tagName === 'BUTTON';
        if (s === 'button[data-mappa-azione]') return nodo.tagName === 'BUTTON' && Boolean(nodo.dataset?.mappaAzione);
        if (s === 'input[type=checkbox]') return nodo.tagName === 'INPUT' && nodo.type === 'checkbox';
        if (s.startsWith('.')) return nodo.classList?.contains(s.slice(1));
        if (s.startsWith('[data-mappa-azione=')) {
            const attrMatch = s.match(/data-mappa-azione="([^"]+)"/);
            return attrMatch && nodo.dataset?.mappaAzione === attrMatch[1];
        }
        return false;
    });
}

function creaDomDettaglio(t, { comuneCodice = '061005', comuneIstat = '061005', comuneNome = 'Aversa', comuneTerritorio = 'Provincia di Caserta (CE)' } = {}) {
    const originali = Object.fromEntries(['document', 'fetch', 'location'].map(n => [n, Object.getOwnPropertyDescriptor(globalThis, n)]));
    const idMap = new Map();
    const reg = (id, tag = 'div', attrs = {}) => {
        const nodo = creaNodo({ tagName: tag, id });
        Object.assign(nodo, attrs);
        idMap.set(id, nodo);
        return nodo;
    };

    const pagina = reg('contenuto', 'main');
    pagina.dataset = { richiestaId: 'rich-1', stato: 'PRESA_IN_CARICO', azioni: 'INTERPELLA RIFIUTA ANNULLA', banco: 'true', misura: 'M01', opt: 'OPT' };
    reg('coordinamento-azioni', 'div');
    reg('coordinamento-esito', 'p');
    reg('rifiuta-richiesta', 'button', { disabled: false });
    reg('rifiuto-motivo', 'p');
    reg('titolo-candidati', 'h3', { hidden: true });
    reg('candidati', 'div');

    const sezioneMappa = reg('sezione-mappa-erogatori', 'section', { hidden: true });
    sezioneMappa.dataset = { comuneCodice, comuneIstat, comuneNome, comuneTerritorio };
    reg('mappa-sottotitolo', 'p');
    const controlli = reg('mappa-controlli', 'div');
    for (const [azione, testo] of [['zona', 'Zona richiesta'], ['regione', 'Tutta la Campania'], ['zoom-in', '+'], ['zoom-out', '−']]) {
        const b = creaNodo({ tagName: 'button' });
        b.dataset.mappaAzione = azione;
        b.textContent = testo;
        controlli.append(b);
    }
    reg('mappa-quadro', 'div');
    const svg = reg('mappa-campania-svg', 'svg');
    svg.setAttribute('viewBox', '0 0 960 540');
    svg.getBoundingClientRect = () => ({ left: 0, top: 0, width: 960, height: 540 });
    svg.setPointerCapture = () => {};
    const ritaglio = reg('ritaglio-comune-selezionato', 'clipPath');
    ritaglio.append(reg('mappa-percorso-ritaglio', 'path'));
    reg('mappa-strato-comuni', 'g');
    reg('mappa-strato-evidenza', 'g');
    reg('mappa-strato-strade', 'g');
    reg('mappa-strato-confine-attivo', 'g');
    reg('mappa-strato-etichette', 'g');
    reg('mappa-tooltip', 'p', { hidden: true });
    reg('mappa-stato-strade', 'p', { hidden: true });
    reg('mappa-descrizione-sr', 'p');
    reg('mappa-errore', 'p', { hidden: true });
    reg('mappa-stato-vuoto', 'p', { hidden: true });
    reg('mappa-legenda', 'ul');
    reg('elenco-territoriale-comuni', 'div');
    reg('filtro-comune-attivo', 'div', { hidden: true });

    const fakeDoc = {
        activeElement: null,
        getElementById: id => idMap.get(id) ?? null,
        createElement: tag => {
            const el = creaNodo({ tagName: tag });
            return el;
        },
        createElementNS: (_ns, tag) => creaNodo({ tagName: tag }),
        createTextNode: text => ({ tagName: '#text', textContent: text, children: [], contains: () => false })
    };
    const fakeOption = (text = '', value = '') => {
        const op = creaNodo({ tagName: 'option' });
        op.textContent = text;
        op.value = value;
        return op;
    };
    const origOption = globalThis.Option;
    globalThis.Option = function Option(text, value) { return fakeOption(text, value); };
    t.after(() => {
        if (origOption) globalThis.Option = origOption;
        else delete globalThis.Option;
    });

    Object.defineProperty(globalThis, 'document', { value: fakeDoc, configurable: true, writable: true });
    Object.defineProperty(globalThis, 'location', { value: { pathname: '/richieste/rich-1', reload() {} }, configurable: true, writable: true });
    t.after(() => {
        for (const [k, desc] of Object.entries(originali)) {
            if (desc) Object.defineProperty(globalThis, k, desc);
            else delete globalThis[k];
        }
    });

    return { pagina, idMap };
}

test('GeoJSON reale della Campania: 550 comuni con zeri iniziali, multipoligoni e area sferica positiva in d3-geo', () => {
    assert.equal(GEOJSON_REALE.features.length, 550);
    const proiezione = geoMercator().fitExtent([[12, 12], [948, 528]], GEOJSON_REALE);
    const pathGen = geoPath(proiezione);

    for (const f of GEOJSON_REALE.features) {
        assert.match(f.properties.codiceIstat, /^[0-9]{6}$/);
        assert.ok(geoArea(f) > 0 && geoArea(f) < 0.01, `area anomala per ${f.properties.codiceIstat}`);
        assert.ok(pathGen(f)?.length > 4, `path SVG vuoto per ${f.properties.codiceIstat}`);
    }
    const napoli = GEOJSON_REALE.features.find(f => f.properties.codiceIstat === '063049');
    assert.equal(napoli.properties.codiceCatalogo, 'napoli');
    assert.equal(napoli.geometry.type, 'MultiPolygon');
});

test('evidenzia comune richiesta, limitrofi, disponibilità confermata e filtra #candidati da mappa ed elenco tastiera', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    const candidati = [
        {
            erogatore: { accountId: 'e-stesso', nomeVisualizzato: 'OPT Aversa Confermata', tipo: 'OPT', comuneCodice: '061005', ambito: 'STESSO_COMUNE' },
            caricoAppuntamenti: 0
        },
        {
            erogatore: { accountId: 'e-limitrofo', nomeVisualizzato: 'Operatore Trentola', tipo: 'INTERNO_BANCO', comuneCodice: '061094', ambito: 'COMUNE_LIMITROFO' },
            caricoAppuntamenti: 1
        },
        {
            erogatore: { accountId: 'e-remoto', nomeVisualizzato: 'Centro PICUS Remoto', tipo: 'INTERNO_BANCO', comuneCodice: 'napoli', ambito: 'CENTRO_PICUS_A_DISTANZA' },
            caricoAppuntamenti: 2
        }
    ];
    const contatti = [
        { id: 'cnt-1', erogatoreId: 'e-stesso', ambito: 'STESSO_COMUNE', esito: 'DISPONIBILE' }
    ];

    globalThis.fetch = async url => {
        if (url.endsWith('/contatti')) return Response.json(contatti);
        if (url.endsWith('/candidati')) return Response.json(candidati);
        if (url.endsWith('/azioni')) return Response.json({ azioni: [] });
        if (url.endsWith('/dati/comuni-campania-istat-2026.json')) return Response.json(GEOJSON_REALE);
        if (url.includes('/dati/strade/')) return Response.json({ type: 'FeatureCollection', features: [] });
        throw new Error('URL imprevisto: ' + url);
    };

    await avviaCoordinamento(pagina);

    assert.equal(idMap.get('sezione-mappa-erogatori').hidden, false);
    assert.equal(idMap.get('mappa-stato-vuoto').hidden, true);

    const poligoniEvidenza = idMap.get('mappa-strato-evidenza').children;
    assert.equal(poligoniEvidenza.length, 2);
    const polyAversa = poligoniEvidenza.find(p => p.getAttribute('data-codice-istat') === '061005');
    const polyTrentola = poligoniEvidenza.find(p => p.getAttribute('data-codice-istat') === '061094');
    assert.ok(polyAversa.classList.contains('comune-richiesta'));
    assert.ok(polyAversa.classList.contains('comune-confermato'));
    assert.ok(polyTrentola.classList.contains('comune-limitrofo-con-candidati'));
    assert.equal(polyTrentola.classList.contains('comune-confermato'), false);

    // Cliccando su Trentola via tastiera (Invio) sul poligono SVG filtra i candidati locali.
    polyTrentola.dispatchEvent({ type: 'keydown', key: 'Enter', preventDefault() {} });
    const visibiliDopoClick = idMap.get('candidati').querySelectorAll('.picus-list-row').filter(r => !r.hidden);
    assert.equal(visibiliDopoClick.length, 1);
    // Il primo figlio è il segno dell'erogatore, il secondo il testo con il nome.
    assert.match(visibiliDopoClick[0].children[1].children[0].textContent, /Operatore Trentola/);
    assert.equal(idMap.get('filtro-comune-attivo').hidden, false);

    // Rimozione filtro dall'elenco da tastiera "Tutti i candidati" ripristina tutte le righe.
    const btnTutti = idMap.get('elenco-territoriale-comuni').children[0];
    btnTutti.dispatchEvent({ type: 'click' });
    const visibiliRipristinati = idMap.get('candidati').querySelectorAll('.picus-list-row').filter(r => !r.hidden);
    assert.equal(visibiliRipristinati.length, 3);
});

test('nessun candidato locale: mostra stato vuoto, nessun punto remoto fittizio, opzione a distanza consultabile', async t => {
    const { pagina, idMap } = creaDomDettaglio(t, {
        comuneCodice: '063061',
        comuneIstat: '063061',
        comuneNome: 'Procida',
        comuneTerritorio: 'Città metropolitana di Napoli (NA)'
    });
    const candidati = [
        {
            erogatore: { accountId: 'e-centro', nomeVisualizzato: 'Centro PICUS Napoli', tipo: 'INTERNO_BANCO', comuneCodice: 'napoli', ambito: 'CENTRO_PICUS_A_DISTANZA' },
            caricoAppuntamenti: 0
        }
    ];
    globalThis.fetch = async url => {
        if (url.endsWith('/contatti')) return Response.json([]);
        if (url.endsWith('/candidati')) return Response.json(candidati);
        if (url.endsWith('/azioni')) return Response.json({ azioni: [] });
        if (url.endsWith('/dati/comuni-campania-istat-2026.json')) return Response.json(GEOJSON_REALE);
        if (url.includes('/dati/strade/')) return Response.json({ type: 'FeatureCollection', features: [] });
        throw new Error('URL imprevisto: ' + url);
    };

    await avviaCoordinamento(pagina);

    assert.equal(idMap.get('mappa-stato-vuoto').hidden, false);
    assert.match(idMap.get('mappa-stato-vuoto').textContent, /Centro PICUS a distanza/);
    const evidenza = idMap.get('mappa-strato-evidenza').children;
    assert.equal(evidenza.length, 1, 'solo Procida evidenziata sulla mappa, nessun marker o comune per il remoto');
    assert.equal(evidenza[0].getAttribute('data-codice-istat'), '063061');
    assert.equal(idMap.get('candidati').querySelectorAll('.picus-list-row').length, 1);
});

test('fallimento caricamento cartografia: avviso fallback e azioni coordinamento intatte', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    const candidati = [
        {
            erogatore: { accountId: 'e-1', nomeVisualizzato: 'Operatore Test', tipo: 'INTERNO_BANCO', comuneCodice: '061005', ambito: 'STESSO_COMUNE' },
            caricoAppuntamenti: 0
        }
    ];
    globalThis.fetch = async url => {
        if (url.endsWith('/contatti')) return Response.json([]);
        if (url.endsWith('/candidati')) return Response.json(candidati);
        if (url.endsWith('/azioni')) return Response.json({ azioni: [] });
        if (url.endsWith('/dati/comuni-campania-istat-2026.json')) return new Response(null, { status: 500 });
        throw new Error('URL imprevisto: ' + url);
    };

    await avviaCoordinamento(pagina);

    assert.equal(idMap.get('mappa-errore').hidden, false);
    assert.equal(idMap.get('mappa-quadro').hidden, true);
    assert.equal(idMap.get('mappa-controlli').hidden, true);
    const righe = idMap.get('candidati').querySelectorAll('.picus-list-row');
    assert.equal(righe.length, 1);
    assert.equal(idMap.get('elenco-territoriale-comuni').children.length, 2);
});

test('classificaComuneSuMappa distingue compatibilità territoriale da disponibilità confermata', () => {
    const soloCompatibile = classificaComuneSuMappa({
        isRichiesta: false, locali: [{}], confermati: 0, inAttesa: 0, daVerificare: 1, nonDisponibili: 0
    });
    const confermato = classificaComuneSuMappa({
        isRichiesta: false, locali: [{}], confermati: 1, inAttesa: 0, daVerificare: 0, nonDisponibili: 0
    });
    assert.equal(soloCompatibile.haConfermato, false);
    assert.equal(confermato.haConfermato, true);
    assert.notEqual(soloCompatibile.classeCss, confermato.classeCss);
});

function parseViewBox(svg) {
    const [x, y, width, height] = svg.getAttribute('viewBox').split(/\s+/).map(Number);
    return { x, y, width, height };
}

test('pan col puntatore: sposta la vista, sopprime il click residuo e mantiene attivo il click pulito', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    const candidati = [
        { erogatore: { accountId: 'e-1', nomeVisualizzato: 'Operatore Aversa', tipo: 'INTERNO_BANCO', comuneCodice: '061005', ambito: 'STESSO_COMUNE' }, caricoAppuntamenti: 0 },
        { erogatore: { accountId: 'e-2', nomeVisualizzato: 'OPT Trentola', tipo: 'OPT', comuneCodice: '061094', ambito: 'COMUNE_LIMITROFO' }, caricoAppuntamenti: 0 }
    ];
    globalThis.fetch = async url => {
        if (url.endsWith('/contatti')) return Response.json([]);
        if (url.endsWith('/candidati')) return Response.json(candidati);
        if (url.endsWith('/azioni')) return Response.json({ azioni: [] });
        if (url.endsWith('/dati/comuni-campania-istat-2026.json')) return Response.json(GEOJSON_REALE);
        if (url.includes('/dati/strade/')) return Response.json({ type: 'FeatureCollection', features: [] });
        throw new Error('URL imprevisto: ' + url);
    };

    await avviaCoordinamento(pagina);
    const svg = idMap.get('mappa-campania-svg');
    const polyTrentola = idMap.get('mappa-strato-evidenza').children.find(p => p.getAttribute('data-codice-istat') === '061094');
    const vbInizio = parseViewBox(svg);

    svg.dispatchEvent({ type: 'pointerdown', pointerId: 1, pointerType: 'mouse', button: 0, clientX: 400, clientY: 300 });
    svg.dispatchEvent({ type: 'pointermove', pointerId: 1, pointerType: 'mouse', clientX: 460, clientY: 340 });
    assert.ok(svg.classList.contains('mappa-trascinamento'));
    svg.dispatchEvent({ type: 'pointerup', pointerId: 1, pointerType: 'mouse', clientX: 460, clientY: 340 });
    assert.equal(svg.classList.contains('mappa-trascinamento'), false);

    const vbDopoPan = parseViewBox(svg);
    assert.ok(vbDopoPan.x < vbInizio.x || vbDopoPan.y < vbInizio.y, 'il trascinamento verso destra/basso trasla il viewBox');

    // Click residuo dopo il drag non seleziona il comune.
    polyTrentola.dispatchEvent({ type: 'click' });
    assert.equal(idMap.get('filtro-comune-attivo').hidden, true);

    // Click pulito seleziona regolarmente il comune.
    svg.dispatchEvent({ type: 'pointerdown', pointerId: 2, pointerType: 'mouse', button: 0, clientX: 460, clientY: 340 });
    svg.dispatchEvent({ type: 'pointerup', pointerId: 2, pointerType: 'mouse', clientX: 460, clientY: 340 });
    polyTrentola.dispatchEvent({ type: 'click' });
    assert.equal(idMap.get('filtro-comune-attivo').hidden, false);
});

test('dito sulla mappa: un piccolo tremolio resta un tocco, uno spostamento sposta la vista senza selezionare', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    const candidati = [
        { erogatore: { accountId: 'e-2', nomeVisualizzato: 'OPT Trentola', tipo: 'OPT', comuneCodice: '061094', ambito: 'COMUNE_LIMITROFO' }, caricoAppuntamenti: 0 }
    ];
    globalThis.fetch = async url => {
        if (url.endsWith('/contatti')) return Response.json([]);
        if (url.endsWith('/candidati')) return Response.json(candidati);
        if (url.endsWith('/azioni')) return Response.json({ azioni: [] });
        if (url.endsWith('/dati/comuni-campania-istat-2026.json')) return Response.json(GEOJSON_REALE);
        if (url.includes('/dati/strade/')) return Response.json({ type: 'FeatureCollection', features: [] });
        throw new Error('URL imprevisto: ' + url);
    };

    await avviaCoordinamento(pagina);
    const svg = idMap.get('mappa-campania-svg');
    const tooltip = idMap.get('mappa-tooltip');
    const polyTrentola = idMap.get('mappa-strato-evidenza').children.find(p => p.getAttribute('data-codice-istat') === '061094');

    // Il dito che entra nella zona non apre il suggerimento pensato per il mouse.
    polyTrentola.dispatchEvent({ type: 'pointerenter', pointerType: 'touch' });
    assert.equal(tooltip.hidden, true);

    // Trascinare il dito partendo dal comune sposta la vista e non lo seleziona.
    const vbInizio = parseViewBox(svg);
    svg.dispatchEvent({ type: 'pointerdown', pointerId: 5, pointerType: 'touch', clientX: 400, clientY: 300 });
    svg.dispatchEvent({ type: 'pointermove', pointerId: 5, pointerType: 'touch', clientX: 440, clientY: 320 });
    svg.dispatchEvent({ type: 'pointerup', pointerId: 5, pointerType: 'touch', clientX: 440, clientY: 320 });
    assert.ok(parseViewBox(svg).x < vbInizio.x, 'lo spostamento del dito trasla la vista');
    polyTrentola.dispatchEvent({ type: 'click' });
    assert.equal(idMap.get('filtro-comune-attivo').hidden, true);

    // Un tremolio di pochi pixel non sposta la mappa e il tocco seleziona il comune.
    const vbPrimaDelTocco = parseViewBox(svg);
    svg.dispatchEvent({ type: 'pointerdown', pointerId: 6, pointerType: 'touch', clientX: 440, clientY: 320 });
    svg.dispatchEvent({ type: 'pointermove', pointerId: 6, pointerType: 'touch', clientX: 446, clientY: 324 });
    svg.dispatchEvent({ type: 'pointerup', pointerId: 6, pointerType: 'touch', clientX: 446, clientY: 324 });
    assert.deepEqual(parseViewBox(svg), vbPrimaDelTocco);
    polyTrentola.dispatchEvent({ type: 'click' });
    assert.equal(idMap.get('filtro-comune-attivo').hidden, false);
});

test('rotellina del mouse: zoom in/out centrato sotto il puntatore', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    globalThis.fetch = async url => {
        if (url.endsWith('/contatti')) return Response.json([]);
        if (url.endsWith('/candidati')) return Response.json([]);
        if (url.endsWith('/azioni')) return Response.json({ azioni: [] });
        if (url.endsWith('/dati/comuni-campania-istat-2026.json')) return Response.json(GEOJSON_REALE);
        throw new Error('URL imprevisto: ' + url);
    };

    await avviaCoordinamento(pagina);
    const svg = idMap.get('mappa-campania-svg');
    idMap.get('mappa-controlli').querySelector('[data-mappa-azione="regione"]').dispatchEvent({ type: 'click' });
    const vbPieno = parseViewBox(svg);
    assert.equal(vbPieno.width, 960);

    let prevented = false;
    const cursorX = 640;
    const cursorY = 360;
    const ancoraPrimaX = vbPieno.x + (cursorX / 960) * vbPieno.width;
    const ancoraPrimaY = vbPieno.y + (cursorY / 540) * vbPieno.height;

    svg.dispatchEvent({
        type: 'wheel',
        deltaY: -120,
        deltaMode: 0,
        clientX: cursorX,
        clientY: cursorY,
        preventDefault() { prevented = true; }
    });
    assert.equal(prevented, true);
    const vbZoomIn = parseViewBox(svg);
    assert.ok(vbZoomIn.width < vbPieno.width);
    const ancoraDopoX = vbZoomIn.x + (cursorX / 960) * vbZoomIn.width;
    const ancoraDopoY = vbZoomIn.y + (cursorY / 540) * vbZoomIn.height;
    assert.ok(Math.abs(ancoraDopoX - ancoraPrimaX) < 0.5);
    assert.ok(Math.abs(ancoraDopoY - ancoraPrimaY) < 0.5);

    svg.dispatchEvent({
        type: 'wheel',
        deltaY: 200,
        deltaMode: 0,
        clientX: cursorX,
        clientY: cursorY,
        preventDefault() {}
    });
    const vbZoomOut = parseViewBox(svg);
    assert.ok(vbZoomOut.width > vbZoomIn.width);
});

test('gesto touch a due dita (pinch) e rilascio a un dito: ingrandisce e sposta senza salti', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    globalThis.fetch = async url => {
        if (url.endsWith('/contatti')) return Response.json([]);
        if (url.endsWith('/candidati')) return Response.json([]);
        if (url.endsWith('/azioni')) return Response.json({ azioni: [] });
        if (url.endsWith('/dati/comuni-campania-istat-2026.json')) return Response.json(GEOJSON_REALE);
        throw new Error('URL imprevisto: ' + url);
    };

    await avviaCoordinamento(pagina);
    const svg = idMap.get('mappa-campania-svg');
    idMap.get('mappa-controlli').querySelector('[data-mappa-azione="regione"]').dispatchEvent({ type: 'click' });
    const vbPrima = parseViewBox(svg);
    assert.equal(vbPrima.width, 960);

    svg.dispatchEvent({ type: 'pointerdown', pointerId: 10, pointerType: 'touch', clientX: 430, clientY: 270 });
    svg.dispatchEvent({ type: 'pointerdown', pointerId: 11, pointerType: 'touch', clientX: 530, clientY: 270 });
    svg.dispatchEvent({ type: 'pointermove', pointerId: 10, pointerType: 'touch', clientX: 380, clientY: 270 });
    svg.dispatchEvent({ type: 'pointermove', pointerId: 11, pointerType: 'touch', clientX: 580, clientY: 270 });

    const vbPinch = parseViewBox(svg);
    assert.ok(vbPinch.width < vbPrima.width * 0.6, 'allargare due dita raddoppia circa lo zoom');

    // Sollevare un dito e muovere il superstite prosegue con il pan dal viewBox corrente senza salti.
    svg.dispatchEvent({ type: 'pointerup', pointerId: 11, pointerType: 'touch', clientX: 580, clientY: 270 });
    svg.dispatchEvent({ type: 'pointermove', pointerId: 10, pointerType: 'touch', clientX: 420, clientY: 270 });
    const vbPanResiduo = parseViewBox(svg);
    assert.equal(vbPanResiduo.width, vbPinch.width);
    assert.ok(vbPanResiduo.x < vbPinch.x);
    svg.dispatchEvent({ type: 'pointerup', pointerId: 10, pointerType: 'touch', clientX: 420, clientY: 270 });
});

function leggiStradeReali(codiceIstat) {
    const percorso = new URL(`../../main/resources/static/dati/strade/${codiceIstat}.json`, import.meta.url);
    return JSON.parse(fs.readFileSync(percorso, 'utf8'));
}

test('estratti stradali reali presenti e non vuoti su comuni urbani, multipoligono e piccoli/insulari', () => {
    for (const codice of ['063049', '061005', '063014', '063061', '065011']) {
        const fc = leggiStradeReali(codice);
        assert.equal(fc.type, 'FeatureCollection');
        assert.equal(fc.metadata.codiceIstat, codice);
        assert.ok(fc.features.length > 0, `attese strade per ${codice}`);
        for (const f of fc.features) {
            assert.ok(['p', 'u', 'l'].includes(f.properties.c));
        }
    }
});

test('calcolaAdiacenzeComuni riproduce le 1.508 adiacenze ISTAT escludendo isole e contatti puntiformi', () => {
    const adiacenze = calcolaAdiacenzeComuni(GEOJSON_REALE);
    let coppie = 0;
    for (const vicini of adiacenze.values()) coppie += vicini.length;
    assert.equal(coppie / 2, 1508);
    assert.deepEqual(adiacenze.get('063061'), []); // Procida: isola monocomune
    assert.deepEqual(adiacenze.get('063014'), ['063004']); // Capri <-> Anacapri
    assert.ok(!adiacenze.get('063058').includes('063074')); // Pompei / Sant'Antonio Abate solo vertice puntiforme
    const viciniNapoli = adiacenze.get('napoli');
    assert.equal(viciniNapoli.length, 14);
    assert.ok(viciniNapoli.includes('pozzuoli'));
    assert.ok(viciniNapoli.includes('portici'));
});

test('selezione comune mostra confine, carica strade proprie e adiacenti con riuso cache e ripulisce su Tutta la Campania', async t => {
    const { pagina, idMap } = creaDomDettaglio(t, {
        comuneCodice: 'napoli',
        comuneIstat: '063049',
        comuneNome: 'Napoli',
        comuneTerritorio: 'Città metropolitana di Napoli (NA)'
    });
    const candidati = [
        { erogatore: { accountId: 'e-na', nomeVisualizzato: 'Operatore Napoli', tipo: 'INTERNO_BANCO', comuneCodice: 'napoli', ambito: 'STESSO_COMUNE' }, caricoAppuntamenti: 0 },
        { erogatore: { accountId: 'e-pz', nomeVisualizzato: 'OPT Pozzuoli', tipo: 'OPT', comuneCodice: 'pozzuoli', ambito: 'COMUNE_LIMITROFO' }, caricoAppuntamenti: 0 }
    ];
    const codiciRichiesti = [];
    globalThis.fetch = async url => {
        if (url.endsWith('/contatti')) return Response.json([]);
        if (url.endsWith('/candidati')) return Response.json(candidati);
        if (url.endsWith('/azioni')) return Response.json({ azioni: [] });
        if (url.endsWith('/dati/comuni-campania-istat-2026.json')) return Response.json(GEOJSON_REALE);
        const match = url.match(/\/dati\/strade\/(\d{6})\.json$/);
        if (match) {
            codiciRichiesti.push(match[1]);
            return Response.json(leggiStradeReali(match[1]));
        }
        throw new Error('URL imprevisto: ' + url);
    };

    await avviaCoordinamento(pagina);
    const svg = idMap.get('mappa-campania-svg');
    const btnNapoli = idMap.get('elenco-territoriale-comuni').children[1];
    btnNapoli.dispatchEvent({ type: 'click' });
    await new Promise(r => setTimeout(r, 0));

    // Napoli (063049) + 14 comuni adiacenti (inclusi Pozzuoli 063060 e Portici 063059)
    assert.equal(codiciRichiesti.length, 15);
    assert.equal(new Set(codiciRichiesti).size, 15);
    assert.ok(codiciRichiesti.includes('063049'));
    assert.ok(codiciRichiesti.includes('063060'));
    assert.ok(codiciRichiesti.includes('063059'));

    assert.ok(svg.classList.contains('mappa-con-selezione'));
    assert.ok(idMap.get('mappa-percorso-ritaglio').getAttribute('d')?.length > 10);
    assert.equal(idMap.get('ritaglio-comune-selezionato').children.length, 15);
    assert.equal(idMap.get('mappa-strato-confine-attivo').children.length, 1);
    assert.equal(idMap.get('mappa-stato-strade').hidden, true);

    const stratoStrade = idMap.get('mappa-strato-strade');
    assert.equal(stratoStrade.getAttribute('data-comune-istat'), '063049');
    assert.equal(stratoStrade.getAttribute('data-comuni-strade-istat').split(',').length, 15);
    const pathP = stratoStrade.children.find(p => p.getAttribute('data-classe-strada') === 'p');
    const pathU = stratoStrade.children.find(p => p.getAttribute('data-classe-strada') === 'u');
    const pathL = stratoStrade.children.find(p => p.getAttribute('data-classe-strada') === 'l');
    const pathPBordo = stratoStrade.children.find(p => p.getAttribute('data-classe-strada') === 'p-bordo');

    // Vista comunale iniziale di Napoli (z ≈ 11.6): solo arterie principali tenui, urbane/locali/etichette nascoste.
    assert.equal(pathP.hidden, false);
    assert.equal(pathP.getAttribute('display'), null);
    assert.ok(Number(pathP.getAttribute('stroke-opacity')) <= 0.35);
    assert.equal(pathPBordo.hidden, true);
    assert.equal(pathPBordo.getAttribute('display'), 'none');
    assert.equal(pathPBordo.getAttribute('hidden'), '');
    assert.equal(pathU.hidden, true);
    assert.equal(pathU.getAttribute('display'), 'none');
    assert.equal(pathU.getAttribute('hidden'), '');
    assert.equal(pathL.hidden, true);
    assert.equal(pathL.getAttribute('display'), 'none');
    assert.equal(pathL.getAttribute('hidden'), '');
    assert.equal(idMap.get('mappa-strato-etichette').children.length, 0);

    // Zoom intermedio (2 scatti +): emergono le urbane e le prime etichette principali, locali ancora nascoste.
    const zoomInBtn = idMap.get('mappa-controlli').querySelector('[data-mappa-azione="zoom-in"]');
    for (let i = 0; i < 2; i++) zoomInBtn.dispatchEvent({ type: 'click' });
    assert.equal(pathU.hidden, false);
    assert.equal(pathU.getAttribute('display'), null);
    assert.equal(pathL.hidden, true);
    assert.equal(pathL.getAttribute('display'), 'none');
    assert.ok(idMap.get('mappa-strato-etichette').children.length > 0);

    // Zoom ravvicinato (+3 scatti): emergono anche le vie locali e il tetto etichette è rispettato.
    for (let i = 0; i < 3; i++) zoomInBtn.dispatchEvent({ type: 'click' });
    assert.equal(pathL.hidden, false);
    assert.equal(pathL.getAttribute('display'), null);
    const etichette = idMap.get('mappa-strato-etichette').children;
    assert.ok(etichette.length > 0 && etichette.length <= 22);

    // Click su Pozzuoli (063060) riusa cache per 063060, 063049 e 063063 e scarica solo i nuovi limitrofi (063006, 063034).
    codiciRichiesti.length = 0;
    const btnPozzuoli = idMap.get('elenco-territoriale-comuni').children[2];
    btnPozzuoli.dispatchEvent({ type: 'click' });
    await new Promise(r => setTimeout(r, 0));
    assert.deepEqual([...codiciRichiesti].sort(), ['063006', '063034']);
    assert.equal(stratoStrade.getAttribute('data-comune-istat'), '063060');
    assert.equal(idMap.get('ritaglio-comune-selezionato').children.length, 5);

    // Tornando a Tutta la Campania il dettaglio stradale scompare.
    idMap.get('mappa-controlli').querySelector('[data-mappa-azione="regione"]').dispatchEvent({ type: 'click' });
    assert.equal(svg.classList.contains('mappa-con-selezione'), false);
    assert.equal(stratoStrade.children.length, 0);
    assert.equal(stratoStrade.getAttribute('data-comune-istat'), null);
    assert.equal(stratoStrade.getAttribute('data-comuni-strade-istat'), null);
    assert.equal(idMap.get('mappa-strato-etichette').children.length, 0);
    assert.equal(idMap.get('mappa-strato-confine-attivo').children.length, 0);
    assert.equal(idMap.get('ritaglio-comune-selezionato').children.length, 1);
    assert.equal(idMap.get('mappa-percorso-ritaglio').getAttribute('d'), '');
    assert.equal(idMap.get('mappa-stato-strade').hidden, true);
});

test('cambio rapido tra comuni ignora una risposta stradale tardiva fuori ordine', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    const candidati = [
        { erogatore: { accountId: 'e-1', nomeVisualizzato: 'Operatore Aversa', tipo: 'INTERNO_BANCO', comuneCodice: '061005', ambito: 'STESSO_COMUNE' }, caricoAppuntamenti: 0 },
        { erogatore: { accountId: 'e-2', nomeVisualizzato: 'OPT Salerno', tipo: 'OPT', comuneCodice: '065116', ambito: 'COMUNE_LIMITROFO' }, caricoAppuntamenti: 0 }
    ];
    let risolviAversaLenta;
    const attesaAversa = new Promise(resolve => { risolviAversaLenta = resolve; });

    globalThis.fetch = async url => {
        if (url.endsWith('/contatti')) return Response.json([]);
        if (url.endsWith('/candidati')) return Response.json(candidati);
        if (url.endsWith('/azioni')) return Response.json({ azioni: [] });
        if (url.endsWith('/dati/comuni-campania-istat-2026.json')) return Response.json(GEOJSON_REALE);
        if (url.endsWith('/dati/strade/061005.json')) return attesaAversa;
        const match = url.match(/\/dati\/strade\/(\d{6})\.json$/);
        if (match) {
            if (match[1] === '065116') {
                return Response.json({
                    type: 'FeatureCollection',
                    features: [
                        { type: 'Feature', properties: { c: 'p', n: 'Corso Salerno Corrente' }, geometry: { type: 'LineString', coordinates: [[14.76, 40.68], [14.77, 40.685]] } }
                    ]
                });
            }
            return Response.json({ type: 'FeatureCollection', features: [] });
        }
        throw new Error('URL imprevisto: ' + url);
    };

    await avviaCoordinamento(pagina);
    const polyAversa = idMap.get('mappa-strato-evidenza').children.find(p => p.getAttribute('data-codice-istat') === '061005');
    const polySalerno = idMap.get('mappa-strato-evidenza').children.find(p => p.getAttribute('data-codice-istat') === '065116');

    polyAversa.dispatchEvent({ type: 'click' });
    assert.equal(idMap.get('mappa-stato-strade').hidden, false);
    assert.match(idMap.get('mappa-stato-strade').textContent, /Caricamento rete stradale di Aversa/);

    polySalerno.dispatchEvent({ type: 'click' });
    await new Promise(r => setTimeout(r, 0));

    // Risolve la risposta tardiva di Aversa: non deve sovrascrivere Salerno né entrare nello strato attivo.
    risolviAversaLenta(Response.json({
        type: 'FeatureCollection',
        features: [
            { type: 'Feature', properties: { c: 'u', n: 'Via Aversa Tardiva 1' }, geometry: { type: 'LineString', coordinates: [[14.20, 40.97], [14.21, 40.975]] } }
        ]
    }));
    await new Promise(r => setTimeout(r, 0));

    assert.equal(idMap.get('mappa-strato-strade').children.length, 2);
    assert.equal(idMap.get('mappa-strato-strade').getAttribute('data-comune-istat'), '065116');
    assert.equal(idMap.get('mappa-stato-strade').hidden, true);
    assert.match(idMap.get('filtro-comune-attivo').children[0].textContent, /Salerno/);
    assert.equal(idMap.get('filtro-comune-attivo').hidden, false);
});

test('errore caricamento dati stradali lascia intatti confine comunale, filtro ed elenco candidati e tollera fallimento adiacente', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    const candidati = [
        { erogatore: { accountId: 'e-1', nomeVisualizzato: 'Operatore Aversa', tipo: 'INTERNO_BANCO', comuneCodice: '061005', ambito: 'STESSO_COMUNE' }, caricoAppuntamenti: 0 },
        { erogatore: { accountId: 'e-2', nomeVisualizzato: 'OPT Trentola', tipo: 'OPT', comuneCodice: '061094', ambito: 'COMUNE_LIMITROFO' }, caricoAppuntamenti: 0 }
    ];
    let modo = 'fallisci_tutto';
    globalThis.fetch = async url => {
        if (url.endsWith('/contatti')) return Response.json([]);
        if (url.endsWith('/candidati')) return Response.json(candidati);
        if (url.endsWith('/azioni')) return Response.json({ azioni: [] });
        if (url.endsWith('/dati/comuni-campania-istat-2026.json')) return Response.json(GEOJSON_REALE);
        if (url.includes('/dati/strade/')) {
            if (modo === 'fallisci_tutto') return new Response(null, { status: 404 });
            if (url.endsWith('/dati/strade/061094.json')) {
                return Response.json({
                    type: 'FeatureCollection',
                    features: [
                        { type: 'Feature', properties: { c: 'p', n: 'Via Trentola' }, geometry: { type: 'LineString', coordinates: [[14.17, 40.97], [14.18, 40.98]] } }
                    ]
                });
            }
            return new Response(null, { status: 404 });
        }
        throw new Error('URL imprevisto: ' + url);
    };

    await avviaCoordinamento(pagina);
    const polyTrentola = idMap.get('mappa-strato-evidenza').children.find(p => p.getAttribute('data-codice-istat') === '061094');
    polyTrentola.dispatchEvent({ type: 'click' });
    await new Promise(r => setTimeout(r, 0));

    assert.equal(idMap.get('mappa-strato-strade').children.length, 0);
    assert.equal(idMap.get('mappa-strato-confine-attivo').children.length, 1);
    assert.equal(idMap.get('mappa-stato-strade').hidden, false);
    assert.ok(idMap.get('mappa-stato-strade').classList.contains('mappa-stato-strade-errore'));
    const visibili = idMap.get('candidati').querySelectorAll('.picus-list-row').filter(r => !r.hidden);
    assert.equal(visibili.length, 1);
    assert.equal(idMap.get('filtro-comune-attivo').hidden, false);

    // Riseleziona con principale OK e tutti gli adiacenti in 404: il comune cliccato renderizza regolarmente senza errore.
    modo = 'solo_principale_ok';
    polyTrentola.dispatchEvent({ type: 'click' }); // deseleziona
    polyTrentola.dispatchEvent({ type: 'click' }); // seleziona
    await new Promise(r => setTimeout(r, 0));
    assert.equal(idMap.get('mappa-strato-strade').children.length, 2);
    assert.equal(idMap.get('mappa-strato-strade').getAttribute('data-comune-istat'), '061094');
    assert.equal(idMap.get('mappa-stato-strade').hidden, true);
});

test('confini: la costa appartiene a un solo comune, i confini provinciali a comuni di province diverse', () => {
    const quadrato = (x, siglaProvincia) => ({
        properties: { siglaProvincia },
        geometry: { type: 'Polygon', coordinates: [[[x, 0], [x + 1, 0], [x + 1, 1], [x, 1], [x, 0]]] }
    });
    const { esterni, province } = calcolaConfini({ features: [quadrato(0, 'NA'), quadrato(1, 'NA'), quadrato(2, 'CE')] });
    assert.equal(esterni.coordinates.length, 8);
    assert.deepEqual(province.coordinates, [[[2, 0], [2, 1]]]);
});

test('strade della vista: si caricano con lo zoom, quattro per volta, e restano disegnate quando la mappa si muove', async t => {
    const { pagina, idMap } = creaDomDettaglio(t);
    const strato = creaNodo({ tagName: 'g', id: 'mappa-strato-strade-vista' });
    idMap.set('mappa-strato-strade-vista', strato);
    const strade = [];
    let contemporanee = 0;
    let massimoContemporanee = 0;
    globalThis.fetch = async url => {
        if (url.endsWith('/dati/comuni-campania-istat-2026.json')) return Response.json(GEOJSON_REALE);
        if (!url.includes('/dati/strade/')) return Response.json([]);
        strade.push(url);
        massimoContemporanee = Math.max(massimoContemporanee, ++contemporanee);
        await new Promise(resolve => setTimeout(resolve, 1));
        contemporanee--;
        return Response.json({
            type: 'FeatureCollection',
            features: [{ type: 'Feature', properties: { c: 'p', n: 'Via di prova' }, geometry: { type: 'LineString', coordinates: [[14.2, 40.9], [14.21, 40.91]] } }]
        });
    };
    const pausa = ms => new Promise(resolve => setTimeout(resolve, ms));
    const svg = idMap.get('mappa-campania-svg');
    const zoom = (deltaY, volte) => {
        for (let i = 0; i < volte; i++) {
            svg.dispatchEvent({ type: 'wheel', deltaY, deltaMode: 0, clientX: 480, clientY: 270, preventDefault() {} });
        }
    };

    await avviaCoordinamento(pagina);
    t.after(() => fermaMappaErogatori(idMap.get('sezione-mappa-erogatori')));
    idMap.get('mappa-controlli').children[1].dispatchEvent({ type: 'click' });
    await pausa(260);
    assert.equal(strade.length, 0, 'a tutta regione non si scarica nessuna strada');

    zoom(-240, 5);
    await pausa(1200);
    assert.ok(strade.length > 0 && strade.length <= 80);
    assert.equal(new Set(strade).size, strade.length);
    assert.ok(massimoContemporanee <= 4);
    const principali = strato.children.at(-1);
    const disegnati = [...principali.children];
    assert.equal(disegnati.length, strade.length);

    // Uno spostamento può aggiungere strade, ma non toglie né ricrea quelle già disegnate.
    svg.dispatchEvent({ type: 'pointerdown', pointerId: 1, pointerType: 'mouse', button: 0, clientX: 480, clientY: 270 });
    svg.dispatchEvent({ type: 'pointermove', pointerId: 1, pointerType: 'mouse', clientX: 300, clientY: 200 });
    assert.equal(principali.hidden, false);
    svg.dispatchEvent({ type: 'pointerup', pointerId: 1, pointerType: 'mouse', clientX: 300, clientY: 200 });
    await pausa(900);
    assert.ok(disegnati.every(nodo => principali.children.includes(nodo)));
    assert.equal(new Set(strade).size, strade.length, 'nessun comune si scarica due volte');

    // Allontanandosi le strade si nascondono, ma sono pronte quando ci si riavvicina.
    zoom(240, 5);
    assert.equal(principali.hidden, true);
    assert.ok(disegnati.every(nodo => principali.children.includes(nodo)));
    zoom(-240, 5);
    assert.equal(principali.hidden, false);
});
