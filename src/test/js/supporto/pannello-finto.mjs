/**
 * Supporto comune ai test degli elenchi a righe compatte con pannello laterale (archivio degli esiti, avvisi di
 * annullamento, account del Banco): il dialog del pannello, la finestra a schermo largo e gli elementi più cercati.
 */
import { NodoFinto } from './dom-finto.mjs';

/** Dialog del pannello laterale: si apre con show() o showModal() e, chiuso, emette subito «close». */
export class DialogFinto extends NodoFinto {
    open = false;
    style = { removeProperty() {}, setProperty() {} };
    show() { this.open = true; }
    showModal() { this.open = true; }
    close() {
        if (!this.open) return;
        this.open = false;
        this.dispatchEvent({ type: 'close' });
    }
}

/** Crea un dialog finto per {@code tag === 'dialog'}, altrimenti un nodo finto: da usare come createElement. */
export const creaElemento = tag => (tag === 'dialog' ? new DialogFinto(tag) : new NodoFinto(tag));

/** Finestra a schermo largo: il pannello affianca l'elenco invece di coprirlo. */
export const finestraLarga = () => ({ matchMedia: () => ({ matches: true, addEventListener() {} }) });

/** I pulsanti che aprono le righe compatte dell'elenco. */
export const righeCompatte = contenitore => contenitore.querySelectorAll('.riga-compatta-apri');

/** La pillola del filtro il cui testo comincia con {@code testo} (il resto è il conteggio). */
export const pillola = (contenitore, testo) => contenitore.querySelectorAll('.list-pill')
    .find(pulsante => pulsante.textContent.startsWith(testo));

/** Il pannello laterale aperto nella vista. */
export const pannelloDi = vista => vista.querySelector('.pannello-laterale');
