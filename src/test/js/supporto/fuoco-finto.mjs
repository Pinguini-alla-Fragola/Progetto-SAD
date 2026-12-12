/**
 * Fuoco come nel browser per i test che ridisegnano un contenitore: il DOM finto non sa che togliere un elemento
 * con il fuoco lo riporta al body.
 */

/**
 * Da ora, quando {@code contenitore.replaceChildren} toglie l'elemento con il fuoco, il fuoco del documento globale
 * passa a {@code body}, come nel browser.
 *
 * @param {object} contenitore nodo finto che verrà ridisegnato
 * @param {object} [body] elemento che riceve il fuoco perso; per difetto {@code document.body}
 */
export function fuocoPersoAlBody(contenitore, body = document.body) {
    const sostituisci = contenitore.replaceChildren.bind(contenitore);
    contenitore.replaceChildren = (...nodi) => {
        const perso = contenitore.contains(document.activeElement);
        sostituisci(...nodi);
        if (perso) document.activeElement = body;
    };
}
