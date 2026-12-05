import { disegnaFotogramma, ridisegnaDettagli } from './mappa-disegno.js';
import {
    calcolaViewBoxStradeComune, calcolaViewBoxZoomSuPunto, formatViewBox, LARGHEZZA_MIN_VIEWBOX, puntoClientInSvg,
    RAPPORTO_ASPETTO, VIEWBOX_COMPLETO, vincolaViewBox
} from './mappa-vista.js';

/** Il mirino porta qui: si vedono le strade principali e quelle urbane del comune della richiesta. */
const ZOOM_COMUNE_RICHIESTA = 12.6;

const movimentoRidotto = () => typeof matchMedia !== 'function' || matchMedia('(prefers-reduced-motion: reduce)').matches;

/** Imposta la vista; più eventi nello stesso fotogramma producono un solo disegno. */
export function applicaViewBox(mappa, vb, attivaAzione) {
    const { dom: { svg, controlli }, stato } = mappa;
    stato.viewBoxCorrente = vincolaViewBox(vb);
    // Allontanandosi parecchio dalla sede aperta, il pannello si chiude.
    if (stato.larghezzaApertura && stato.viewBoxCorrente.width > stato.larghezzaApertura * 1.25) {
        mappa.pannello?.chiudi({ restituisciFocus: false });
    }
    if (controlli) {
        for (const b of controlli.querySelectorAll('[data-mappa-azione="zona"], [data-mappa-azione="regione"]')) {
            b.setAttribute('aria-pressed', b.dataset.mappaAzione === attivaAzione ? 'true' : 'false');
        }
    }
    if (svg && typeof requestAnimationFrame === 'function') {
        stato.fotogramma ||= requestAnimationFrame(() => disegnaFotogramma(mappa));
        return;
    }
    svg?.setAttribute('viewBox', formatViewBox(stato.viewBoxCorrente));
    ridisegnaDettagli(mappa);
    mappa.stradeVista?.programma();
}

/** Un gesto nuovo interrompe qualsiasi movimento in corso. */
export function fermaMovimento(mappa) {
    mappa.stato.animazione++;
    mappa.stato.obiettivo = null;
}

/** Sposta la vista con un movimento breve; subito, se il movimento è ridotto o non disponibile. */
export function vaiA(mappa, vb, azione) {
    const { stato, signal } = mappa;
    if (typeof requestAnimationFrame !== 'function' || movimentoRidotto() || !mappa.metaPerChiave.size) {
        return applicaViewBox(mappa, vb, azione);
    }
    const arrivo = vincolaViewBox(vb);
    const partenza = { ...stato.viewBoxCorrente };
    fermaMovimento(mappa);
    const mia = stato.animazione;
    let inizio;
    const passo = ora => {
        if (mia !== stato.animazione || signal.aborted) return;
        inizio ??= ora;
        const t = Math.min(1, (ora - inizio) / 420);
        const e = 1 - (1 - t) ** 4;
        applicaViewBox(mappa, Object.fromEntries(['x', 'y', 'width', 'height']
            .map(k => [k, partenza[k] + (arrivo[k] - partenza[k]) * e])), azione);
        if (t < 1) requestAnimationFrame(passo);
    };
    requestAnimationFrame(passo);
}

/** La rotellina sposta un obiettivo e la mappa lo raggiunge gradualmente, senza scatti tra un colpo e l’altro. */
function seguiObiettivo(mappa, vb) {
    const { stato, signal } = mappa;
    if (typeof requestAnimationFrame !== 'function' || movimentoRidotto()) return applicaViewBox(mappa, vb, '');
    const giaInCorso = stato.obiettivo !== null;
    stato.obiettivo = vb;
    if (giaInCorso) return;
    const mia = ++stato.animazione;
    let precedente;
    const passo = ora => {
        if (mia !== stato.animazione || signal.aborted) {
            if (mia === stato.animazione) stato.obiettivo = null;
            return;
        }
        const quota = 1 - Math.exp(-Math.min(50, ora - (precedente ?? ora - 16)) / 55);
        precedente = ora;
        const arrivo = stato.obiettivo;
        const corrente = stato.viewBoxCorrente;
        const vicino = Math.abs(arrivo.width / corrente.width - 1) < 0.001;
        applicaViewBox(mappa, vicino ? arrivo : Object.fromEntries(['x', 'y', 'width', 'height']
            .map(k => [k, corrente[k] + (arrivo[k] - corrente[k]) * quota])), '');
        if (vicino) stato.obiettivo = null;
        else requestAnimationFrame(passo);
    };
    requestAnimationFrame(passo);
}

/** Ingrandisce o allontana: attorno al puntatore se c'è, altrimenti attorno al centro della vista. */
export function scalaViewBox(mappa, fattore, clientX, clientY) {
    const { dom: { svg }, stato } = mappa;
    if (Number.isFinite(clientX) && Number.isFinite(clientY) && svg) {
        const partenza = stato.obiettivo ?? stato.viewBoxCorrente;
        const ancora = puntoClientInSvg(svg, clientX, clientY, partenza);
        seguiObiettivo(mappa, calcolaViewBoxZoomSuPunto(svg, partenza.width * fattore, clientX, clientY, ancora, partenza));
        return;
    }
    const corrente = stato.viewBoxCorrente;
    const w = Math.min(VIEWBOX_COMPLETO.width, Math.max(LARGHEZZA_MIN_VIEWBOX, corrente.width * fattore));
    const h = w * RAPPORTO_ASPETTO;
    const cx = corrente.x + corrente.width / 2;
    const cy = corrente.y + corrente.height / 2;
    vaiA(mappa, { x: cx - w / 2, y: cy - h / 2, width: w, height: h }, '');
}

/** Vista del mirino: il comune della richiesta, con lo zoom che basta a mostrarne le strade. */
export function vistaComuneRichiesta(mappa) {
    const { dom: { svg }, stato, metaPerChiave, riepilogo } = mappa;
    const meta = metaPerChiave.get(riepilogo.chiaveRichiesta);
    if (!meta?.bounds || !svg) return stato.viewBoxZona;
    const rect = svg.getBoundingClientRect?.();
    const lato = rect?.width > 0 ? Math.min(rect.width, rect.height / RAPPORTO_ASPETTO) : VIEWBOX_COMPLETO.width;
    return calcolaViewBoxStradeComune(meta.bounds, meta.centro, lato, ZOOM_COMUNE_RICHIESTA);
}
