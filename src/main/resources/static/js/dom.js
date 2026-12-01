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
