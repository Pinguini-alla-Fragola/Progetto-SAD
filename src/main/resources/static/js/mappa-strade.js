import { elSvg } from './dom.js';
import { calcolaZoomMappa, estraiSegmentoEtichetta, interpolaLineare, metricaViewportSvg } from './mappa-vista.js';
import { registraErrore, ripiega } from './registro-errori.js';

export const URL_BASE_STRADE_COMUNE = '/dati/strade';
/**
 * Da questo ingrandimento si caricano le strade dei comuni inquadrati e di una fascia intorno, così sono già pronte
 * quando la mappa si sposta. Restano disegnate finché non si supera il limite: si tolgono prima le più lontane.
 */
export const ZOOM_STRADE_VISTA = 11.2;
const FASCIA_VISTA = 0.5;
const MASSIMO_COMUNI_VISTA = 80;
const MASSIMO_COMUNI_DISEGNATI = 140;
const CARICAMENTI_PARALLELI = 4;
const INTERVALLO_VISTA_MS = 120;
/** Più dei comuni disegnati: tornando su una zona appena lasciata le strade non si riscaricano. */
const MASSIMO_COMUNI_IN_MEMORIA = 200;
const INTESTAZIONI_JSON = Object.freeze({ Accept: 'application/json' });

const urlStradeComune = istat => `${URL_BASE_STRADE_COMUNE}/${encodeURIComponent(istat)}.json`;
const stradeValide = fc => fc?.type === 'FeatureCollection' && Array.isArray(fc.features);

/** Strade già scaricate per comune; oltre il limite si dimenticano quelle usate meno di recente. */
export class CacheStrade {
    #voci = new Map();

    constructor(massimo = MASSIMO_COMUNI_IN_MEMORIA) {
        this.massimo = massimo;
    }

    has(istat) {
        return this.#voci.has(istat);
    }

    get(istat) {
        const fc = this.#voci.get(istat);
        if (fc) this.set(istat, fc);
        return fc;
    }

    set(istat, fc) {
        this.#voci.delete(istat);
        this.#voci.set(istat, fc);
        for (const vecchio of this.#voci.keys()) {
            if (this.#voci.size <= this.massimo) break;
            this.#voci.delete(vecchio);
        }
        return this;
    }
}

function impostaLivelloStrada(nodo, visibile, larghezza, opacita) {
    if (!nodo) return;
    nodo.hidden = !visibile;
    if (visibile) {
        nodo.removeAttribute?.('hidden');
        nodo.removeAttribute?.('display');
        nodo.setAttribute('stroke-width', larghezza.toFixed(2));
        nodo.setAttribute('stroke-opacity', opacita.toFixed(2));
    } else {
        nodo.setAttribute('hidden', '');
        nodo.setAttribute('display', 'none');
        nodo.setAttribute('stroke-opacity', '0');
    }
}

/** Spessore e opacità di ogni classe di strada seguono lo zoom; sotto le rispettive soglie la classe sparisce. */
export function aggiornaLivelliStradePerZoom(z, livelli, visibili) {
    if (!livelli) return;
    const nascondiTutto = !visibili || z < 10.0;
    impostaLivelloStrada(livelli.p, !nascondiTutto && Boolean(livelli.p),
        interpolaLineare(z, 10.0, 15.5, 0.65, 1.75), interpolaLineare(z, 10.0, 15.0, 0.12, 0.55));
    impostaLivelloStrada(livelli.pBordo, !nascondiTutto && z >= 12.6 && Boolean(livelli.pBordo),
        interpolaLineare(z, 12.6, 15.5, 1.8, 3.2), interpolaLineare(z, 12.6, 14.0, 0.18, 0.52));
    impostaLivelloStrada(livelli.u, !nascondiTutto && z >= 12.2 && Boolean(livelli.u),
        interpolaLineare(z, 12.2, 16.0, 0.45, 1.25), interpolaLineare(z, 12.2, 14.2, 0.08, 0.36));
    impostaLivelloStrada(livelli.l, !nascondiTutto && z >= 13.5 && Boolean(livelli.l),
        interpolaLineare(z, 13.5, 16.5, 0.42, 0.95), interpolaLineare(z, 13.5, 15.2, 0.06, 0.32));
}

/**
 * Tracciati per classe e candidati per i nomi delle strade di un comune. Per ogni strada con un nome si tiene il
 * tratto più lungo, su cui il nome ha più spazio.
 *
 * @returns {{ percorsi: {l: string[], u: string[], p: string[]}, etichette: object[] }}
 */
function tracciaStrade(features, generatore, proiezione, principale = false) {
    const percorsi = { l: [], u: [], p: [] };
    const etichette = [];
    for (const feature of features) {
        const d = generatore(feature);
        if (!d) continue;
        const classe = percorsi[feature.properties?.c] ? feature.properties.c : 'u';
        percorsi[classe].push(d);
        const nome = feature.properties?.n;
        if (!nome || !feature.geometry) continue;
        const linee = feature.geometry.type === 'LineString' ? [feature.geometry.coordinates]
            : feature.geometry.type === 'MultiLineString' ? feature.geometry.coordinates : [];
        const migliore = linee.map(linea => estraiSegmentoEtichetta(linea, proiezione)).filter(Boolean)
            .reduce((a, b) => (a && a.lenSvg >= b.lenSvg ? a : b), null);
        if (migliore) etichette.push({ nome, classe, principale, ...migliore });
    }
    return { percorsi, etichette };
}

/**
 * Strade del comune selezionato e dei suoi adiacenti, ritagliate sui loro confini. Serve quando la pagina non ha
 * lo strato delle strade della vista. Una selezione più recente scarta le risposte di quelle precedenti.
 */
export class StradeComune {
    /**
     * @param {object} mappa stato condiviso della mappa (dom, cache, stato, fetchFn)
     * @param {() => void} onDisegnate ridisegna nomi e segni quando cambiano le strade
     */
    constructor(mappa, onDisegnate) {
        this.mappa = mappa;
        this.onDisegnate = onDisegnate;
        this.richiestaId = 0;
        this.abortController = null;
        this.etichette = [];
        this.livelli = null;
        mappa.signal.addEventListener('abort', () => this.abortController?.abort?.(), { once: true });
    }

