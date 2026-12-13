/**
 * Crea un elemento HTML con testo e classi opzionali. Il testo è sempre assegnato come textContent,
 * quindi i dati del server non vengono mai interpretati come markup.
 *
 * @param {string} tag nome dell'elemento
 * @param {unknown} [testo] contenuto testuale; null o undefined lasciano l'elemento vuoto
 * @param {string} [classe] valore di className
 */
export function el(tag, testo, classe) {
    const nodo = document.createElement(tag);
    if (testo != null) nodo.textContent = String(testo);
    if (classe) nodo.className = classe;
    return nodo;
}

/**
 * Riordina i figli esistenti senza ricreare pulsanti e gestori. Nei browser privi di moveBefore
 * ripristina il fuoco sullo stesso elemento se l'inserimento lo ha scollegato.
 */
export function riordinaFigli(elenco, ordinati) {
    const attivo = document.activeElement;
    const interno = attivo && elenco.contains(attivo);
    const posizione = elenco.scrollTop;
    ordinati.forEach((nodo, indice) => {
        const attuale = elenco.children[indice];
        if (nodo === attuale) return;
        if (elenco.moveBefore) elenco.moveBefore(nodo, attuale);
        else attuale.before(nodo);
    });
    if (interno && document.activeElement !== attivo) attivo.focus({ preventScroll: true });
    elenco.scrollTop = posizione;
}

/** Spazio dei nomi degli elementi SVG creati dagli script. */
const SVG_NS = 'http://www.w3.org/2000/svg';

/**
 * Crea un elemento SVG con gli attributi indicati. Il testo, se presente, è assegnato come textContent.
 *
 * @param {string} tag nome dell'elemento SVG
 * @param {Record<string, string | number>} [attributi] attributi da impostare, nell'ordine dato
 * @param {unknown} [testo] contenuto testuale; null o undefined lasciano l'elemento vuoto
 */
export function elSvg(tag, attributi = {}, testo) {
    const nodo = document.createElementNS(SVG_NS, tag);
    for (const [nome, valore] of Object.entries(attributi)) nodo.setAttribute(nome, valore);
    if (testo != null) nodo.textContent = testo;
    return nodo;
}

/**
 * Crea un pulsante che non invia moduli e chiama {@code azione} al clic.
 *
 * @param {unknown} testo testo del pulsante; null lo lascia vuoto
 * @param {(evento: Event) => unknown} azione gestore del clic
 * @param {string} [classe] classi del pulsante, per gli elenchi quelle del pulsante secondario piccolo
 */
export function pulsante(testo, azione, classe = 'btn btn-secondary btn-sm') {
    const nodo = el('button', testo, classe);
    nodo.type = 'button';
    nodo.addEventListener('click', azione);
    return nodo;
}
