import { elSvg } from './dom.js';
import { distanziaSovrapposti, raggruppaOptVicine } from './mappa-sedi.js';
import { metricaViewportSvg } from './mappa-vista.js';

/** Icona di una sede, disegnata in pixel dello schermo: il gruppo che la contiene annulla lo zoom. */
function iconaSede(sede) {
    const nodi = [elSvg('circle', { class: 'sede-tocco', r: 24 })];
    if (sede.tipo === 'banco') {
        nodi.push(elSvg('rect', { class: 'sede-fondo', x: -17, y: -17, width: 34, height: 34, rx: 9 }),
            elSvg('path', { class: 'sede-picus', d: 'M-8.5 9V-8.5h6.5a5 5 0 0 1 0 10h-6.5' }),
            elSvg('circle', { class: 'sede-picus-punto', cx: 8, cy: 8, r: 2.2 }));
    } else if (sede.tipo === 'municipio') {
        nodi.push(elSvg('rect', { class: 'sede-fondo', x: -16, y: -16, width: 32, height: 32, rx: 8 }),
            elSvg('path', { class: 'sede-glifo', d: 'M-9-3.5 0-9l9 5.5Zm1.5 3v7m5-7v7m5-7v7m5-7v7M-10 9.5h20' }));
    } else if (sede.tipo === 'gruppo') {
        nodi.push(elSvg('circle', { class: 'sede-alone', r: 22 }), elSvg('circle', { class: 'sede-fondo', r: 18 }),
            elSvg('text', { class: 'sede-numero-gruppo' }, String(sede.sedi.length)));
    } else if (sede.foto) {
        nodi.push(elSvg('circle', { class: 'sede-fondo', r: 18 }),
            elSvg('image', { href: sede.foto, x: -15, y: -15, width: 30, height: 30,
                'clip-path': 'url(#ritaglio-foto-opt)', preserveAspectRatio: 'xMidYMid slice' }));
    } else {
        nodi.push(elSvg('circle', { class: 'sede-fondo', r: 17 }),
            elSvg('path', { class: 'sede-glifo', d: 'M-4.5-2.5a3.5 3.5 0 1 0 0-.01M-11 9v-1.5a5.5 5.5 0 0 1 5.5-5.5h2a5.5 5.5 0 0 1 5.5 5.5V9m2.5-17a3.5 3.5 0 0 1 0 7m2.5 3a5.5 5.5 0 0 1 3 5V9' }));
    }
    if ((sede.tipo === 'banco' || sede.tipo === 'municipio') && sede.voci.length) {
        nodi.push(elSvg('circle', { class: 'sede-conteggio', cx: 14, cy: -14, r: 9 }),
            elSvg('text', { class: 'sede-numero', x: 14, y: -14 }, String(sede.voci.length)));
    }
    return nodi;
}

function descriviSede(sede) {
    const quanti = sede.voci.length === 1 ? '1 erogatore' : `${sede.voci.length} erogatori`;
    const stato = { disponibile: ', disponibilità confermata', attesa: ', in attesa di risposta', esaurito: ', nessuno disponibile' }[sede.stato] || '';
    if (sede.tipo === 'gruppo') return `${sede.titolo}${stato}`;
    return `${sede.titolo}: ${sede.tipo === 'banco' && !sede.voci.length ? 'nessun operatore interno compatibile' : quanti}${stato}`;
}

function nodoSede(sede, { dx, dy }, scale, mappa, apriSede) {
    const posizione = `translate(${sede.punto[0].toFixed(3)} ${sede.punto[1].toFixed(3)})`;
    const classi = ['mappa-sede', 'sede-' + sede.tipo, sede.stato ? 'sede-' + sede.stato : '',
        sede.id === mappa.stato.sedeAttiva ? 'sede-attiva' : ''].filter(Boolean).join(' ');
    const gruppo = elSvg('g', { class: classi, transform: `${posizione} scale(${(1 / scale).toFixed(5)})`,
        role: 'button', tabindex: '0', 'aria-label': descriviSede(sede), 'data-sede': sede.id });
    const interno = elSvg('g', dx || dy ? { transform: `translate(${dx.toFixed(1)} ${dy.toFixed(1)})` } : {});
    const icona = elSvg('g', { class: 'sede-icona' });
    icona.append(...iconaSede(sede));
    interno.append(icona);
    gruppo.append(interno);
    gruppo.addEventListener('click', () => apriSede(sede, gruppo));
    gruppo.addEventListener('keydown', event => {
        if (event.key !== 'Enter' && event.key !== ' ') return;
        event.preventDefault();
        mappa.stato.ignoraClick = false;
        apriSede(sede, gruppo);
    });
    return { gruppo, posizione };
}

/** Icone di OPT, municipi e Banco: restano della stessa misura e si allargano a ventaglio quando si toccano. */
function disegnaSedi(mappa, scale, occupati, adattabili, apriSede) {
    const strato = mappa.dom.sedi;
    if (!strato) return;
    const visibili = raggruppaOptVicine(mappa.stato.sedi, scale, 34);
    // Se allontanandosi l'icona aperta confluisce in un gruppo, il pannello non descrive più nulla di visibile.
    if (mappa.stato.sedeAttiva && !visibili.some(sede => sede.id === mappa.stato.sedeAttiva)) {
        mappa.pannello?.chiudi({ restituisciFocus: false });
    }
    const spostamenti = distanziaSovrapposti(visibili.map(sede => ({ x: sede.punto[0] * scale, y: sede.punto[1] * scale })), 40);
    const nodi = visibili.map((sede, indice) => {
        const { dx, dy } = spostamenti[indice];
        const [cx, cy] = [sede.punto[0] * scale + dx, sede.punto[1] * scale + dy];
        occupati.push({ x0: cx - 20, x1: cx + 20, y0: cy - 20, y1: cy + 20 });
        const { gruppo, posizione } = nodoSede(sede, spostamenti[indice], scale, mappa, apriSede);
        adattabili.push([gruppo, posizione]);
        return gruppo;
    });
    const attivo = strato.querySelector?.(':focus')?.dataset?.sede;
    strato.replaceChildren(...nodi);
    if (attivo) nodi.find(nodo => nodo.dataset?.sede === attivo)?.focus?.({ preventScroll: true });
}

