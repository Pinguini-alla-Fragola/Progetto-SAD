import { geoMercator, geoPath } from './vendor/d3-geo.js';
import { collegaSchermoIntero } from './mappa-schermo-intero.js';

export const SVG_NS = 'http://www.w3.org/2000/svg';
export const URL_CONFINI_CAMPANIA = '/dati/comuni-campania-istat-2026.json';
export const URL_BASE_STRADE_COMUNE = '/dati/strade';
export const VIEWBOX_COMPLETO = { x: 0, y: 0, width: 960, height: 540 };

const RAPPORTO_ASPETTO = VIEWBOX_COMPLETO.height / VIEWBOX_COMPLETO.width;
const LARGHEZZA_MIN_VIEWBOX = 1.5;
const SOGLIA_TRASCINAMENTO_PX = 5;
/** Un dito trema più di un mouse: sotto questa distanza il tocco resta un tocco, oltre diventa uno spostamento. */
const SOGLIA_TRASCINAMENTO_TOUCH_PX = 10;
const sogliaTrascinamento = tipo => tipo === 'mouse' ? SOGLIA_TRASCINAMENTO_PX : SOGLIA_TRASCINAMENTO_TOUCH_PX;
const SOGLIA_ZOOM_ETICHETTE = { p: 12.5, u: 13.6, l: 14.7 };
const MAX_ETICHETTE_VISIBILI = 22;
/**
 * Da questo ingrandimento si caricano le strade dei comuni inquadrati e di una fascia intorno, così sono già pronte
 * quando la mappa si sposta. Restano disegnate finché non si supera il limite: si tolgono prima le più lontane.
 */
const ZOOM_STRADE_VISTA = 11.2;
const FASCIA_VISTA = 0.5;
const MASSIMO_COMUNI_VISTA = 80;
const MASSIMO_COMUNI_DISEGNATI = 140;
const CARICAMENTI_PARALLELI = 4;
const INTERVALLO_VISTA_MS = 120;
/** Nomi e segni si ridistribuiscono al massimo con questa frequenza; tra una volta e l’altra seguono la mappa. */
const INTERVALLO_NOMI_MS = 140;

export function calcolaZoomMappa(pxPerUnita) {
    return 8.319 + Math.log2(Math.max(0.1, Number(pxPerUnita) || 1));
}

function interpolaLineare(valore, minIn, maxIn, minOut, maxOut) {
    if (valore <= minIn) return minOut;
    if (valore >= maxIn) return maxOut;
    const t = (valore - minIn) / (maxIn - minIn);
    return minOut + (maxOut - minOut) * t;
}

const ALIAS_STORICI_A_CATALOGO = new Map([
    ['063049', 'napoli'],
    ['063059', 'portici'],
    ['063060', 'pozzuoli']
]);

export function normalizzaChiaveComune(codice) {
    if (!codice) return '';
    const pulito = String(codice).trim();
    return ALIAS_STORICI_A_CATALOGO.get(pulito) ?? pulito;
}

export function calcolaAdiacenzeComuni(geojson) {
    const proprietariPerSegmento = new Map();
    const adiacenze = new Map();
    const features = Array.isArray(geojson?.features) ? geojson.features : [];

    for (const feature of features) {
        const props = feature?.properties || {};
        const chiave = normalizzaChiaveComune(props.codiceCatalogo || props.codiceIstat);
        if (!chiave) continue;
        if (!adiacenze.has(chiave)) adiacenze.set(chiave, new Set());
        const geom = feature?.geometry;
        if (!geom) continue;
        const poligoni = geom.type === 'Polygon'
            ? [geom.coordinates]
            : geom.type === 'MultiPolygon'
                ? geom.coordinates
                : [];

        for (const poligono of poligoni) {
            for (const anello of poligono) {
                if (!Array.isArray(anello) || anello.length < 2) continue;
                for (let i = 0; i < anello.length - 1; i++) {
                    const p0 = anello[i];
                    const p1 = anello[i + 1];
                    if (!p0 || !p1) continue;
                    const a = `${Number(p0[0]).toFixed(5)},${Number(p0[1]).toFixed(5)}`;
                    const b = `${Number(p1[0]).toFixed(5)},${Number(p1[1]).toFixed(5)}`;
                    if (a === b) continue;
                    const chiaveSeg = a < b ? `${a}|${b}` : `${b}|${a}`;
                    let set = proprietariPerSegmento.get(chiaveSeg);
                    if (!set) {
                        set = new Set();
                        proprietariPerSegmento.set(chiaveSeg, set);
                    }
                    set.add(chiave);
                }
            }
        }
    }

    for (const proprietari of proprietariPerSegmento.values()) {
        if (proprietari.size < 2) continue;
        const lista = Array.from(proprietari);
        for (let i = 0; i < lista.length; i++) {
            for (let j = i + 1; j < lista.length; j++) {
                adiacenze.get(lista[i]).add(lista[j]);
                adiacenze.get(lista[j]).add(lista[i]);
            }
        }
    }

    const risultato = new Map();
    for (const [chiave, vicini] of adiacenze) {
        risultato.set(chiave, Array.from(vicini).sort((a, b) => a.localeCompare(b)));
    }
    return risultato;
}

/** Segmenti di costa e confine regionale (un solo comune) e confini tra province diverse. */
export function calcolaConfini(geojson) {
    const segmenti = new Map();
    for (const { properties, geometry } of geojson?.features ?? []) {
        const poligoni = geometry?.type === 'Polygon' ? [geometry.coordinates]
            : geometry?.type === 'MultiPolygon' ? geometry.coordinates : [];
        for (const anello of poligoni.flat()) {
            for (let i = 0; i < anello.length - 1; i++) {
                const a = anello[i].slice(0, 2).map(n => n.toFixed(5)).join();
                const b = anello[i + 1].slice(0, 2).map(n => n.toFixed(5)).join();
                if (a === b) continue;
                const chiave = a < b ? a + '|' + b : b + '|' + a;
                const noto = segmenti.get(chiave);
                if (noto) noto.province.add(properties?.siglaProvincia);
                if (noto) noto.volte++;
                else segmenti.set(chiave, { linea: [anello[i], anello[i + 1]], volte: 1, province: new Set([properties?.siglaProvincia]) });
            }
        }
    }
    const esterni = [];
    const province = [];
    for (const { linea, volte, province: sigle } of segmenti.values()) {
        if (volte === 1) esterni.push(linea);
        else if (sigle.size > 1) province.push(linea);
    }
    return {
        esterni: { type: 'MultiLineString', coordinates: esterni },
        province: { type: 'MultiLineString', coordinates: province }
    };
}

export function formattaTerritorio(props) {
    if (!props?.provincia) return '';
    const prefisso = props.cittaMetropolitana ? 'Città metropolitana di ' : 'Provincia di ';
    return props.siglaProvincia
        ? `${prefisso}${props.provincia} (${props.siglaProvincia})`
        : `${prefisso}${props.provincia}`;
}

export function classificaComuneSuMappa(voce) {
    if (!voce) {
        return {
            classeCss: 'comune-forma',
            statoTesto: 'Comune senza erogatori compatibili',
            haConfermato: false
        };
    }
    const haConfermato = voce.confermati > 0;
    const classi = ['comune-forma', 'comune-interattivo'];
    if (voce.isRichiesta) {
        classi.push('comune-richiesta');
        if (voce.locali.length > 0) classi.push('comune-stesso-con-candidati');
    } else if (voce.locali.length > 0) {
        const soloDeclinati = voce.nonDisponibili === voce.locali.length;
        classi.push(soloDeclinati ? 'comune-limitrofo-non-disponibile' : 'comune-limitrofo-con-candidati');
    }
    if (haConfermato) {
        classi.push('comune-confermato');
    }

    const parti = [];
    if (voce.isRichiesta) {
        parti.push(voce.locali.length > 0 ? 'Comune della richiesta (stesso comune)' : 'Comune della richiesta (nessun erogatore locale)');
    } else {
        parti.push(voce.nonDisponibili === voce.locali.length
            ? 'Comune limitrofo (indisponibilità già comunicata)'
            : 'Comune limitrofo compatibile');
    }
    if (haConfermato) {
        parti.push('disponibilità confermata');
    } else if (voce.inAttesa > 0) {
        parti.push('riscontro in attesa');
    } else if (voce.daVerificare > 0) {
        parti.push('compatibilità territoriale da verificare');
    }
    return {
        classeCss: classi.join(' '),
        statoTesto: parti.join(' · '),
        haConfermato
    };
}

