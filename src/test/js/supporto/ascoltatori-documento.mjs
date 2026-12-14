/**
 * Ascoltatori di eventi per i documenti finti dei test: le sezioni dell'area si avvisano con eventi pubblicati sul
 * documento (per esempio la sezione mostrata), quindi il documento deve registrarli e consegnarli come il browser.
 */

/**
 * {@code addEventListener} e {@code dispatchEvent} da unire a un documento finto:
 * {@code const documento = { ...ascoltatoriDocumento(), getElementById }}.
 *
 * @returns {{addEventListener: Function, dispatchEvent: Function}}
 */
export function ascoltatoriDocumento() {
    const ascoltatori = new Map();
    return {
        addEventListener: (nome, gestore) => ascoltatori.set(nome, [...(ascoltatori.get(nome) ?? []), gestore]),
        dispatchEvent: evento => {
            for (const gestore of ascoltatori.get(evento.type) ?? []) gestore(evento);
            return true;
        }
    };
}