/** Segno della richiesta e nomi dei comuni rilevanti: il segno della richiesta c'è sempre, i nomi se c'è spazio. */
function segniComuniRilevanti(mappa, scale, spazio, gruppo) {
    const { riepilogo, metaPerChiave } = mappa;
    const nodi = [];
    const rilevanti = riepilogo.comuniRilevanti.filter(voce => metaPerChiave.get(voce.chiave)?.centro);
    const richiesta = rilevanti.find(voce => voce.isRichiesta);
    if (richiesta) {
        const [cx, cy] = metaPerChiave.get(richiesta.chiave).centro.map(n => n * scale);
        spazio.occupa({ x0: cx - 15, x1: cx + 15, y0: cy - 36, y1: cy + 4 });
    }
    for (const voce of rilevanti) {
        const meta = metaPerChiave.get(voce.chiave);
        const [cx, cy] = meta.centro.map(n => n * scale);
        const ampiezza = voce.nome.length * 3.8 + 2;
        const altezzaNome = voce.isRichiesta ? 17 : 0;
        const conNome = spazio.libero({ x0: cx - ampiezza, x1: cx + ampiezza, y0: cy + altezzaNome - 8, y1: cy + altezzaNome + 8 });
        if (!conNome && !voce.isRichiesta) continue;
        const segno = gruppo(meta, ['mappa-segno', voce.isRichiesta ? 'segno-richiesta' : 'segno-vicino',
            voce.confermati ? 'segno-confermato' : '', voce.chiave === mappa.stato.comuneSelezionato ? 'segno-attivo' : ''].filter(Boolean).join(' '));
        if (voce.isRichiesta) {
            segno.append(elSvg('path', { d: 'M0 4C-9 -7-14-12-14-20a14 14 0 0 1 28 0C14-12 9-7 0 4Z' }),
                elSvg('circle', { class: 'segno-punto', cy: -20, r: 4.5 }));
        }
        segno.append(elSvg('text', { class: 'segno-nome', y: altezzaNome }, voce.nome));
        nodi.push(segno);
    }
    return nodi;
}

/** Nomi degli altri comuni vicini alla vista, solo se entrano nel loro territorio e non coprono altro. */
function nomiAltriComuni(mappa, scale, spazio, gruppo) {
    const nodi = [];
    const { x, y, width, height } = mappa.stato.viewBoxCorrente;
    const margine = width;
    for (const [chiave, meta] of mappa.metaPerChiave) {
        if (mappa.riepilogo.mappaPerChiave.has(chiave) || !meta.centro) continue;
        const [[x0, y0], [x1, y1]] = meta.bounds;
        const larghezza = meta.nome.length * 6.4;
        if ((x1 - x0) * scale < larghezza || (y1 - y0) * scale < 18) continue;
        if (meta.centro[0] < x - margine || meta.centro[0] > x + width + margine || meta.centro[1] < y - height || meta.centro[1] > y + height * 2) continue;
        const [cx, cy] = meta.centro.map(n => n * scale);
        if (!spazio.libero({ x0: cx - larghezza / 2, x1: cx + larghezza / 2, y0: cy - 9, y1: cy + 9 })) continue;
        const nome = gruppo(meta, 'mappa-nome');
        nome.append(elSvg('text', {}, meta.nome));
        nodi.push(nome);
    }
    return nodi;
}

/**
 * Segni e nomi restano della stessa misura a ogni ingrandimento; un nome compare se entra nel suo comune.
 * Prima le icone degli erogatori, poi il segno della richiesta, infine i nomi dove resta spazio.
 *
 * @param {object} mappa stato condiviso della mappa
 * @param {(sede: object, nodo: Element) => void} apriSede apre il pannello di una sede
 */
export function disegnaSegni(mappa, apriSede) {
    const { dom: { segni, svg }, metaPerChiave } = mappa;
    if (!segni || !svg || !metaPerChiave.size) return;
    const { scale } = metricaViewportSvg(svg, mappa.stato.viewBoxCorrente);
    const occupati = [];
    // Un riquadro libero viene occupato; occupa() riserva spazio senza controllare, come per il segno della richiesta.
    const spazio = {
        libero: box => {
            if (occupati.some(b => box.x0 < b.x1 && box.x1 > b.x0 && box.y0 < b.y1 && box.y1 > b.y0)) return false;
            occupati.push(box);
            return true;
        },
        occupa: box => occupati.push(box)
    };
    const adattabili = [];
    const gruppo = (meta, classe) => {
        const posizione = `translate(${meta.centro[0].toFixed(3)} ${meta.centro[1].toFixed(3)})`;
        const nodo = elSvg('g', { class: classe, transform: `${posizione} scale(${(1 / scale).toFixed(5)})` });
        adattabili.push([nodo, posizione]);
        return nodo;
    };
    disegnaSedi(mappa, scale, occupati, adattabili, apriSede);
    const nodi = [...segniComuniRilevanti(mappa, scale, spazio, gruppo), ...nomiAltriComuni(mappa, scale, spazio, gruppo)];
    segni.replaceChildren(...nodi);
    mappa.stato.segniAdattabili = adattabili;
}