export function riepilogaTerritoriCandidati({
    comuneCodice = '',
    comuneIstat = '',
    comuneNome = '',
    comuneTerritorio = '',
    candidati = [],
    contatti = []
} = {}) {
    const ultimi = new Map(contatti.map(c => [c.erogatoreId + '|' + c.ambito, c]));
    const chiaveRichiesta = normalizzaChiaveComune(comuneCodice || comuneIstat);
    const mappaPerChiave = new Map();

    const assicuratiVoce = (chiave, base = {}) => {
        if (!mappaPerChiave.has(chiave)) {
            mappaPerChiave.set(chiave, {
                chiave,
                codiceIstat: base.codiceIstat || '',
                nome: base.nome || chiave,
                territorio: base.territorio || '',
                isRichiesta: chiave === chiaveRichiesta,
                ambitoPrincipale: chiave === chiaveRichiesta ? 'STESSO_COMUNE' : 'COMUNE_LIMITROFO',
                locali: [],
                confermati: 0,
                inAttesa: 0,
                daVerificare: 0,
                nonDisponibili: 0
            });
        }
        return mappaPerChiave.get(chiave);
    };

    if (chiaveRichiesta) {
        assicuratiVoce(chiaveRichiesta, {
            codiceIstat: comuneIstat || '',
            nome: comuneNome || chiaveRichiesta,
            territorio: comuneTerritorio || ''
        });
    }

    let localiTotali = 0;
    let remotiTotali = 0;
    let confermatiLocaliTotali = 0;

    for (const candidato of candidati) {
        const erogatore = candidato?.erogatore;
        if (!erogatore) continue;
        const ultimo = ultimi.get(erogatore.accountId + '|' + erogatore.ambito) || null;
        if (erogatore.ambito === 'CENTRO_PICUS_A_DISTANZA') {
            remotiTotali++;
            continue;
        }
        localiTotali++;
        const chiave = normalizzaChiaveComune(erogatore.comuneCodice);
        const voce = assicuratiVoce(chiave, {
            nome: chiave === chiaveRichiesta ? (comuneNome || chiave) : chiave,
            territorio: chiave === chiaveRichiesta ? (comuneTerritorio || '') : ''
        });
        voce.locali.push({ candidato, ultimo });
        if (ultimo?.esito === 'DISPONIBILE') {
            voce.confermati++;
            confermatiLocaliTotali++;
        } else if (ultimo?.esito === 'IN_ATTESA') {
            voce.inAttesa++;
        } else if (ultimo?.esito === 'NON_DISPONIBILE') {
            voce.nonDisponibili++;
        } else {
            voce.daVerificare++;
        }
    }

    const comuniRilevanti = Array.from(mappaPerChiave.values()).sort((a, b) => {
        if (a.isRichiesta !== b.isRichiesta) return a.isRichiesta ? -1 : 1;
        if (b.confermati !== a.confermati) return b.confermati - a.confermati;
        const attiviA = a.locali.length - a.nonDisponibili;
        const attiviB = b.locali.length - b.nonDisponibili;
        if (attiviB !== attiviA) return attiviB - attiviA;
        if (b.locali.length !== a.locali.length) return b.locali.length - a.locali.length;
        return a.nome.localeCompare(b.nome, 'it', { sensitivity: 'base' });
    });

    return {
        chiaveRichiesta,
        comuniRilevanti,
        mappaPerChiave,
        localiTotali,
        remotiTotali,
        confermatiLocaliTotali
    };
}

function descriviConteggiVoce(voce) {
    const n = voce.locali.length;
    if (n === 0) return '0 erogatori locali compatibili';
    const parti = [n === 1 ? '1 erogatore compatibile' : `${n} erogatori compatibili`];
    if (voce.confermati > 0) {
        parti.push(voce.confermati === 1 ? '1 disponibilità confermata' : `${voce.confermati} disponibilità confermate`);
    } else if (voce.inAttesa > 0) {
        parti.push(`${voce.inAttesa} in attesa di riscontro`);
    } else if (voce.daVerificare > 0) {
        parti.push('compatibilità territoriale (da contattare)');
    } else if (voce.nonDisponibili > 0) {
        parti.push(`${voce.nonDisponibili} non disponibili`);
    }
    return parti.join(' · ');
}

function vincolaViewBox(vb) {
    const width = Math.min(VIEWBOX_COMPLETO.width, Math.max(LARGHEZZA_MIN_VIEWBOX, vb.width));
    const height = width * RAPPORTO_ASPETTO;
    return {
        x: Math.max(0, Math.min(VIEWBOX_COMPLETO.width - width, vb.x)),
        y: Math.max(0, Math.min(VIEWBOX_COMPLETO.height - height, vb.y)),
        width,
        height
    };
}

function metricaViewportSvg(svg, vb) {
    const rect = typeof svg?.getBoundingClientRect === 'function' ? svg.getBoundingClientRect() : null;
    const w = rect?.width > 0 ? rect.width : VIEWBOX_COMPLETO.width;
    const h = rect?.height > 0 ? rect.height : VIEWBOX_COMPLETO.height;
    const left = Number.isFinite(rect?.left) ? rect.left : 0;
    const top = Number.isFinite(rect?.top) ? rect.top : 0;
    const scale = Math.min(w / vb.width, h / vb.height) || 1;
    const offsetX = (w - vb.width * scale) / 2;
    const offsetY = (h - vb.height * scale) / 2;
    return { left, top, scale, offsetX, offsetY };
}

function puntoClientInSvg(svg, clientX, clientY, vb) {
    const m = metricaViewportSvg(svg, vb);
    return {
        x: vb.x + (clientX - m.left - m.offsetX) / m.scale,
        y: vb.y + (clientY - m.top - m.offsetY) / m.scale
    };
}

function calcolaViewBoxZoomSuPunto(svg, nuovaLarghezza, clientX, clientY, ancoraSvg, vbRiferimento) {
    const width = Math.min(VIEWBOX_COMPLETO.width, Math.max(LARGHEZZA_MIN_VIEWBOX, nuovaLarghezza));
    const height = width * RAPPORTO_ASPETTO;
    const m = metricaViewportSvg(svg, { ...vbRiferimento, width, height });
    return vincolaViewBox({
        x: ancoraSvg.x - (clientX - m.left - m.offsetX) / m.scale,
        y: ancoraSvg.y - (clientY - m.top - m.offsetY) / m.scale,
        width,
        height
    });
}

function calcolaViewBoxZona(boundsList) {
    if (!boundsList.length) return { ...VIEWBOX_COMPLETO };
    let minX = Infinity;
    let minY = Infinity;
    let maxX = -Infinity;
    let maxY = -Infinity;
    for (const [[x0, y0], [x1, y1]] of boundsList) {
        if (!Number.isFinite(x0) || !Number.isFinite(y0) || !Number.isFinite(x1) || !Number.isFinite(y1)) continue;
        minX = Math.min(minX, x0);
        minY = Math.min(minY, y0);
        maxX = Math.max(maxX, x1);
        maxY = Math.max(maxY, y1);
    }
    if (!Number.isFinite(minX)) return { ...VIEWBOX_COMPLETO };

    const cx = (minX + maxX) / 2;
    const cy = (minY + maxY) / 2;
    let spanW = Math.max((maxX - minX) * 1.9, 180);
    let spanH = Math.max((maxY - minY) * 1.9, spanW * RAPPORTO_ASPETTO);
    spanW = Math.max(spanW, spanH / RAPPORTO_ASPETTO);
    spanH = spanW * RAPPORTO_ASPETTO;
    if (spanW >= VIEWBOX_COMPLETO.width) return { ...VIEWBOX_COMPLETO };

    return vincolaViewBox({ x: cx - spanW / 2, y: cy - spanH / 2, width: spanW, height: spanH });
}

function calcolaViewBoxComune(bounds) {
    if (!bounds) return { ...VIEWBOX_COMPLETO };
    const [[x0, y0], [x1, y1]] = bounds;
    if (!Number.isFinite(x0) || !Number.isFinite(y0) || !Number.isFinite(x1) || !Number.isFinite(y1)) {
        return { ...VIEWBOX_COMPLETO };
    }
    const cx = (x0 + x1) / 2;
    const cy = (y0 + y1) / 2;
    const wRaw = Math.max((x1 - x0) * 1.18, 4);
    const hRaw = Math.max((y1 - y0) * 1.18, wRaw * RAPPORTO_ASPETTO);
    const spanW = Math.max(wRaw, hRaw / RAPPORTO_ASPETTO);
    const spanH = spanW * RAPPORTO_ASPETTO;
    if (spanW >= VIEWBOX_COMPLETO.width) return { ...VIEWBOX_COMPLETO };
    return vincolaViewBox({ x: cx - spanW / 2, y: cy - spanH / 2, width: spanW, height: spanH });
}

function estraiSegmentoEtichetta(coords, proiezione) {
    const pts = coords.map(c => proiezione(c)).filter(p => p && Number.isFinite(p[0]) && Number.isFinite(p[1]));
    if (pts.length < 2) return null;
    let best = null;
    for (let i = 0; i < pts.length - 1; i++) {
        const dx = pts[i + 1][0] - pts[i][0];
        const dy = pts[i + 1][1] - pts[i][1];
        const len = Math.hypot(dx, dy);
        if (!best || len > best.lenSvg) {
            best = {
                x: (pts[i][0] + pts[i + 1][0]) / 2,
                y: (pts[i][1] + pts[i + 1][1]) / 2,
                dx,
                dy,
                lenSvg: len
            };
        }
    }
    return best;
}

/** Centro della parte più estesa: con le isole, il centro dell’intero comune può cadere in mare. */
function centroMaggiore(generatorePath, feature) {
    const { type, coordinates } = feature.geometry;
    if (type !== 'MultiPolygon') return generatorePath.centroid(feature);
    const parti = coordinates.map(poligono => ({ type: 'Polygon', coordinates: poligono }));
    return generatorePath.centroid(parti.reduce((a, b) => (generatorePath.area(b) > generatorePath.area(a) ? b : a)));
}

