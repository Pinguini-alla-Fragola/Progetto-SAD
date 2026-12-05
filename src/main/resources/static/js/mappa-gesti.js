import { puntoClientInSvg, calcolaViewBoxZoomSuPunto, metricaViewportSvg } from './mappa-vista.js';
import { registraErrore } from './registro-errori.js';

const SOGLIA_TRASCINAMENTO_PX = 5;
/** Un dito trema più di un mouse: sotto questa distanza il tocco resta un tocco, oltre diventa uno spostamento. */
const SOGLIA_TRASCINAMENTO_TOUCH_PX = 10;
const sogliaTrascinamento = tipo => tipo === 'mouse' ? SOGLIA_TRASCINAMENTO_PX : SOGLIA_TRASCINAMENTO_TOUCH_PX;

/** Il puntatore può essere già stato rilasciato: il gesto prosegue anche senza cattura. */
function catturaPuntatore(svg, idPuntatore) {
    try { svg.setPointerCapture?.(idPuntatore); }
    catch (causa) { registraErrore('Cattura del puntatore non riuscita', causa); }
}

/**
 * Gesti sulla mappa: rotellina per lo zoom, trascinamento con un puntatore per spostare la vista,
 * due dita per lo zoom. Dopo un trascinamento il click che ne segue non deve selezionare un comune:
 * lo segnala {@code impostaIgnoraClick}.
 *
 * @param {SVGSVGElement} svg mappa
 * @param {object} contesto
 * @param {AbortSignal} contesto.signal scollega gli ascoltatori quando la mappa viene sostituita
 * @param {() => {x:number,y:number,width:number,height:number}} contesto.vista viewBox corrente
 * @param {(vb: object, azione: string) => void} contesto.applicaViewBox
 * @param {(fattore: number, clientX?: number, clientY?: number) => void} contesto.scalaViewBox
 * @param {() => void} contesto.fermaMovimento interrompe animazioni in corso
 * @param {(ignora: boolean) => void} contesto.impostaIgnoraClick
 */
export function collegaGestiMappa(svg, { signal, vista, applicaViewBox, scalaViewBox, fermaMovimento, impostaIgnoraClick }) {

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
            viewBoxIniziale: { ...vista() },
            ancoraSvg: puntoClientInSvg(svg, cx, cy, vista())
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
        impostaIgnoraClick(false);
        puntatori.set(event.pointerId, { clientX: event.clientX, clientY: event.clientY });
        if (puntatori.size === 1) {
            mossoNelGesto = false;
            statoGesto = {
                tipo: 'pan',
                clientX: event.clientX,
                clientY: event.clientY,
                soglia: sogliaTrascinamento(event.pointerType),
                viewBoxIniziale: { ...vista() }
            };
        } else if (puntatori.size === 2) {
            catturaPuntatore(svg, event.pointerId);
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
                catturaPuntatore(svg, event.pointerId);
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
                viewBoxIniziale: { ...vista() }
            };
            return;
        }
        if (puntatori.size === 0) {
            svg.classList?.remove?.('mappa-trascinamento');
            if (mossoNelGesto) impostaIgnoraClick(true);
            mossoNelGesto = false;
            statoGesto = null;
        }
    };

    svg.addEventListener('pointerup', terminaPuntatore, { signal });
    svg.addEventListener('pointercancel', terminaPuntatore, { signal });
    // Su touch il browser cattura il dito sull'elemento toccato (un comune, un'icona). Quando la mappa prende la
    // cattura per il trascinamento, quell'elemento la perde e l'evento risale fin qui: non è la fine del gesto.
    svg.addEventListener('lostpointercapture', event => {
        if (event.target === svg) terminaPuntatore(event);
    }, { signal });
    svg.addEventListener('click', () => { impostaIgnoraClick(false); }, { signal });
}