    impostaStato(testo, errore = false) {
        const statoStradeEl = this.mappa.dom.statoStrade;
        if (!statoStradeEl) return;
        statoStradeEl.classList?.toggle?.('mappa-stato-strade-errore', Boolean(errore));
        if (!testo) {
            statoStradeEl.hidden = true;
            statoStradeEl.textContent = '';
        } else {
            statoStradeEl.textContent = testo;
            statoStradeEl.hidden = false;
        }
    }

    /** Il comune e i suoi adiacenti, in ordine di codice ISTAT, senza ripetizioni. */
    comuniDaCaricare(meta) {
        if (!meta?.codiceIstat) return [];
        const adiacenti = (meta.adiacenti || [])
            .map(chiave => this.mappa.metaPerChiave.get(chiave))
            .filter(m => m?.codiceIstat && m.codiceIstat !== meta.codiceIstat)
            .sort((a, b) => a.codiceIstat.localeCompare(b.codiceIstat));
        const usati = new Set([meta.codiceIstat]);
        const target = [meta];
        for (const m of adiacenti) {
            if (!usati.has(m.codiceIstat)) {
                usati.add(m.codiceIstat);
                target.push(m);
            }
        }
        return target;
    }

    aggiornaRitaglio(comuniTarget = []) {
        const percorsoRitaglio = this.mappa.dom.percorsoRitaglio;
        if (!percorsoRitaglio) return;
        const validi = comuniTarget.filter(m => m?.pathD);
        const contenitoreRitaglio = percorsoRitaglio.parentElement;
        if (!validi.length) {
            percorsoRitaglio.setAttribute('d', '');
            if (contenitoreRitaglio?.replaceChildren) contenitoreRitaglio.replaceChildren(percorsoRitaglio);
            return;
        }
        if (contenitoreRitaglio?.replaceChildren) {
            percorsoRitaglio.setAttribute('d', validi[0].pathD);
            const extra = validi.slice(1).map(m => elSvg('path',
                { class: 'mappa-percorso-ritaglio-adiacente', 'clip-rule': 'evenodd', d: m.pathD }));
            contenitoreRitaglio.replaceChildren(percorsoRitaglio, ...extra);
        } else {
            percorsoRitaglio.setAttribute('d', validi.map(m => m.pathD).join(' '));
        }
    }

