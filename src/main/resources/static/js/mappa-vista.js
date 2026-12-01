/** Geometria della vista della mappa: viewBox, conversioni tra schermo e SVG, zoom ed etichette. */
export const VIEWBOX_COMPLETO = { x: 0, y: 0, width: 960, height: 540 };
export const RAPPORTO_ASPETTO = VIEWBOX_COMPLETO.height / VIEWBOX_COMPLETO.width;
export const LARGHEZZA_MIN_VIEWBOX = 1.5;

export function calcolaZoomMappa(pxPerUnita) {
    return 8.319 + Math.log2(Math.max(0.1, Number(pxPerUnita) || 1));
}

export function interpolaLineare(valore, minIn, maxIn, minOut, maxOut) {
    if (valore <= minIn) return minOut;
    if (valore >= maxIn) return maxOut;
    const t = (valore - minIn) / (maxIn - minIn);
    return minOut + (maxOut - minOut) * t;
}

export function vincolaViewBox(vb) {
    const width = Math.min(VIEWBOX_COMPLETO.width, Math.max(LARGHEZZA_MIN_VIEWBOX, vb.width));
    const height = width * RAPPORTO_ASPETTO;
    return {
        x: Math.max(0, Math.min(VIEWBOX_COMPLETO.width - width, vb.x)),
        y: Math.max(0, Math.min(VIEWBOX_COMPLETO.height - height, vb.y)),
        width,
        height
    };
}

export function metricaViewportSvg(svg, vb) {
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

export function puntoClientInSvg(svg, clientX, clientY, vb) {
    const m = metricaViewportSvg(svg, vb);
    return {
        x: vb.x + (clientX - m.left - m.offsetX) / m.scale,
        y: vb.y + (clientY - m.top - m.offsetY) / m.scale
    };
}

export function calcolaViewBoxZoomSuPunto(svg, nuovaLarghezza, clientX, clientY, ancoraSvg, vbRiferimento) {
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

export function calcolaViewBoxZona(boundsList) {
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

/**
 * Vista sul comune abbastanza ravvicinata da mostrarne le strade: se il comune intero starebbe sotto lo zoom
 * indicato, la vista si stringe sul suo centro fino a raggiungerlo.
 *
 * @param {number[][]} bounds riquadro del comune in unità della mappa
 * @param {number[]|null} centro punto su cui stringere, di solito il centro della parte più grande del comune
 * @param {number} latoUtilePx lato utile della mappa sullo schermo, già ridotto al rapporto d'aspetto della vista
 * @param {number} zoom livello di zoom minimo da raggiungere
 */
export function calcolaViewBoxStradeComune(bounds, centro, latoUtilePx, zoom) {
    const comune = calcolaViewBoxComune(bounds);
    const larghezzaMassima = latoUtilePx / 2 ** (zoom - 8.319);
    if (!(larghezzaMassima > 0) || comune.width <= larghezzaMassima) return comune;
    const [cx, cy] = centro ?? [comune.x + comune.width / 2, comune.y + comune.height / 2];
    const altezza = larghezzaMassima * RAPPORTO_ASPETTO;
    return vincolaViewBox({ x: cx - larghezzaMassima / 2, y: cy - altezza / 2, width: larghezzaMassima, height: altezza });
}

export function calcolaViewBoxComune(bounds) {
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

export function estraiSegmentoEtichetta(coords, proiezione) {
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
export function centroMaggiore(generatorePath, feature) {
    const { type, coordinates } = feature.geometry;
    if (type !== 'MultiPolygon') return generatorePath.centroid(feature);
    const parti = coordinates.map(poligono => ({ type: 'Polygon', coordinates: poligono }));
    return generatorePath.centroid(parti.reduce((a, b) => (generatorePath.area(b) > generatorePath.area(a) ? b : a)));
}

export function formatViewBox(vb) {
    return `${vb.x.toFixed(4)} ${vb.y.toFixed(4)} ${vb.width.toFixed(4)} ${vb.height.toFixed(4)}`;
}
