/**
 * Eventi di un documento finto, per i moduli che si parlano con pubblica/ascolta (eventi-area.js) o ascoltano
 * visibilitychange: addEventListener e dispatchEvent sincroni, come nel browser.
 */

/**
 * Aggiunge al documento finto addEventListener e dispatchEvent. Come nel browser, chi si iscrive durante la
 * consegna di un evento non riceve quello in corso.
 *
 * @param {object} documento documento finto da completare
 * @returns {object} lo stesso documento
 */
export function conEventi(documento = {}) {
    const ascoltatori = new Map();
    return Object.assign(documento, {
        addEventListener: (nome, gestore) => ascoltatori.set(nome, [...(ascoltatori.get(nome) ?? []), gestore]),
        dispatchEvent: evento => {
            for (const gestore of ascoltatori.get(evento.type) ?? []) gestore(evento);
            return true;
        }
    });
}