    /** Toglie strade, nomi, confine evidenziato e ritaglio della selezione precedente. */
    pulisci() {
        const { strade, etichette, confineAttivo, svg } = this.mappa.dom;
        this.richiestaId++;
        this.abortController?.abort?.();
        this.abortController = null;
        this.etichette = [];
        this.livelli = null;
        strade?.removeAttribute?.('data-comune-istat');
        strade?.removeAttribute?.('data-comuni-strade-istat');
        strade?.replaceChildren?.();
        etichette?.replaceChildren?.();
        confineAttivo?.replaceChildren?.();
        this.aggiornaRitaglio([]);
        svg?.classList?.remove?.('mappa-con-selezione');
        this.impostaStato(null);
    }

    disegna(metaPrincipale, caricati) {
        const { strade } = this.mappa.dom;
        const { generatore, proiezione } = this.mappa.stato;
        if (!strade || !generatore || !proiezione) return;
        const percorsiPerClasse = { l: [], u: [], p: [] };
        const nuoveEtichette = [];
        for (const voce of caricati) {
            const features = Array.isArray(voce?.fc?.features) ? voce.fc.features : [];
            const tracciate = tracciaStrade(features, generatore, proiezione, Boolean(voce?.principale));
            for (const classe of ['l', 'u', 'p']) percorsiPerClasse[classe].push(...tracciate.percorsi[classe]);
            nuoveEtichette.push(...tracciate.etichette);
        }
        const nodiStrati = [];
        const nuoviLivelli = { l: null, u: null, pBordo: null, p: null };
        const creaPathClasse = (classeCss, codiceClasse, dUnione) => {
            const p = elSvg('path', { class: `mappa-strada ${classeCss}`, 'data-classe-strada': codiceClasse, d: dUnione });
            nodiStrati.push(p);
            return p;
        };
        if (percorsiPerClasse.l.length) nuoviLivelli.l = creaPathClasse('strada-locale', 'l', percorsiPerClasse.l.join(' '));
        if (percorsiPerClasse.u.length) nuoviLivelli.u = creaPathClasse('strada-urbana', 'u', percorsiPerClasse.u.join(' '));
        if (percorsiPerClasse.p.length) {
            const dPrincipali = percorsiPerClasse.p.join(' ');
            nuoviLivelli.pBordo = creaPathClasse('strada-principale-bordo', 'p-bordo', dPrincipali);
            nuoviLivelli.p = creaPathClasse('strada-principale', 'p', dPrincipali);
        }
        this.livelli = nuoviLivelli;
        strade.setAttribute('data-comune-istat', metaPrincipale.codiceIstat);
        strade.setAttribute('data-comuni-strade-istat', caricati.map(c => c.meta.codiceIstat).join(','));
        strade.replaceChildren(...nodiStrati);
        this.etichette = nuoveEtichette;
        this.onDisegnate();
        this.impostaStato(nodiStrati.length ? null : `Nessun tratto stradale censito nel territorio di ${metaPrincipale.nome}.`);
    }

    /** Vero se nel frattempo è partita un'altra selezione: la risposta di questa va ignorata. */
    superata(token, meta) {
        return token !== this.richiestaId || this.mappa.stato.comuneSelezionato !== meta.chiave;
    }

    async scarica(m, principale, token, meta, signal) {
        const { cacheStrade, fetchFn } = this.mappa;
        if (cacheStrade.has(m.codiceIstat)) return { meta: m, fc: cacheStrade.get(m.codiceIstat), principale, ok: true };
        const opzioni = signal ? { headers: INTESTAZIONI_JSON, signal } : { headers: INTESTAZIONI_JSON };
        try {
            const risp = await fetchFn(urlStradeComune(m.codiceIstat), opzioni);
            if (this.superata(token, meta)) return { meta: m, fc: null, principale, ok: false, aborted: true };
            if (!risp?.ok) throw new Error('HTTP ' + (risp?.status ?? 'errore'));
            const fc = await risp.json();
            if (this.superata(token, meta)) return { meta: m, fc: null, principale, ok: false, aborted: true };
            if (!stradeValide(fc)) throw new Error('GeoJSON stradale non valido');
            cacheStrade.set(m.codiceIstat, fc);
            return { meta: m, fc, principale, ok: true };
        } catch (err) {
            registraErrore('Strade del comune ' + m.codiceIstat + ' non disponibili', err);
            return { meta: m, fc: null, principale, ok: false, aborted: err?.name === 'AbortError' };
        }
    }

