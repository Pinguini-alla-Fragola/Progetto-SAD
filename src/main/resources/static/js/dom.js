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

/** Spazio dei nomi degli elementi SVG creati dagli script. */
export const SVG_NS = 'http://www.w3.org/2000/svg';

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