function formatViewBox(vb) {
    return `${vb.x.toFixed(4)} ${vb.y.toFixed(4)} ${vb.width.toFixed(4)} ${vb.height.toFixed(4)}`;
}

function elementoHtml(tag, testo, classe) {
    const el = document.createElement(tag);
    if (testo != null) el.textContent = testo;
    if (classe) el.className = classe;
    return el;
}

export async function avviaMappaErogatori({
    sezione,
    candidati = [],
    contatti = [],
    fetchFn = typeof fetch === 'function' ? (...args) => fetch(...args) : null,
    onSelezionaComune = () => {}
} = {}) {
    if (!sezione) return null;
    sezione.hidden = false;
    sezione._mappaAbortController?.abort?.();
    const controller = new AbortController();
    sezione._mappaAbortController = controller;
    const { signal } = controller;

    const riepilogo = riepilogaTerritoriCandidati({
        comuneCodice: sezione.dataset?.comuneCodice || '',
        comuneIstat: sezione.dataset?.comuneIstat || '',
        comuneNome: sezione.dataset?.comuneNome || '',
        comuneTerritorio: sezione.dataset?.comuneTerritorio || '',
        candidati,
        contatti
    });

    const sottotitolo = document.getElementById('mappa-sottotitolo');
    const quadro = document.getElementById('mappa-quadro');
    const controlli = document.getElementById('mappa-controlli');
    const svg = document.getElementById('mappa-campania-svg');
    const stratoComuni = document.getElementById('mappa-strato-comuni');
    const stratoEvidenza = document.getElementById('mappa-strato-evidenza');
    const stratoStrade = document.getElementById('mappa-strato-strade');
    const stratoConfineAttivo = document.getElementById('mappa-strato-confine-attivo');
    const stratoEtichette = document.getElementById('mappa-strato-etichette');
    const percorsoRitaglio = document.getElementById('mappa-percorso-ritaglio');
    const stratoCosta = document.getElementById('mappa-strato-costa');
    const stratoProvince = document.getElementById('mappa-strato-province');
    const stratoSegni = document.getElementById('mappa-strato-segni');
    const statoStradeEl = document.getElementById('mappa-stato-strade');
    const tooltip = document.getElementById('mappa-tooltip');
    const descrizioneSr = document.getElementById('mappa-descrizione-sr');
    const erroreEl = document.getElementById('mappa-errore');
    const statoVuoto = document.getElementById('mappa-stato-vuoto');
    const legendaEl = document.getElementById('mappa-legenda');
    const elencoComuniEl = document.getElementById('elenco-territoriale-comuni');
    const filtroAttivoEl = document.getElementById('filtro-comune-attivo');

    const voceRichiesta = riepilogo.mappaPerChiave.get(riepilogo.chiaveRichiesta);
    if (sottotitolo) {
        const desc = [voceRichiesta?.nome || riepilogo.chiaveRichiesta, voceRichiesta?.territorio].filter(Boolean).join(' · ');
        sottotitolo.textContent = desc ? `Comune della richiesta: ${desc}` : '';
    }

    if (statoVuoto) {
        if (riepilogo.localiTotali === 0) {
            statoVuoto.hidden = false;
            statoVuoto.textContent = riepilogo.remotiTotali > 0
                ? 'Nessun erogatore locale. Puoi usare il Centro PICUS a distanza.'
                : 'Nessun erogatore locale o a distanza al momento.';
        } else {
            statoVuoto.hidden = true;
            statoVuoto.textContent = '';
        }
    }

    if (legendaEl) {
        const voci = [
            { classe: 'mappa-campione-richiesta', testo: 'Richiesta' },
            { classe: 'mappa-campione-limitrofo', testo: 'Erogatori vicini' }
        ];
        if (riepilogo.confermatiLocaliTotali) voci.push({ classe: 'mappa-campione-confermato', testo: 'Disponibile' });
        if (riepilogo.comuniRilevanti.some(v => !v.isRichiesta && v.locali.length > 0 && v.nonDisponibili === v.locali.length)) {
            voci.push({ classe: 'mappa-campione-non-disponibile', testo: 'Non disponibile' });
        }
        legendaEl.replaceChildren(...voci.map(v => {
            const li = elementoHtml('li', null, 'mappa-legenda-voce');
            li.append(elementoHtml('span', null, 'mappa-campione ' + v.classe), document.createTextNode(v.testo));
            return li;
        }));
    }

    let comuneSelezionato = null;
    const poligoniPerChiave = new Map();
    const metaPerChiave = new Map();
    const bottoniElenco = new Map();
    const cacheStrade = new Map();
    let proiezioneAttiva = null;
    let generatorePathAttivo = null;
    let richiestaStradeId = 0;
    let stradeAbortController = null;
    let etichetteCandidate = [];
    let livelliStrade = null;
    let viewBoxZona = { ...VIEWBOX_COMPLETO };
    let viewBoxCorrente = { ...VIEWBOX_COMPLETO };
    let ignoraClickDopoTrascinamento = false;

    signal.addEventListener('abort', () => stradeAbortController?.abort?.(), { once: true });

    const impostaStatoStrade = (testo, errore = false) => {
        if (!statoStradeEl) return;
        statoStradeEl.classList?.toggle?.('mappa-stato-strade-errore', Boolean(errore));
        if (!testo) {
            statoStradeEl.hidden = true;
            statoStradeEl.textContent = '';
        } else {
            statoStradeEl.textContent = testo;
            statoStradeEl.hidden = false;
        }
    };

    const impostaLivelloStrada = (nodo, visibile, larghezza, opacita) => {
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
    };

    const aggiornaLivelliStradePerZoom = (z, livelli = livelliStrade, visibili = Boolean(comuneSelezionato)) => {
        if (!livelli) return;
        const nascondiTutto = !visibili || z < 10.0;
        const mostraP = !nascondiTutto && Boolean(livelli.p);
        const mostraPBordo = !nascondiTutto && z >= 12.6 && Boolean(livelli.pBordo);
        const mostraU = !nascondiTutto && z >= 12.2 && Boolean(livelli.u);
        const mostraL = !nascondiTutto && z >= 13.5 && Boolean(livelli.l);

        impostaLivelloStrada(
            livelli.p,
            mostraP,
            interpolaLineare(z, 10.0, 15.5, 0.65, 1.75),
            interpolaLineare(z, 10.0, 15.0, 0.12, 0.55)
        );
        impostaLivelloStrada(
            livelli.pBordo,
            mostraPBordo,
            interpolaLineare(z, 12.6, 15.5, 1.8, 3.2),
            interpolaLineare(z, 12.6, 14.0, 0.18, 0.52)
        );
        impostaLivelloStrada(
            livelli.u,
            mostraU,
            interpolaLineare(z, 12.2, 16.0, 0.45, 1.25),
            interpolaLineare(z, 12.2, 14.2, 0.08, 0.36)
        );
        impostaLivelloStrada(
            livelli.l,
            mostraL,
            interpolaLineare(z, 13.5, 16.5, 0.42, 0.95),
            interpolaLineare(z, 13.5, 15.2, 0.06, 0.32)
        );
    };

    const creaSvg = (tag, attributi = {}, testo) => {
        const nodo = document.createElementNS(SVG_NS, tag);
        for (const [nome, valore] of Object.entries(attributi)) nodo.setAttribute(nome, valore);
        if (testo != null) nodo.textContent = testo;
        return nodo;
    };

    let segniAdattabili = [];
    let nomiStradeAdattabili = [];
    let nomiStradePrecedenti = new Set();
    let scalaDisegnata = 0;

    const adattaMisure = scale => {
        for (const [nodo, posizione] of [...segniAdattabili, ...nomiStradeAdattabili]) {
            nodo.setAttribute('transform', `${posizione} scale(${(1 / scale).toFixed(5)})`);
        }
    };

    /** Segni e nomi restano della stessa misura a ogni ingrandimento; un nome compare se entra nel suo comune. */
    const aggiornaSegni = () => {
        if (!stratoSegni || !svg || !metaPerChiave.size) return;
        const { scale } = metricaViewportSvg(svg, viewBoxCorrente);
        const occupati = [];
        const libero = box => {
            if (occupati.some(b => box.x0 < b.x1 && box.x1 > b.x0 && box.y0 < b.y1 && box.y1 > b.y0)) return false;
            occupati.push(box);
            return true;
        };
        const adattabili = [];
        const gruppo = (meta, classe) => {
            const posizione = `translate(${meta.centro[0].toFixed(3)} ${meta.centro[1].toFixed(3)})`;
            const nodo = creaSvg('g', { class: classe, transform: `${posizione} scale(${(1 / scale).toFixed(5)})` });
            adattabili.push([nodo, posizione]);
            return nodo;
        };
        const nodi = [];
        const rilevanti = riepilogo.comuniRilevanti.filter(voce => metaPerChiave.get(voce.chiave)?.centro);
        // Prima si riserva lo spazio dei segni, poi quello dei nomi: un nome compare solo se non copre altro.
        for (const voce of rilevanti) {
            const [cx, cy] = metaPerChiave.get(voce.chiave).centro.map(n => n * scale);
            occupati.push(voce.isRichiesta ? { x0: cx - 15, x1: cx + 15, y0: cy - 36, y1: cy + 4 }
                : { x0: cx - 14, x1: cx + 14, y0: cy - 14, y1: cy + 14 });
        }
        for (const voce of rilevanti) {
            const meta = metaPerChiave.get(voce.chiave);
            const [cx, cy] = meta.centro.map(n => n * scale);
            const ampiezza = voce.nome.length * 3.8 + 2;
            const altezzaNome = voce.isRichiesta ? 17 : 27;
            const conNome = libero({ x0: cx - ampiezza, x1: cx + ampiezza, y0: cy + altezzaNome - 8, y1: cy + altezzaNome + 8 });
            const segno = gruppo(meta, ['mappa-segno', voce.isRichiesta ? 'segno-richiesta' : '', voce.confermati ? 'segno-confermato' : '',
                voce.chiave === comuneSelezionato ? 'segno-attivo' : ''].filter(Boolean).join(' '));
            if (voce.isRichiesta) segno.append(creaSvg('path', { d: 'M0 4C-9 -7-14-12-14-20a14 14 0 0 1 28 0C14-12 9-7 0 4Z' }));
            else segno.append(creaSvg('circle', { r: 13 }));
            const numero = voce.locali.length;
            if (numero || !voce.isRichiesta) segno.append(creaSvg('text', { class: 'segno-numero', y: voce.isRichiesta ? -20 : 0 }, String(numero)));
            else segno.append(creaSvg('circle', { class: 'segno-punto', cy: -20, r: 4.5 }));
            if (conNome || voce.isRichiesta) segno.append(creaSvg('text', { class: 'segno-nome', y: altezzaNome }, voce.nome));
            nodi.push(segno);
        }
        const { x, y, width, height } = viewBoxCorrente;
        const margine = width;
        for (const [chiave, meta] of metaPerChiave) {
            if (riepilogo.mappaPerChiave.has(chiave) || !meta.centro) continue;
            const [[x0, y0], [x1, y1]] = meta.bounds;
            const larghezza = meta.nome.length * 6.4;
            if ((x1 - x0) * scale < larghezza || (y1 - y0) * scale < 18) continue;
            if (meta.centro[0] < x - margine || meta.centro[0] > x + width + margine || meta.centro[1] < y - height || meta.centro[1] > y + height * 2) continue;
            const [cx, cy] = meta.centro.map(n => n * scale);
            if (!libero({ x0: cx - larghezza / 2, x1: cx + larghezza / 2, y0: cy - 9, y1: cy + 9 })) continue;
            const nome = gruppo(meta, 'mappa-nome');
            nome.append(creaSvg('text', {}, meta.nome));
            nodi.push(nome);
        }
        stratoSegni.replaceChildren(...nodi);
        segniAdattabili = adattabili;
    };

    const aggiornaLivelli = z => {
        aggiornaLivelliStradePerZoom(z);
        if (!livelliVista) return;
        aggiornaLivelliStradePerZoom(z, livelliVista, z >= ZOOM_STRADE_VISTA);
        // Le strade entrano in dissolvenza con lo zoom, invece di comparire di colpo alla soglia.
        stratoVista.setAttribute('opacity', interpolaLineare(z, ZOOM_STRADE_VISTA, ZOOM_STRADE_VISTA + 0.8, 0, 1).toFixed(2));
    };

    const aggiornaDettaglioStradalePerZoom = () => {
        aggiornaSegni();
        const { scale: pxPerUnita } = svg ? metricaViewportSvg(svg, viewBoxCorrente) : { scale: 1 };
        const z = calcolaZoomMappa(pxPerUnita);
        scalaDisegnata = pxPerUnita;
        aggiornaLivelli(z);

        if (!stratoEtichette) return;
        nomiStradeAdattabili = [];
        const candidate = [...(comuneSelezionato ? etichetteCandidate : []), ...(z >= ZOOM_STRADE_VISTA ? etichetteVista : [])];
        if (!candidate.length || !svg) {
            stratoEtichette.replaceChildren();
            return;
        }
        const minX = viewBoxCorrente.x;
        const minY = viewBoxCorrente.y;
        const maxX = minX + viewBoxCorrente.width;
        const maxY = minY + viewBoxCorrente.height;
        const invScale = pxPerUnita > 0 ? 1 / pxPerUnita : 1;

        const piazzati = [];
        const nomiUsati = new Set();
        const mostrati = new Set();
        const nodi = [];
        const priorita = { p: 0, u: 1, l: 2 };
        // Si ordinano solo i nomi inquadrati e leggibili: nelle città i candidati sono migliaia.
        const ordinate = candidate.filter(cand => z >= (SOGLIA_ZOOM_ETICHETTE[cand.classe] ?? Infinity)
            && cand.x >= minX && cand.x <= maxX && cand.y >= minY && cand.y <= maxY).sort((a, b) =>
            // Un nome già visibile ha la precedenza: spostando la mappa non si alterna con altri.
            Number(nomiStradePrecedenti.has(b)) - Number(nomiStradePrecedenti.has(a))
            || (priorita[a.classe] ?? 9) - (priorita[b.classe] ?? 9)
            || Number(Boolean(b.principale)) - Number(Boolean(a.principale))
            || b.lenSvg - a.lenSvg
        );

        for (const cand of ordinate) {
            if (nodi.length >= MAX_ETICHETTE_VISIBILI) break;
            const zSoglia = SOGLIA_ZOOM_ETICHETTE[cand.classe] ?? Infinity;
            if (z < zSoglia) continue;
            if (cand.x < minX || cand.x > maxX || cand.y < minY || cand.y > maxY) continue;
            if (nomiUsati.has(cand.nome)) continue;
            if (cand.lenSvg * pxPerUnita < cand.nome.length * 5.8) continue;

            let angolo = Math.atan2(cand.dy, cand.dx) * (180 / Math.PI);
            if (angolo > 90) angolo -= 180;
            if (angolo < -90) angolo += 180;

            const wPx = cand.nome.length * 7.2 + 20;
            const hPx = 22;
            const rad = angolo * (Math.PI / 180);
            const bw = Math.abs(Math.cos(rad)) * wPx + Math.abs(Math.sin(rad)) * hPx;
            const bh = Math.abs(Math.sin(rad)) * wPx + Math.abs(Math.cos(rad)) * hPx;
            const cxPx = (cand.x - minX) * pxPerUnita;
            const cyPx = (cand.y - minY) * pxPerUnita;
            const box = { x0: cxPx - bw / 2, x1: cxPx + bw / 2, y0: cyPx - bh / 2, y1: cyPx + bh / 2 };

            if (piazzati.some(b => !(box.x1 < b.x0 || box.x0 > b.x1 || box.y1 < b.y0 || box.y0 > b.y1))) {
                continue;
            }
            piazzati.push(box);
            nomiUsati.add(cand.nome);
            mostrati.add(cand);

            const op = interpolaLineare(z, zSoglia, zSoglia + 0.9, 0.35, 0.88);
            const txt = document.createElementNS(SVG_NS, 'text');
            txt.setAttribute('class', 'mappa-etichetta-strada');
            txt.setAttribute('x', '0');
            txt.setAttribute('y', '0');
            txt.setAttribute('opacity', op.toFixed(2));
            const posizione = `translate(${cand.x.toFixed(3)} ${cand.y.toFixed(3)}) rotate(${angolo.toFixed(1)})`;
            txt.setAttribute('transform', `${posizione} scale(${invScale.toFixed(5)})`);
            nomiStradeAdattabili.push([txt, posizione]);
            txt.textContent = cand.nome;
            nodi.push(txt);
        }
        stratoEtichette.replaceChildren(...nodi);
        nomiStradePrecedenti = mostrati;
    };

    /* Strade della vista: un gruppo per classe e un tracciato per comune. Lo stile cambia sui soli gruppi. */
    const comuniVista = new Map();
    const inCaricamento = new Set();
    let stratoVista = null;
    let livelliVista = null;
    let etichetteVista = [];
    let codaVista = [];
    let timerVista = 0;
    let timerNomi = 0;

    const programmaNomi = () => {
        timerNomi ||= setTimeout(() => {
            timerNomi = 0;
            if (!signal.aborted) aggiornaDettaglioStradalePerZoom();
        }, INTERVALLO_NOMI_MS);
    };

    const preparaPercorsi = fc => {
        const percorsi = { l: [], u: [], p: [] };
        const etichette = [];
        for (const feature of fc.features) {
            const d = generatorePathAttivo(feature);
            if (!d) continue;
            const classe = percorsi[feature.properties?.c] ? feature.properties.c : 'u';
            percorsi[classe].push(d);
            const nome = feature.properties?.n;
            if (!nome || !feature.geometry) continue;
            const linee = feature.geometry.type === 'LineString' ? [feature.geometry.coordinates]
                : feature.geometry.type === 'MultiLineString' ? feature.geometry.coordinates : [];
            const migliore = linee.map(linea => estraiSegmentoEtichetta(linea, proiezioneAttiva)).filter(Boolean)
                .reduce((a, b) => (a && a.lenSvg >= b.lenSvg ? a : b), null);
            if (migliore) etichette.push({ nome, classe, principale: false, ...migliore });
        }
        return { l: percorsi.l.join(' '), u: percorsi.u.join(' '), p: percorsi.p.join(' '), etichette };
    };

    const mostraComuneVista = (istat, dati) => {
        const nodi = [];
        for (const [livello, d] of [['l', dati.l], ['u', dati.u], ['pBordo', dati.p], ['p', dati.p]]) {
            if (!d) continue;
            const nodo = creaSvg('path', { d });
            livelliVista[livello].append(nodo);
            nodi.push(nodo);
        }
        comuniVista.set(istat, { nodi, etichette: dati.etichette });
        etichetteVista.push(...dati.etichette);
        programmaNomi();
    };

    /** Comuni nella fascia caricata, prima quelli inquadrati e poi i più vicini al centro. */
    const comuniInVista = () => {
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
    };

    const caricaComuneVista = async istat => {
        let fc = cacheStrade.get(istat);
        if (!fc) {
            const risposta = await fetchFn(`${URL_BASE_STRADE_COMUNE}/${encodeURIComponent(istat)}.json`,
                { headers: { Accept: 'application/json' }, signal });
            if (!risposta?.ok) return;
            fc = await risposta.json();
            if (!Array.isArray(fc?.features)) return;
        }
        // Un comune alla volta, lasciando spazio ai gesti tra uno e l’altro.
        await new Promise(resolve => setTimeout(resolve));
        if (!signal.aborted && !comuniVista.has(istat)) mostraComuneVista(istat, preparaPercorsi(fc));
    };

    const proseguiVista = () => {
        while (inCaricamento.size < CARICAMENTI_PARALLELI && codaVista.length) {
            const istat = codaVista.shift();
            inCaricamento.add(istat);
            caricaComuneVista(istat).catch(() => {}).finally(() => {
                inCaricamento.delete(istat);
                if (!signal.aborted) proseguiVista();
            });
        }
    };

    const aggiornaStradeVista = () => {
        if (signal.aborted) return;
        const richiesti = comuniInVista();
        codaVista = richiesti.filter(istat => !comuniVista.has(istat) && !inCaricamento.has(istat));
        if (comuniVista.size > MASSIMO_COMUNI_DISEGNATI) {
            // Chi è nella vista passa in fondo: si tolgono per primi i comuni non inquadrati da più tempo.
            for (const istat of richiesti.filter(codice => comuniVista.has(codice)).reverse()) {
                const voce = comuniVista.get(istat);
                comuniVista.delete(istat);
                comuniVista.set(istat, voce);
            }
            for (const [istat, voce] of comuniVista) {
                if (comuniVista.size <= MASSIMO_COMUNI_VISTA) break;
                voce.nodi.forEach(nodo => nodo.remove());
                comuniVista.delete(istat);
            }
            etichetteVista = [...comuniVista.values()].flatMap(voce => voce.etichette);
        }
        proseguiVista();
    };

    /** Anche durante il movimento, a intervalli regolari: le strade vicine arrivano prima di essere inquadrate. */
    const programmaStradeVista = () => {
        if (!livelliVista) return;
        timerVista ||= setTimeout(() => { timerVista = 0; aggiornaStradeVista(); }, INTERVALLO_VISTA_MS);
    };

    const avviaStradeVista = () => {
        stratoVista = document.getElementById('mappa-strato-strade-vista');
        if (!stratoVista || !fetchFn || livelliVista) return;
        livelliVista = Object.fromEntries([['l', 'strada-locale'], ['u', 'strada-urbana'],
            ['pBordo', 'strada-principale-bordo'], ['p', 'strada-principale']]
            .map(([livello, classe]) => [livello, creaSvg('g', { class: 'mappa-strada ' + classe })]));
        stratoVista.replaceChildren(...Object.values(livelliVista));
    };

    signal.addEventListener('abort', () => { clearTimeout(timerVista); clearTimeout(timerNomi); }, { once: true });

    const ottieniComuniStradeTarget = meta => {
        if (!meta?.codiceIstat) return [];
        const adiacenti = (meta.adiacenti || [])
            .map(chiave => metaPerChiave.get(chiave))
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
    };

    const aggiornaRitaglioStrade = (comuniTarget = []) => {
        if (!percorsoRitaglio) return;
        const validi = comuniTarget.filter(m => m?.pathD);
        const contenitoreRitaglio = percorsoRitaglio.parentElement;
        if (!validi.length) {
            percorsoRitaglio.setAttribute('d', '');
            if (contenitoreRitaglio?.replaceChildren) {
                contenitoreRitaglio.replaceChildren(percorsoRitaglio);
            }
            return;
        }
        if (contenitoreRitaglio?.replaceChildren) {
            percorsoRitaglio.setAttribute('d', validi[0].pathD);
            const extra = validi.slice(1).map(m => {
                const p = document.createElementNS(SVG_NS, 'path');
                p.setAttribute('class', 'mappa-percorso-ritaglio-adiacente');
                p.setAttribute('clip-rule', 'evenodd');
                p.setAttribute('d', m.pathD);
                return p;
            });
            contenitoreRitaglio.replaceChildren(percorsoRitaglio, ...extra);
        } else {
            percorsoRitaglio.setAttribute('d', validi.map(m => m.pathD).join(' '));
        }
    };

    const pulisciDettaglioStradale = () => {
        richiestaStradeId++;
        stradeAbortController?.abort?.();
        stradeAbortController = null;
        etichetteCandidate = [];
        livelliStrade = null;
        stratoStrade?.removeAttribute?.('data-comune-istat');
        stratoStrade?.removeAttribute?.('data-comuni-strade-istat');
        stratoStrade?.replaceChildren?.();
        stratoEtichette?.replaceChildren?.();
        stratoConfineAttivo?.replaceChildren?.();
        aggiornaRitaglioStrade([]);
        svg?.classList?.remove?.('mappa-con-selezione');
        impostaStatoStrade(null);
    };

    const renderStradeComuni = (metaPrincipale, caricati) => {
        if (!stratoStrade || !generatorePathAttivo || !proiezioneAttiva) return;
        const percorsiPerClasse = { l: [], u: [], p: [] };
        const nuoveEtichette = [];

        for (const voce of caricati) {
            const features = Array.isArray(voce?.fc?.features) ? voce.fc.features : [];
            const isPrincipale = Boolean(voce?.principale);
            for (const feature of features) {
                const d = generatorePathAttivo(feature);
                if (!d) continue;
                const classe = feature?.properties?.c || 'u';
                const nome = feature?.properties?.n || '';
                (percorsiPerClasse[classe] || percorsiPerClasse.u).push(d);

                if (nome && feature.geometry) {
                    const listeCoords = feature.geometry.type === 'LineString'
                        ? [feature.geometry.coordinates]
                        : feature.geometry.type === 'MultiLineString'
                            ? feature.geometry.coordinates
                            : [];
                    let migliorSeg = null;
                    for (const coords of listeCoords) {
                        const seg = estraiSegmentoEtichetta(coords, proiezioneAttiva);
                        if (seg && (!migliorSeg || seg.lenSvg > migliorSeg.lenSvg)) {
                            migliorSeg = seg;
                        }
                    }
                    if (migliorSeg) {
                        nuoveEtichette.push({ nome, classe, principale: isPrincipale, ...migliorSeg });
                    }
                }
            }
        }

        const nodiStrati = [];
        const nuoviLivelli = { l: null, u: null, pBordo: null, p: null };
        const creaPathClasse = (classeCss, codiceClasse, dUnione) => {
            const p = document.createElementNS(SVG_NS, 'path');
            p.setAttribute('class', `mappa-strada ${classeCss}`);
            p.setAttribute('data-classe-strada', codiceClasse);
            p.setAttribute('d', dUnione);
            nodiStrati.push(p);
            return p;
        };

        if (percorsiPerClasse.l.length) {
            nuoviLivelli.l = creaPathClasse('strada-locale', 'l', percorsiPerClasse.l.join(' '));
        }
        if (percorsiPerClasse.u.length) {
            nuoviLivelli.u = creaPathClasse('strada-urbana', 'u', percorsiPerClasse.u.join(' '));
        }
        if (percorsiPerClasse.p.length) {
            const dPrincipali = percorsiPerClasse.p.join(' ');
            nuoviLivelli.pBordo = creaPathClasse('strada-principale-bordo', 'p-bordo', dPrincipali);
            nuoviLivelli.p = creaPathClasse('strada-principale', 'p', dPrincipali);
        }

        livelliStrade = nuoviLivelli;
        stratoStrade.setAttribute('data-comune-istat', metaPrincipale.codiceIstat);
        stratoStrade.setAttribute('data-comuni-strade-istat', caricati.map(c => c.meta.codiceIstat).join(','));
        stratoStrade.replaceChildren(...nodiStrati);
        etichetteCandidate = nuoveEtichette;
        aggiornaDettaglioStradalePerZoom();
        impostaStatoStrade(nodiStrati.length ? null : `Nessun tratto stradale censito nel territorio di ${metaPrincipale.nome}.`);
    };

    const caricaStradeComune = async (meta, comuniTarget = [meta]) => {
        if (!stratoStrade || !meta?.codiceIstat) return;
        const target = comuniTarget.length ? comuniTarget : [meta];
        const mioToken = ++richiestaStradeId;
        stradeAbortController?.abort?.();
        const mioAbortController = typeof AbortController === 'function' ? new AbortController() : null;
        stradeAbortController = mioAbortController;
        etichetteCandidate = [];
        livelliStrade = null;
        stratoStrade.removeAttribute?.('data-comune-istat');
        stratoStrade.removeAttribute?.('data-comuni-strade-istat');
        stratoStrade.replaceChildren();
        stratoEtichette?.replaceChildren?.();

        const tuttiInCache = target.every(m => cacheStrade.has(m.codiceIstat));
        if (tuttiInCache) {
            renderStradeComuni(
                meta,
                target.map((m, idx) => ({ meta: m, fc: cacheStrade.get(m.codiceIstat), principale: idx === 0 }))
            );
            return;
        }
        if (!fetchFn) {
            if (cacheStrade.has(meta.codiceIstat)) {
                const caricati = target
                    .map((m, idx) => ({ meta: m, fc: cacheStrade.get(m.codiceIstat), principale: idx === 0 }))
                    .filter(voce => Boolean(voce.fc));
                renderStradeComuni(meta, caricati);
                return;
            }
            impostaStatoStrade(`Rete stradale di ${meta.nome} non disponibile; confini ed erogatori restano attivi.`, true);
            return;
        }

        impostaStatoStrade(
            target.length > 1
                ? `Caricamento rete stradale di ${meta.nome} e comuni adiacenti…`
                : `Caricamento rete stradale di ${meta.nome}…`
        );

        const esiti = await Promise.all(target.map(async (m, idx) => {
            if (cacheStrade.has(m.codiceIstat)) {
                return { meta: m, fc: cacheStrade.get(m.codiceIstat), principale: idx === 0, ok: true };
            }
            const url = `${URL_BASE_STRADE_COMUNE}/${encodeURIComponent(m.codiceIstat)}.json`;
            const opzioni = mioAbortController?.signal
                ? { headers: { Accept: 'application/json' }, signal: mioAbortController.signal }
                : { headers: { Accept: 'application/json' } };
            try {
                const risp = await fetchFn(url, opzioni);
                if (mioToken !== richiestaStradeId || comuneSelezionato !== meta.chiave) {
                    return { meta: m, fc: null, principale: idx === 0, ok: false, aborted: true };
                }
                if (!risp?.ok) throw new Error('HTTP ' + (risp?.status ?? 'errore'));
                const fc = await risp.json();
                if (mioToken !== richiestaStradeId || comuneSelezionato !== meta.chiave) {
                    return { meta: m, fc: null, principale: idx === 0, ok: false, aborted: true };
                }
                if (!fc || fc.type !== 'FeatureCollection' || !Array.isArray(fc.features)) {
                    throw new Error('GeoJSON stradale non valido');
                }
                cacheStrade.set(m.codiceIstat, fc);
                return { meta: m, fc, principale: idx === 0, ok: true };
            } catch (err) {
                return { meta: m, fc: null, principale: idx === 0, ok: false, aborted: err?.name === 'AbortError' };
            }
        }));

        if (mioToken !== richiestaStradeId || comuneSelezionato !== meta.chiave) return;
        if (!esiti[0]?.ok) {
            if (esiti[0]?.aborted) return;
            impostaStatoStrade(`Rete stradale di ${meta.nome} non disponibile al momento; confini ed erogatori restano attivi.`, true);
            return;
        }
        renderStradeComuni(meta, esiti.filter(e => e.ok && e.fc));
    };

    const aggiornaStatoVisualeSelezione = () => {
        for (const [chiave, pathEl] of poligoniPerChiave) {
            const selezionato = chiave === comuneSelezionato;
            pathEl.setAttribute('aria-pressed', selezionato ? 'true' : 'false');
            pathEl.classList?.toggle?.('comune-selezionato', selezionato);
        }
        for (const [chiave, btn] of bottoniElenco) {
            btn.setAttribute('aria-pressed', chiave === (comuneSelezionato ?? '') ? 'true' : 'false');
        }
        if (filtroAttivoEl) {
            if (!comuneSelezionato) {
                filtroAttivoEl.hidden = true;
                filtroAttivoEl.replaceChildren();
            } else {
                const voce = riepilogo.mappaPerChiave.get(comuneSelezionato);
                const meta = metaPerChiave.get(comuneSelezionato);
                const infoComune = voce || meta;
                const label = infoComune ? `${infoComune.nome}${infoComune.territorio ? ' · ' + infoComune.territorio : ''}` : comuneSelezionato;
                const dettaglio = voce
                    ? `${voce.isRichiesta ? 'Stesso comune' : 'Comune limitrofo'} · ${descriviConteggiVoce(voce)}`
                    : '0 erogatori locali compatibili';
                const testi = elementoHtml('span', `Filtro attivo su ${label} (${dettaglio}).`);
                const resetBtn = elementoHtml('button', 'Mostra tutti i candidati', 'btn btn-secondary btn-sm');
                resetBtn.type = 'button';
                resetBtn.addEventListener('click', () => selezionaComune(null));
                filtroAttivoEl.replaceChildren(testi, resetBtn);
                filtroAttivoEl.hidden = false;
            }
        }
    };

    const selezionaComune = (chiave, opzioni = true) => {
        const opts = typeof opzioni === 'boolean' ? { notifica: opzioni } : (opzioni || {});
        const notifica = opts.notifica !== false;
        const ripristinaVista = opts.ripristinaVista !== false;
        const normalizzata = chiave ? normalizzaChiaveComune(chiave) : null;
        comuneSelezionato = normalizzata && comuneSelezionato === normalizzata ? null : normalizzata;
        aggiornaStatoVisualeSelezione();

        if (!comuneSelezionato) {
            pulisciDettaglioStradale();
            if (ripristinaVista && poligoniPerChiave.size) {
                vaiA(riepilogo.localiTotali > 0 || viewBoxZona.width < VIEWBOX_COMPLETO.width ? viewBoxZona : VIEWBOX_COMPLETO, 'zona');
            }
        } else {
            const meta = metaPerChiave.get(comuneSelezionato);
            const comuniTarget = meta ? ottieniComuniStradeTarget(meta) : [];
            aggiornaRitaglioStrade(comuniTarget);
            if (meta?.pathD) {
                if (stratoConfineAttivo) {
                    const bordo = document.createElementNS(SVG_NS, 'path');
                    bordo.setAttribute('class', 'mappa-confine-evidenziato');
                    bordo.setAttribute('d', meta.pathD);
                    stratoConfineAttivo.replaceChildren(bordo);
                }
                svg?.classList?.add?.('mappa-con-selezione');
            }
            if (meta?.bounds) {
                vaiA(calcolaViewBoxComune(meta.bounds), '');
            }
            if (meta?.codiceIstat && !livelliVista) {
                void caricaStradeComune(meta, comuniTarget);
            }
        }

        if (notifica) onSelezionaComune(comuneSelezionato);
    };

    const mostraTooltip = voceOmeta => {
        if (!tooltip || !voceOmeta) return;
        const isVoce = Array.isArray(voceOmeta.locali);
        if (!isVoce) {
            tooltip.textContent = `${voceOmeta.nome}: nessun erogatore compatibile`;
        } else {
            tooltip.textContent = `${voceOmeta.nome}: ${descriviConteggiVoce(voceOmeta)}`;
        }
        tooltip.hidden = false;
    };

    const costruisciElencoTastiera = () => {
        if (!elencoComuniEl) return;
        bottoniElenco.clear();
        const pulsanti = [];

        const btnTutti = elementoHtml('button', null, 'mappa-comune-btn');
        btnTutti.type = 'button';
        btnTutti.dataset.comuneChiave = '';
        btnTutti.append(
            elementoHtml('span', 'Tutti', 'mappa-comune-titolo'),
            elementoHtml('span', String(candidati.length), 'mappa-comune-numero')
        );
        btnTutti.addEventListener('click', () => selezionaComune(null));
        bottoniElenco.set('', btnTutti);
        pulsanti.push(btnTutti);

        for (const voce of riepilogo.comuniRilevanti) {
            const btn = elementoHtml('button', null, 'mappa-comune-btn');
            btn.type = 'button';
            btn.dataset.comuneChiave = voce.chiave;
            const info = classificaComuneSuMappa(voce);
            const titolo = [
                voce.nome,
                voce.territorio ? voce.territorio : '',
                voce.isRichiesta ? 'Comune della richiesta' : 'Comune limitrofo'
            ].filter(Boolean).join(' · ');
            const dettaglio = `${info.haConfermato ? 'Disponibilità confermata · ' : ''}${descriviConteggiVoce(voce)}`;
            btn.append(
                elementoHtml('span', voce.nome, 'mappa-comune-titolo'),
                elementoHtml('span', String(voce.locali.length), 'mappa-comune-numero')
            );
            btn.setAttribute('aria-label', `${titolo} · ${dettaglio}`);
            btn.addEventListener('click', () => selezionaComune(voce.chiave));
            bottoniElenco.set(voce.chiave, btn);
            pulsanti.push(btn);
        }

        elencoComuniEl.onkeydown = event => {
            if (!['ArrowDown', 'ArrowUp', 'Home', 'End', 'Escape'].includes(event.key)) return;
            if (event.key === 'Escape') {
                selezionaComune(null);
                return;
            }
            const lista = Array.from(elencoComuniEl.querySelectorAll('button'));
            const corrente = lista.indexOf(document.activeElement);
            if (corrente < 0 || !lista.length) return;
            event.preventDefault();
            let prossimo = corrente;
            if (event.key === 'ArrowDown') prossimo = (corrente + 1) % lista.length;
            else if (event.key === 'ArrowUp') prossimo = (corrente - 1 + lista.length) % lista.length;
            else if (event.key === 'Home') prossimo = 0;
            else if (event.key === 'End') prossimo = lista.length - 1;
            lista[prossimo]?.focus?.();
        };

        elencoComuniEl.replaceChildren(...pulsanti);
        aggiornaStatoVisualeSelezione();
    };

    let fotogramma = 0;
    const disegna = () => {
        fotogramma = 0;
        if (signal.aborted) return;
        const { scale } = metricaViewportSvg(svg, viewBoxCorrente);
        svg.setAttribute('viewBox', formatViewBox(viewBoxCorrente));
        if (scale !== scalaDisegnata) {
            scalaDisegnata = scale;
            adattaMisure(scale);
            aggiornaLivelli(calcolaZoomMappa(scale));
        }
        programmaNomi();
        programmaStradeVista();
    };

    const applicaViewBox = (vb, attivaAzione) => {
        viewBoxCorrente = vincolaViewBox(vb);
        if (controlli) {
            for (const b of controlli.querySelectorAll('[data-mappa-azione="zona"], [data-mappa-azione="regione"]')) {
                b.setAttribute('aria-pressed', b.dataset.mappaAzione === attivaAzione ? 'true' : 'false');
            }
        }
        if (svg && typeof requestAnimationFrame === 'function') {
            // Più eventi nello stesso fotogramma producono un solo disegno.
            fotogramma ||= requestAnimationFrame(disegna);
            return;
        }
        svg?.setAttribute('viewBox', formatViewBox(viewBoxCorrente));
        aggiornaDettaglioStradalePerZoom();
        programmaStradeVista();
    };

    /** Sposta la vista con un movimento breve; subito, se il movimento è ridotto o non disponibile. */
    let animazione = 0;
    const vaiA = (vb, azione) => {
        const ridotto = typeof matchMedia !== 'function' || matchMedia('(prefers-reduced-motion: reduce)').matches;
        if (typeof requestAnimationFrame !== 'function' || ridotto || !metaPerChiave.size) return applicaViewBox(vb, azione);
        const arrivo = vincolaViewBox(vb);
        const partenza = { ...viewBoxCorrente };
        fermaMovimento();
        const mia = animazione;
        let inizio;
        const passo = ora => {
            if (mia !== animazione || signal.aborted) return;
            inizio ??= ora;
            const t = Math.min(1, (ora - inizio) / 420);
            const e = 1 - (1 - t) ** 4;
            applicaViewBox(Object.fromEntries(['x', 'y', 'width', 'height']
                .map(k => [k, partenza[k] + (arrivo[k] - partenza[k]) * e])), azione);
            if (t < 1) requestAnimationFrame(passo);
        };
        requestAnimationFrame(passo);
    };

    /** La rotellina sposta un obiettivo e la mappa lo raggiunge gradualmente, senza scatti tra un colpo e l’altro. */
    let obiettivo = null;
    const seguiObiettivo = vb => {
        const ridotto = typeof matchMedia !== 'function' || matchMedia('(prefers-reduced-motion: reduce)').matches;
        if (typeof requestAnimationFrame !== 'function' || ridotto) return applicaViewBox(vb, '');
        const giaInCorso = obiettivo !== null;
        obiettivo = vb;
        if (giaInCorso) return;
        const mia = ++animazione;
        let precedente;
        const passo = ora => {
            if (mia !== animazione || signal.aborted) {
                if (mia === animazione) obiettivo = null;
                return;
            }
            const quota = 1 - Math.exp(-Math.min(50, ora - (precedente ?? ora - 16)) / 55);
            precedente = ora;
            const arrivo = obiettivo;
            const vicino = Math.abs(arrivo.width / viewBoxCorrente.width - 1) < 0.001;
            applicaViewBox(vicino ? arrivo : Object.fromEntries(['x', 'y', 'width', 'height']
                .map(k => [k, viewBoxCorrente[k] + (arrivo[k] - viewBoxCorrente[k]) * quota])), '');
            if (vicino) obiettivo = null;
            else requestAnimationFrame(passo);
        };
        requestAnimationFrame(passo);
    };

    /** Un gesto nuovo interrompe qualsiasi movimento in corso. */
    const fermaMovimento = () => {
        animazione++;
        obiettivo = null;
    };

    const evidenziaComune = chiave => {
        for (const [codice, nodo] of poligoniPerChiave) nodo.classList?.toggle?.('comune-indicato', codice === chiave);
    };

    const scalaViewBox = (fattore, clientX, clientY) => {
        if (Number.isFinite(clientX) && Number.isFinite(clientY) && svg) {
            const partenza = obiettivo ?? viewBoxCorrente;
            const ancora = puntoClientInSvg(svg, clientX, clientY, partenza);
            seguiObiettivo(calcolaViewBoxZoomSuPunto(svg, partenza.width * fattore, clientX, clientY, ancora, partenza));
            return;
        }
        const nuovaLarghezza = viewBoxCorrente.width * fattore;
        const w = Math.min(VIEWBOX_COMPLETO.width, Math.max(LARGHEZZA_MIN_VIEWBOX, nuovaLarghezza));
        const h = w * RAPPORTO_ASPETTO;
        const cx = viewBoxCorrente.x + viewBoxCorrente.width / 2;
        const cy = viewBoxCorrente.y + viewBoxCorrente.height / 2;
        vaiA({ x: cx - w / 2, y: cy - h / 2, width: w, height: h }, '');
    };

    const collegaInterazionePuntatore = () => {
        if (!svg) return;
        const puntatori = new Map();
        let statoGesto = null;
        let mossoNelGesto = false;

        const distanzaPuntatori = () => {
            const [a, b] = Array.from(puntatori.values());
            return {
                dist: Math.hypot(b.clientX - a.clientX, b.clientY - a.clientY),
                cx: (a.clientX + b.clientX) / 2,
                cy: (a.clientY + b.clientY) / 2
            };
        };

        const avviaPinch = () => {
            const { dist, cx, cy } = distanzaPuntatori();
            if (dist <= 0) return;
            mossoNelGesto = true;
            svg.classList?.add?.('mappa-trascinamento');
            statoGesto = {
                tipo: 'pinch',
                distanzaIniziale: dist,
                viewBoxIniziale: { ...viewBoxCorrente },
                ancoraSvg: puntoClientInSvg(svg, cx, cy, viewBoxCorrente)
            };
        };

        svg.addEventListener('wheel', event => {
            event.preventDefault();
            const moltiplicatore = event.deltaMode === 1 ? 32 : event.deltaMode === 2 ? 300 : 1;
            const delta = Math.max(-240, Math.min(240, (event.deltaY || 0) * moltiplicatore));
            if (!delta) return;
            const fattore = Math.exp(delta * (event.ctrlKey ? 0.008 : 0.0022));
            scalaViewBox(fattore, event.clientX, event.clientY);
        }, { passive: false, signal });

        svg.addEventListener('pointerdown', event => {
            if (event.pointerType === 'mouse' && event.button !== 0) return;
            fermaMovimento();
            ignoraClickDopoTrascinamento = false;
            puntatori.set(event.pointerId, { clientX: event.clientX, clientY: event.clientY });
            if (puntatori.size === 1) {
                mossoNelGesto = false;
                statoGesto = {
                    tipo: 'pan',
                    clientX: event.clientX,
                    clientY: event.clientY,
                    soglia: sogliaTrascinamento(event.pointerType),
                    viewBoxIniziale: { ...viewBoxCorrente }
                };
            } else if (puntatori.size === 2) {
                try { svg.setPointerCapture?.(event.pointerId); } catch {}
                avviaPinch();
            }
        }, { signal });

        svg.addEventListener('pointermove', event => {
            if (!puntatori.has(event.pointerId)) return;
            puntatori.set(event.pointerId, { clientX: event.clientX, clientY: event.clientY });
            if (puntatori.size >= 2) {
                if (statoGesto?.tipo !== 'pinch') {
                    avviaPinch();
                    return;
                }
                const { dist, cx, cy } = distanzaPuntatori();
                if (dist <= 0 || statoGesto.distanzaIniziale <= 0) return;
                const nuovaLarghezza = statoGesto.viewBoxIniziale.width * (statoGesto.distanzaIniziale / dist);
                applicaViewBox(
                    calcolaViewBoxZoomSuPunto(svg, nuovaLarghezza, cx, cy, statoGesto.ancoraSvg, statoGesto.viewBoxIniziale),
                    ''
                );
                return;
            }
            if (statoGesto?.tipo === 'pan') {
                const dx = event.clientX - statoGesto.clientX;
                const dy = event.clientY - statoGesto.clientY;
                if (!mossoNelGesto) {
                    if (Math.hypot(dx, dy) < (statoGesto.soglia ?? SOGLIA_TRASCINAMENTO_PX)) return;
                    mossoNelGesto = true;
                    svg.classList?.add?.('mappa-trascinamento');
                    try { svg.setPointerCapture?.(event.pointerId); } catch {}
                }
                const m = metricaViewportSvg(svg, statoGesto.viewBoxIniziale);
                applicaViewBox({
                    x: statoGesto.viewBoxIniziale.x - dx / m.scale,
                    y: statoGesto.viewBoxIniziale.y - dy / m.scale,
                    width: statoGesto.viewBoxIniziale.width,
                    height: statoGesto.viewBoxIniziale.height
                }, '');
            }
        }, { signal });

        const terminaPuntatore = event => {
            if (!puntatori.has(event.pointerId)) return;
            puntatori.delete(event.pointerId);
            if (puntatori.size === 1) {
                const [rimasto] = puntatori.values();
                statoGesto = {
                    tipo: 'pan',
                    clientX: rimasto.clientX,
                    clientY: rimasto.clientY,
                    viewBoxIniziale: { ...viewBoxCorrente }
                };
                return;
            }
            if (puntatori.size === 0) {
                svg.classList?.remove?.('mappa-trascinamento');
                if (mossoNelGesto) ignoraClickDopoTrascinamento = true;
                mossoNelGesto = false;
                statoGesto = null;
            }
        };

        svg.addEventListener('pointerup', terminaPuntatore, { signal });
        svg.addEventListener('pointercancel', terminaPuntatore, { signal });
        svg.addEventListener('lostpointercapture', terminaPuntatore, { signal });
        svg.addEventListener('click', () => { ignoraClickDopoTrascinamento = false; }, { signal });
    };

    costruisciElencoTastiera();

    if (controlli) {
        for (const btn of controlli.querySelectorAll('button[data-mappa-azione]')) {
            btn.addEventListener('click', () => {
                const azione = btn.dataset.mappaAzione;
                if (azione === 'zona') vaiA(viewBoxZona, 'zona');
                else if (azione === 'regione') {
                    if (comuneSelezionato) selezionaComune(null, { ripristinaVista: false });
                    else pulisciDettaglioStradale();
                    vaiA(VIEWBOX_COMPLETO, 'regione');
                }
                else if (azione === 'zoom-in') scalaViewBox(0.72);
                else if (azione === 'zoom-out') scalaViewBox(1.38);
            }, { signal });
        }
    }
    collegaInterazionePuntatore();

    if (!svg || !stratoComuni || !stratoEvidenza || !fetchFn) {
        if (quadro) quadro.hidden = true;
        if (controlli) controlli.hidden = true;
        if (erroreEl) {
            erroreEl.textContent = 'La cartografia non è disponibile al momento. L’elenco territoriale e le opzioni di coordinamento restano utilizzabili qui sotto.';
            erroreEl.hidden = false;
        }
        return { selezionaComune, evidenziaComune, getStato: () => riepilogo };
    }

    try {
        const risposta = await fetchFn(URL_CONFINI_CAMPANIA, { headers: { Accept: 'application/json' } });
        if (!risposta?.ok) {
            throw new Error('HTTP ' + (risposta?.status ?? 'errore'));
        }
        const geojson = await risposta.json();
        if (!geojson || geojson.type !== 'FeatureCollection' || !Array.isArray(geojson.features)) {
            throw new Error('GeoJSON non valido');
        }

        const proiezione = geoMercator().fitExtent(
            [[16, 16], [VIEWBOX_COMPLETO.width - 16, VIEWBOX_COMPLETO.height - 16]],
            geojson
        );
        const generatorePath = geoPath(proiezione);
        proiezioneAttiva = proiezione;
        generatorePathAttivo = generatorePath;

        const basePaths = [];
        const evidenzaPaths = [];
        const boundsEvidenza = [];
        const mappaAdiacenze = calcolaAdiacenzeComuni(geojson);
        poligoniPerChiave.clear();
        metaPerChiave.clear();

        for (const feature of geojson.features) {
            const props = feature?.properties || {};
            const chiave = normalizzaChiaveComune(props.codiceCatalogo || props.codiceIstat);
            const territorio = formattaTerritorio(props);
            const nomeComune = props.nome || chiave;
            const voce = riepilogo.mappaPerChiave.get(chiave);
            if (voce) {
                voce.nome = nomeComune || voce.nome;
                voce.codiceIstat = props.codiceIstat || voce.codiceIstat;
                voce.territorio = territorio || voce.territorio;
            }
            const d = generatorePath(feature);
            if (!d) continue;
            const bounds = generatorePath.bounds(feature);
            const meta = {
                chiave,
                codiceIstat: props.codiceIstat || chiave,
                nome: nomeComune,
                territorio,
                bounds,
                pathD: d,
                centro: centroMaggiore(generatorePath, feature),
                adiacenti: mappaAdiacenze.get(chiave) || []
            };
            metaPerChiave.set(chiave, meta);

            const pathEl = document.createElementNS(SVG_NS, 'path');
            pathEl.setAttribute('d', d);
            pathEl.setAttribute('data-codice-istat', props.codiceIstat || '');
            pathEl.setAttribute('data-codice-catalogo', chiave);

            if (!voce) {
                pathEl.setAttribute('class', 'comune-forma');
                pathEl.setAttribute('aria-hidden', 'true');
                pathEl.addEventListener('click', () => {
                    if (ignoraClickDopoTrascinamento) {
                        ignoraClickDopoTrascinamento = false;
                        return;
                    }
                    mostraTooltip(meta);
                    selezionaComune(chiave);
                });
                pathEl.addEventListener('pointerenter', event => { if (event.pointerType === 'mouse') mostraTooltip(meta); });
                poligoniPerChiave.set(chiave, pathEl);
                basePaths.push(pathEl);
            } else {
                const info = classificaComuneSuMappa(voce);
                pathEl.setAttribute('class', info.classeCss);
                pathEl.setAttribute('tabindex', '0');
                pathEl.setAttribute('role', 'button');
                pathEl.setAttribute('aria-pressed', 'false');
                pathEl.setAttribute(
                    'aria-label',
                    `${voce.nome}${voce.territorio ? ', ' + voce.territorio : ''} · ${info.statoTesto} · ${descriviConteggiVoce(voce)}`
                );
                pathEl.addEventListener('click', () => {
                    if (ignoraClickDopoTrascinamento) {
                        ignoraClickDopoTrascinamento = false;
                        return;
                    }
                    mostraTooltip(voce);
                    selezionaComune(voce.chiave);
                });
                pathEl.addEventListener('keydown', event => {
                    if (event.key === 'Enter' || event.key === ' ') {
                        event.preventDefault();
                        mostraTooltip(voce);
                        selezionaComune(voce.chiave);
                    } else if (event.key === 'Escape') {
                        event.preventDefault();
                        selezionaComune(null);
                    }
                });
                pathEl.addEventListener('pointerenter', event => { if (event.pointerType === 'mouse') mostraTooltip(voce); });
                pathEl.addEventListener('focus', () => mostraTooltip(voce));
                poligoniPerChiave.set(voce.chiave, pathEl);
                evidenzaPaths.push(pathEl);
                boundsEvidenza.push(bounds);
            }
        }

        if (stratoCosta || stratoProvince) {
            const confini = calcolaConfini(geojson);
            const costa = generatorePath(confini.esterni);
            stratoCosta?.replaceChildren(...['costa-larga', 'costa-media', 'costa-linea']
                .map(classe => creaSvg('path', { class: 'mappa-costa ' + classe, d: costa })));
            stratoProvince?.replaceChildren(creaSvg('path', { class: 'mappa-provincia', d: generatorePath(confini.province) }));
        }
        stratoComuni.replaceChildren(...basePaths);
        stratoEvidenza.replaceChildren(...evidenzaPaths);
        costruisciElencoTastiera();

        avviaStradeVista();
        viewBoxZona = calcolaViewBoxZona(boundsEvidenza);
        applicaViewBox(boundsEvidenza.length ? viewBoxZona : VIEWBOX_COMPLETO, boundsEvidenza.length ? 'zona' : 'regione');
        if (quadro) quadro.hidden = false;
        if (controlli) controlli.hidden = false;
        collegaSchermoIntero(sezione, document.getElementById('mappa-toggle-schermo-intero'),
            document.getElementById('mappa-dialogo'), signal);
        if (erroreEl) {
            erroreEl.hidden = true;
            erroreEl.textContent = '';
        }
        if (descrizioneSr) {
            descrizioneSr.textContent = `Mappa dei ${geojson.features.length} comuni campani. Evidenziati ${evidenzaPaths.length} comuni per questa richiesta.`;
        }
    } catch {
        if (quadro) quadro.hidden = true;
        if (controlli) controlli.hidden = true;
        if (erroreEl) {
            erroreEl.textContent = 'La cartografia non è disponibile al momento. L’elenco territoriale e le opzioni di coordinamento restano utilizzabili qui sotto.';
            erroreEl.hidden = false;
        }
    }

    return { selezionaComune, evidenziaComune, getStato: () => riepilogo };
}