    async carica(meta, comuniTarget = [meta]) {
        const { strade, etichette } = this.mappa.dom;
        const { cacheStrade, fetchFn } = this.mappa;
        if (!strade || !meta?.codiceIstat) return;
        const target = comuniTarget.length ? comuniTarget : [meta];
        const token = ++this.richiestaId;
        this.abortController?.abort?.();
        const controller = typeof AbortController === 'function' ? new AbortController() : null;
        this.abortController = controller;
        this.etichette = [];
        this.livelli = null;
        strade.removeAttribute?.('data-comune-istat');
        strade.removeAttribute?.('data-comuni-strade-istat');
        strade.replaceChildren();
        etichette?.replaceChildren?.();

        const dallaCache = () => target.map((m, idx) => ({ meta: m, fc: cacheStrade.get(m.codiceIstat), principale: idx === 0 }));
        if (target.every(m => cacheStrade.has(m.codiceIstat))) {
            this.disegna(meta, dallaCache());
            return;
        }
        if (!fetchFn) {
            if (cacheStrade.has(meta.codiceIstat)) this.disegna(meta, dallaCache().filter(voce => Boolean(voce.fc)));
            else this.impostaStato(`Rete stradale di ${meta.nome} non disponibile; confini ed erogatori restano attivi.`, true);
            return;
        }
        this.impostaStato(target.length > 1
            ? `Caricamento rete stradale di ${meta.nome} e comuni adiacenti…`
            : `Caricamento rete stradale di ${meta.nome}…`);
        const esiti = await Promise.all(target.map((m, idx) => this.scarica(m, idx === 0, token, meta, controller?.signal)));
        if (this.superata(token, meta)) return;
        if (!esiti[0]?.ok) {
            if (esiti[0]?.aborted) return;
            this.impostaStato(`Rete stradale di ${meta.nome} non disponibile al momento; confini ed erogatori restano attivi.`, true);
            return;
        }
        this.disegna(meta, esiti.filter(e => e.ok && e.fc));
    }
}

/**
 * Strade della vista: un gruppo per classe e un tracciato per comune, così lo stile cambia sui soli gruppi.
 * Da {@link ZOOM_STRADE_VISTA} si caricano i comuni inquadrati e una fascia intorno, pochi alla volta.
 */
export class StradeVista {
    /**
     * @param {object} mappa stato condiviso della mappa
     * @param {Element} strato gruppo SVG che contiene le strade della vista
     * @param {() => void} programmaNomi ridisegna i nomi al prossimo intervallo utile
     */
    constructor(mappa, strato, programmaNomi) {
        this.mappa = mappa;
        this.strato = strato;
        this.programmaNomi = programmaNomi;
        this.comuni = new Map();
        this.inCaricamento = new Set();
        this.coda = [];
        this.etichette = [];
        this.timer = 0;
        this.livelli = Object.fromEntries([['l', 'strada-locale'], ['u', 'strada-urbana'],
            ['pBordo', 'strada-principale-bordo'], ['p', 'strada-principale']]
            .map(([livello, classe]) => [livello, elSvg('g', { class: 'mappa-strada ' + classe })]));
        strato.replaceChildren(...Object.values(this.livelli));
        mappa.signal.addEventListener('abort', () => clearTimeout(this.timer), { once: true });
    }

    /** Le strade entrano in dissolvenza con lo zoom, invece di comparire di colpo alla soglia. */
    aggiornaLivelli(z) {
        aggiornaLivelliStradePerZoom(z, this.livelli, z >= ZOOM_STRADE_VISTA);
        this.strato.setAttribute('opacity', interpolaLineare(z, ZOOM_STRADE_VISTA, ZOOM_STRADE_VISTA + 0.8, 0, 1).toFixed(2));
    }

    mostraComune(istat, fc) {
        const { stato } = this.mappa;
        const { percorsi, etichette } = tracciaStrade(fc.features, stato.generatore, stato.proiezione);
        const nodi = [];
        for (const [livello, classe] of [['l', 'l'], ['u', 'u'], ['pBordo', 'p'], ['p', 'p']]) {
            const d = percorsi[classe].join(' ');
            if (!d) continue;
            const nodo = elSvg('path', { d });
            this.livelli[livello].append(nodo);
            nodi.push(nodo);
        }
        this.comuni.set(istat, { nodi, etichette });
        this.etichette.push(...etichette);
        this.programmaNomi();
    }

