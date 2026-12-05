import { geoMercator, geoPath } from './vendor/d3-geo.js';
import { elSvg } from './dom.js';
import {
    calcolaAdiacenzeComuni, calcolaConfini, classificaComuneSuMappa, descriviConteggiVoce, formattaTerritorio,
    normalizzaChiaveComune
} from './mappa-dati.js';
import { mostraTooltip, selezionaComune } from './mappa-elenco.js';
import { raggruppaSedi } from './mappa-sedi.js';
import { centroMaggiore, VIEWBOX_COMPLETO } from './mappa-vista.js';

/** Proiezione di Mercatore adattata alla vista completa, con un margine di 16 unità per lato. */
function impostaProiezione(mappa, geojson) {
    const proiezione = geoMercator().fitExtent(
        [[16, 16], [VIEWBOX_COMPLETO.width - 16, VIEWBOX_COMPLETO.height - 16]],
        geojson
    );
    mappa.stato.proiezione = proiezione;
    mappa.stato.generatore = geoPath(proiezione);
    return mappa.stato.generatore;
}

/** Nome, codice ISTAT e territorio della cartografia hanno la precedenza su quelli dei candidati. */
function completaVoce(voce, props, nome, territorio) {
    if (!voce) return;
    voce.nome = nome || voce.nome;
    voce.codiceIstat = props.codiceIstat || voce.codiceIstat;
    voce.territorio = territorio || voce.territorio;
}

/** Clic e passaggio del mouse; un clic che chiude un trascinamento non seleziona il comune. */
function collegaPuntatore(mappa, pathEl, chiave, info) {
    pathEl.addEventListener('click', () => {
        if (mappa.stato.ignoraClick) {
            mappa.stato.ignoraClick = false;
            return;
        }
        mostraTooltip(mappa, info);
        selezionaComune(mappa, chiave);
    });
    pathEl.addEventListener('pointerenter', event => { if (event.pointerType === 'mouse') mostraTooltip(mappa, info); });
}

/** Un comune con erogatori compatibili è un pulsante: Invio o Spazio lo selezionano, Esc toglie la selezione. */
function rendiSelezionabile(mappa, pathEl, voce) {
    const info = classificaComuneSuMappa(voce);
    pathEl.setAttribute('class', info.classeCss);
    pathEl.setAttribute('tabindex', '0');
    pathEl.setAttribute('role', 'button');
    pathEl.setAttribute('aria-pressed', 'false');
    pathEl.setAttribute('aria-label',
        `${voce.nome}${voce.territorio ? ', ' + voce.territorio : ''} · ${info.statoTesto} · ${descriviConteggiVoce(voce)}`);
    pathEl.addEventListener('keydown', event => {
        if (event.key === 'Enter' || event.key === ' ') {
            event.preventDefault();
            mostraTooltip(mappa, voce);
            selezionaComune(mappa, voce.chiave);
        } else if (event.key === 'Escape') {
            event.preventDefault();
            selezionaComune(mappa, null);
        }
    });
    pathEl.addEventListener('focus', () => mostraTooltip(mappa, voce));
}

/**
 * Proietta i confini dei comuni e ne prepara i tracciati: i comuni della richiesta vanno nello strato evidenziato,
 * gli altri nella base. Riempie metaPerChiave e poligoniPerChiave della mappa.
 *
 * @returns {{ basePaths: Element[], evidenzaPaths: Element[], boundsEvidenza: number[][][] }}
 */
export function disegnaComuni(mappa, geojson) {
    const generatore = impostaProiezione(mappa, geojson);
    const { metaPerChiave, poligoniPerChiave, riepilogo } = mappa;
    const adiacenze = calcolaAdiacenzeComuni(geojson);
    const basePaths = [];
    const evidenzaPaths = [];
    const boundsEvidenza = [];
    poligoniPerChiave.clear();
    metaPerChiave.clear();
    for (const feature of geojson.features) {
        const props = feature?.properties || {};
        const chiave = normalizzaChiaveComune(props.codiceCatalogo || props.codiceIstat);
        const territorio = formattaTerritorio(props);
        const nome = props.nome || chiave;
        const voce = riepilogo.mappaPerChiave.get(chiave);
        completaVoce(voce, props, nome, territorio);
        const d = generatore(feature);
        if (!d) continue;
        const bounds = generatore.bounds(feature);
        const meta = {
            chiave, codiceIstat: props.codiceIstat || chiave, nome, territorio, bounds, pathD: d,
            centro: centroMaggiore(generatore, feature), adiacenti: adiacenze.get(chiave) || []
        };
        metaPerChiave.set(chiave, meta);
        const pathEl = elSvg('path', { d, 'data-codice-istat': props.codiceIstat || '', 'data-codice-catalogo': chiave });
        collegaPuntatore(mappa, pathEl, chiave, voce || meta);
        poligoniPerChiave.set(chiave, pathEl);
        if (voce) {
            rendiSelezionabile(mappa, pathEl, voce);
            evidenzaPaths.push(pathEl);
            boundsEvidenza.push(bounds);
        } else {
            pathEl.setAttribute('class', 'comune-forma');
            pathEl.setAttribute('aria-hidden', 'true');
            basePaths.push(pathEl);
        }
    }
    return { basePaths, evidenzaPaths, boundsEvidenza };
}

/** Costa, in tre tratti sovrapposti, e confini tra province. */
export function disegnaConfini(mappa, geojson) {
    const { dom: { costa, province }, stato: { generatore } } = mappa;
    if (!costa && !province) return;
    const confini = calcolaConfini(geojson);
    const dCosta = generatore(confini.esterni);
    costa?.replaceChildren(...['costa-larga', 'costa-media', 'costa-linea']
        .map(classe => elSvg('path', { class: 'mappa-costa ' + classe, d: dCosta })));
    province?.replaceChildren(elSvg('path', { class: 'mappa-provincia', d: generatore(confini.province) }));
}

/** Sedi di OPT, municipi e Banco, con il punto proiettato; senza coordinate valide una sede resta fuori dalla mappa. */
export function collocaSedi(mappa, municipi, posizioniOpt) {
    const { candidati, contatti, metaPerChiave, stato } = mappa;
    stato.sedi = raggruppaSedi({ candidati, contatti, posizioniOpt, municipi, comune: chiave => metaPerChiave.get(chiave) });
    for (const sede of stato.sedi) {
        const punto = sede.lonLat ? stato.proiezione(sede.lonLat) : null;
        sede.punto = punto && punto.every(Number.isFinite) ? punto : null;
    }
}
