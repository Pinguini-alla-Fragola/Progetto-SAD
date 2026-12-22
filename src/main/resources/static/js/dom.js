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

/** Intersezione verticale fra il riquadro di scorrimento e la finestra, anche su schermi piccoli. */
function areaVisibile(contenitore) {
    const inizio = contenitore.getBoundingClientRect().top + contenitore.clientTop;
    return {
        sopra: Math.max(0, inizio),
        sotto: Math.min(document.documentElement.clientHeight, inizio + contenitore.clientHeight)
    };
}

function inVista(elemento, area) {
    const { top, bottom } = elemento.getBoundingClientRect();
    return bottom > top && top >= area.sopra && bottom <= area.sotto;
}

/**
 * Segue solo un comando già visibile prima che cambino altezze e ordine delle righe.
 * Dopo il ripristino dello scorrimento mostra anche il destinatario se la riga entra in vista.
 *
 * @param {HTMLElement} contenitore riquadro che contiene le righe e ne delimita la parte visibile
 * @param {HTMLElement[]} righe righe esistenti prima dell'aggiornamento
 * @param {() => void} aggiorna aggiornamento sincrono di contenuto, ordine e pagina
 */
export function mantieniComandoVisibile(contenitore, righe, aggiorna) {
    const comando = document.activeElement;
    const riga = contenitore?.contains(comando) && righe.find(nodo => nodo.contains(comando));
    const eraVisibile = riga && contenitore.clientHeight > 0 && inVista(comando, areaVisibile(contenitore));
    aggiorna();
    if (!eraVisibile || comando !== document.activeElement) return;

    const area = areaVisibile(contenitore);
    if (inVista(comando, area)) return;
    const obiettivo = riga.getBoundingClientRect().height <= area.sotto - area.sopra ? riga : comando;
    obiettivo.scrollIntoView({ block: 'nearest', inline: 'nearest', behavior: 'instant' });
}

/**
 * Riordina i figli esistenti senza ricreare pulsanti e gestori. Nei browser privi di moveBefore
 * ripristina il fuoco sullo stesso elemento se l'inserimento lo ha scollegato.
 *
 * @param {HTMLElement} elenco genitore diretto delle righe
 * @param {HTMLElement[]} ordinati righe nell'ordine da mostrare
 * @param {HTMLElement} [scorrevole] elemento di cui conservare lo scorrimento se diverso dall'elenco
 */
export function riordinaFigli(elenco, ordinati, scorrevole = elenco) {
    const attivo = document.activeElement;
    const interno = attivo && elenco.contains(attivo);
    const posizione = scorrevole.scrollTop;
    ordinati.forEach((nodo, indice) => {
        const attuale = elenco.children[indice];
        if (nodo === attuale) return;
        if (elenco.moveBefore) elenco.moveBefore(nodo, attuale);
        else attuale.before(nodo);
    });
    if (interno && document.activeElement !== attivo) attivo.focus({ preventScroll: true });
    scorrevole.scrollTop = posizione;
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
 * Icona dello sprite comune, decorativa: il testo accanto, o il nome del controllo, dice già che cosa significa.
 *
 * @param {string} nome simbolo di {@code icons.svg}
 * @param {string} [classe] classi dell'icona
 * @param {Document} [documento] documento in cui crearla
 */
export function icona(nome, classe = 'icon', documento = document) {
    const svg = documento.createElementNS(SVG_NS, 'svg');
    svg.setAttribute('class', classe);
    svg.setAttribute('aria-hidden', 'true');
    const uso = documento.createElementNS(SVG_NS, 'use');
    uso.setAttribute('href', '/img/icons.svg#' + nome);
    svg.append(uso);
    return svg;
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

/** {@return i tre puntini dell'attesa, nascosti alle tecnologie assistive} */
export function puntini() {
    const contenitore = el('span', null, 'puntini');
    contenitore.setAttribute('aria-hidden', 'true');
    contenitore.append(el('i'), el('i'), el('i'));
    return contenitore;
}
