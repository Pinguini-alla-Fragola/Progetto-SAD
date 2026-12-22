import { el, icona } from './dom.js';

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
