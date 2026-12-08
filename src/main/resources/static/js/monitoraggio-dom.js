import { el, elSvg } from './dom.js';

/** Icona dello sprite, nascosta ai lettori di schermo: il testo del controllo dice già che cosa fa. */
export function icona(nome) {
    const svg = elSvg('svg', { class: 'icon', 'aria-hidden': 'true' });
    svg.append(elSvg('use', { href: '/img/icons.svg#' + nome }));
    return svg;
}

/**
 * Collegamento che scarica un file del monitoraggio. Il nome del file lo dà il server; senza {@code testo} il
 * collegamento mostra solo l'icona e {@code etichetta} lo descrive.
 */
export function linkScarica(indirizzo, etichetta, { testo = null, classe = 'btn btn-ghost btn-sm btn-icona' } = {}) {
    const link = el('a', null, classe);
    link.href = indirizzo;
    link.setAttribute('download', '');
    link.append(icona('download'));
    if (testo) link.append(testo);
    if (etichetta) link.setAttribute('aria-label', etichetta);
    return link;
}
