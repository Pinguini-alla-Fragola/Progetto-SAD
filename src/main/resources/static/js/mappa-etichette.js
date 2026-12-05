import { elSvg } from './dom.js';
import { interpolaLineare } from './mappa-vista.js';

/** Ingrandimento da cui compaiono i nomi delle strade principali (p), urbane (u) e locali (l). */
const SOGLIA_ZOOM_ETICHETTE = { p: 12.5, u: 13.6, l: 14.7 };
const MAX_ETICHETTE_VISIBILI = 22;
const PRIORITA = { p: 0, u: 1, l: 2 };

/** Il nome si legge da sinistra a destra: l'angolo resta tra -90 e 90 gradi. */
function angoloLeggibile(cand) {
    let angolo = Math.atan2(cand.dy, cand.dx) * (180 / Math.PI);
    if (angolo > 90) angolo -= 180;
    if (angolo < -90) angolo += 180;
    return angolo;
}

/** Riquadro in pixel occupato dal nome ruotato, centrato nel punto della strada. */
function riquadroNome(cand, angolo, vista, pxPerUnita) {
    const wPx = cand.nome.length * 7.2 + 20;
    const hPx = 22;
    const rad = angolo * (Math.PI / 180);
    const bw = Math.abs(Math.cos(rad)) * wPx + Math.abs(Math.sin(rad)) * hPx;
    const bh = Math.abs(Math.sin(rad)) * wPx + Math.abs(Math.cos(rad)) * hPx;
    const cxPx = (cand.x - vista.x) * pxPerUnita;
    const cyPx = (cand.y - vista.y) * pxPerUnita;
    return { x0: cxPx - bw / 2, x1: cxPx + bw / 2, y0: cyPx - bh / 2, y1: cyPx + bh / 2 };
}

/**
 * Sceglie i nomi delle strade da mostrare nella vista: solo quelli inquadrati e leggibili a questo zoom, senza
 * sovrapposizioni e senza ripetere lo stesso nome. Un nome già visibile ha la precedenza, così spostando la mappa
 * non si alterna con altri.
 *
 * @param {object} parametri candidati, vista corrente, pixel per unità SVG, zoom e nomi mostrati la volta prima
 * @returns {{ nodi: Element[], mostrati: Set<object>, adattabili: Array<[Element, string]> }}
 */
export function disponiNomiStrade({ candidate, vista, pxPerUnita, z, precedenti }) {
    const minX = vista.x;
    const minY = vista.y;
    const maxX = minX + vista.width;
    const maxY = minY + vista.height;
    const invScale = pxPerUnita > 0 ? 1 / pxPerUnita : 1;
    const piazzati = [];
    const nomiUsati = new Set();
    const mostrati = new Set();
    const nodi = [];
    const adattabili = [];
    // Si ordinano solo i nomi inquadrati e leggibili: nelle città i candidati sono migliaia.
    const ordinate = candidate.filter(cand => z >= (SOGLIA_ZOOM_ETICHETTE[cand.classe] ?? Infinity)
        && cand.x >= minX && cand.x <= maxX && cand.y >= minY && cand.y <= maxY).sort((a, b) =>
        Number(precedenti.has(b)) - Number(precedenti.has(a))
        || (PRIORITA[a.classe] ?? 9) - (PRIORITA[b.classe] ?? 9)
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

        const angolo = angoloLeggibile(cand);
        const box = riquadroNome(cand, angolo, vista, pxPerUnita);
        if (piazzati.some(b => !(box.x1 < b.x0 || box.x0 > b.x1 || box.y1 < b.y0 || box.y0 > b.y1))) continue;
        piazzati.push(box);
        nomiUsati.add(cand.nome);
        mostrati.add(cand);

        const posizione = `translate(${cand.x.toFixed(3)} ${cand.y.toFixed(3)}) rotate(${angolo.toFixed(1)})`;
        const txt = elSvg('text', {
            class: 'mappa-etichetta-strada', x: '0', y: '0',
            opacity: interpolaLineare(z, zSoglia, zSoglia + 0.9, 0.35, 0.88).toFixed(2),
            transform: `${posizione} scale(${invScale.toFixed(5)})`
        }, cand.nome);
        adattabili.push([txt, posizione]);
        nodi.push(txt);
    }
    return { nodi, mostrati, adattabili };
}
