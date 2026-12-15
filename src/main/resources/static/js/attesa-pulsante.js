/*
 * Esito sul pulsante che ha avviato un'azione: tre puntini al posto del testo mentre l'azione è in corso, poi per un
 * momento la spunta con una parola di conferma («Salvato», «Copiato»). Aspetto in picus.css (.puntini, .btn.fatto).
 */

import { el, elSvg } from './dom.js';
import { vibraLeggero } from './vibrazione.js';

/** Per quanto resta la conferma sul pulsante prima che torni com'era. */
export const DURATA_FATTO = 2000;

const ID_ANNUNCI = 'annunci-pulsanti';

/** {@return se il pulsante ha un'azione in corso} */
export function inAttesa(pulsante) {
    return pulsante?.getAttribute('aria-busy') === 'true';
}

function puntini() {
    const contenitore = el('span', null, 'puntini');
    contenitore.setAttribute('aria-hidden', 'true');
    contenitore.append(el('i'), el('i'), el('i'));
    return contenitore;
}

function iconaSpunta() {
    const svg = elSvg('svg', { class: 'icon', 'aria-hidden': 'true' });
    svg.append(elSvg('use', { href: '/img/icons.svg#check' }));
    return svg;
}

/**
 * Fa leggere il testo ai lettori di schermo da una regione di stato condivisa, creata alla prima occorrenza: il testo
 * di un pulsante che cambia non viene annunciato da solo.
 */
export function annuncia(testo) {
    let regione = document.getElementById?.(ID_ANNUNCI);
    if (!regione && document.body) {
        regione = el('p', null, 'sr-only');
        regione.id = ID_ANNUNCI;
        regione.setAttribute('role', 'status');
        document.body.append(regione);
    }
    if (regione) regione.textContent = testo;
}

/**
 * Mette il pulsante in attesa: tre puntini al posto del testo, stato occupato per le tecnologie assistive. Il pulsante
 * non viene disattivato, così il fuoco resta su di lui; i gestori che passano da {@link conAttesa} ignorano i clic
 * successivi. I puntini compaiono dopo un breve ritardo deciso dal CSS: un'azione rapida non fa lampeggiare nulla.
 *
 * @return {() => void} la funzione che toglie l'attesa
 */
export function avviaAttesa(pulsante) {
    ripristina(pulsante);
    const segno = puntini();
    pulsante.append(segno);
    pulsante.setAttribute('aria-busy', 'true');
    pulsante.setAttribute('aria-disabled', 'true');
    return () => {
        segno.remove();
        pulsante.removeAttribute('aria-busy');
        pulsante.removeAttribute('aria-disabled');
    };
}

/**
 * Mostra sul pulsante la spunta e il testo dato, poi lo rimette com'era. La larghezza resta almeno quella di prima,
 * così la fila di pulsanti non si sposta.
 *
 * @param {HTMLElement} pulsante
 * @param {string} testo per esempio «Salvato»
 * @param {{durata?: number}} [opzioni]
 */
export function mostraFatto(pulsante, testo, { durata = DURATA_FATTO } = {}) {
    ripristina(pulsante);
    const originali = [...(pulsante.childNodes ?? pulsante.children)];
    pulsante.contenutoOriginale = originali;
    if (pulsante.style && pulsante.offsetWidth) pulsante.style.minWidth = `${pulsante.offsetWidth}px`;
    pulsante.classList.add('fatto');
    pulsante.replaceChildren(iconaSpunta(), testo);
    annuncia(testo);
    vibraLeggero();
    pulsante.timerFatto = setTimeout(() => ripristina(pulsante), durata);
    pulsante.timerFatto?.unref?.();
}

/**
 * Toglie la conferma ancora sul pulsante, se c'è: annulla il suo timer e rimette contenuto, classe e larghezza di
 * prima. Un nuovo tentativo parte così dal pulsante originale e il vecchio timer non tocca la nuova attesa.
 */
export function ripristina(pulsante) {
    clearTimeout(pulsante.timerFatto);
    pulsante.timerFatto = undefined;
    const originali = pulsante.contenutoOriginale;
    if (!originali) return;
    pulsante.contenutoOriginale = undefined;
    pulsante.classList.remove('fatto');
    pulsante.replaceChildren(...originali);
    if (pulsante.style) pulsante.style.minWidth = '';
}

/**
 * Esegue l'azione con il pulsante in attesa. Se il pulsante è già occupato non fa nulla: un secondo tocco non ripete
 * l'azione. Riuscita, mostra {@code fatto} sul pulsante; fallita, rimette il pulsante com'era e rilancia l'errore.
 *
 * @template T
 * @param {HTMLElement} pulsante
 * @param {() => Promise<T>} azione
 * @param {{fatto?: string}} [opzioni]
 * @return {Promise<T|undefined>}
 */
export async function conAttesa(pulsante, azione, { fatto = '' } = {}) {
    if (inAttesa(pulsante)) return undefined;
    const fine = avviaAttesa(pulsante);
    let risultato;
    try {
        risultato = await azione();
    } finally {
        fine();
    }
    if (fatto) mostraFatto(pulsante, fatto);
    return risultato;
}