    /** Comuni nella fascia caricata, prima quelli inquadrati e poi i più vicini al centro. */
    comuniInVista() {
        const { dom: { svg }, stato: { viewBoxCorrente }, metaPerChiave } = this.mappa;
        const { scale, offsetX, offsetY } = metricaViewportSvg(svg, viewBoxCorrente);
        if (calcolaZoomMappa(scale) < ZOOM_STRADE_VISTA) return [];
        // Il riquadro può essere più largo o più alto della vista: conta tutta l’area disegnata.
        const x0 = viewBoxCorrente.x - offsetX / scale;
        const y0 = viewBoxCorrente.y - offsetY / scale;
        const larghezza = viewBoxCorrente.width + 2 * offsetX / scale;
        const altezza = viewBoxCorrente.height + 2 * offsetY / scale;
        const tocca = ({ bounds: [[a, b], [c, d]] }, fascia) => a < x0 + larghezza * (1 + fascia) && c > x0 - larghezza * fascia
            && b < y0 + altezza * (1 + fascia) && d > y0 - altezza * fascia;
        const cx = x0 + larghezza / 2;
        const cy = y0 + altezza / 2;
        return [...metaPerChiave.values()].filter(meta => tocca(meta, FASCIA_VISTA)).map(meta => {
            const [[a, b], [c, d]] = meta.bounds;
            return {
                istat: meta.codiceIstat,
                inquadrato: tocca(meta, 0),
                distanza: Math.hypot(Math.max(a - cx, 0, cx - c), Math.max(b - cy, 0, cy - d))
            };
        }).sort((a, b) => Number(b.inquadrato) - Number(a.inquadrato) || a.distanza - b.distanza)
            .slice(0, MASSIMO_COMUNI_VISTA).map(voce => voce.istat);
    }

    async caricaComune(istat) {
        const { cacheStrade, fetchFn, signal } = this.mappa;
        let fc = cacheStrade.get(istat);
        if (!fc) {
            const risposta = await fetchFn(urlStradeComune(istat), { headers: INTESTAZIONI_JSON, signal });
            if (!risposta?.ok) return;
            fc = await risposta.json();
            if (!stradeValide(fc)) return;
            cacheStrade.set(istat, fc);
        }
        // Un comune alla volta, lasciando spazio ai gesti tra uno e l’altro.
        await new Promise(resolve => setTimeout(resolve));
        if (!signal.aborted && !this.comuni.has(istat)) this.mostraComune(istat, fc);
    }

    prosegui() {
        while (this.inCaricamento.size < CARICAMENTI_PARALLELI && this.coda.length) {
            const istat = this.coda.shift();
            this.inCaricamento.add(istat);
            this.caricaComune(istat).catch(ripiega('Strade del comune ' + istat + ' non disponibili')).finally(() => {
                this.inCaricamento.delete(istat);
                if (!this.mappa.signal.aborted) this.prosegui();
            });
        }
    }

    aggiorna() {
        if (this.mappa.signal.aborted) return;
        const richiesti = this.comuniInVista();
        this.coda = richiesti.filter(istat => !this.comuni.has(istat) && !this.inCaricamento.has(istat));
        if (this.comuni.size > MASSIMO_COMUNI_DISEGNATI) {
            // Chi è nella vista passa in fondo: si tolgono per primi i comuni non inquadrati da più tempo.
            for (const istat of richiesti.filter(codice => this.comuni.has(codice)).reverse()) {
                const voce = this.comuni.get(istat);
                this.comuni.delete(istat);
                this.comuni.set(istat, voce);
            }
            for (const [istat, voce] of this.comuni) {
                if (this.comuni.size <= MASSIMO_COMUNI_VISTA) break;
                voce.nodi.forEach(nodo => nodo.remove());
                this.comuni.delete(istat);
            }
            this.etichette = [...this.comuni.values()].flatMap(voce => voce.etichette);
        }
        this.prosegui();
    }

    /** Anche durante il movimento, a intervalli regolari: le strade vicine arrivano prima di essere inquadrate. */
    programma() {
        this.timer ||= setTimeout(() => { this.timer = 0; this.aggiorna(); }, INTERVALLO_VISTA_MS);
    }
}
