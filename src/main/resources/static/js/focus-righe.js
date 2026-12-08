/**
 * Focus nelle righe di un elenco che si ridisegna da solo con gli aggiornamenti automatici (#441): chi legge con la
 * tastiera resta sulla stessa riga e sullo stesso controllo anche se le righe sono nuove.
 */

const CONTROLLI = ['a[href]', 'button', 'input', 'select', 'textarea', 'summary'];

/** {@return chiave predefinita di una riga tra due letture: il suo collegamento o, in mancanza, il suo testo} */
export function chiaveRiga(riga) {
    return riga.querySelector('a[href]')?.href ?? riga.textContent;
}

/** {@return controlli di una riga, nell'ordine in cui la si percorre con la tastiera; la riga stessa se lo è} */
function controlliRiga(riga) {
    const propri = CONTROLLI.some(selettore => riga.matches?.(selettore)) ? [riga] : [];
    return propri.concat(...riga.querySelectorAll(CONTROLLI.join(', ')));
}

/** {@return se un'azione di una riga è in corso: un suo controllo è disattivato mentre aspetta il server} */
export function azioneInCorso(voci) {
    return controlliRiga(voci).some(controllo => controllo.disabled);
}

/**
 * {@return dove sta il focus tra le righe, da leggere subito prima di ridisegnarle e da passare poi a
 * {@link ripristinaFocusRighe}; null se è altrove}. Letto prima di una lettura dal server perderebbe la riga scelta da
 * chi usa la pagina mentre aspettava la risposta.
 *
 * @param {HTMLElement} voci contenitore delle righe
 * @param {(riga: HTMLElement) => string | undefined} [chiave] riconosce una riga tra due letture
 */
export function focusNelleRighe(voci, chiave = chiaveRiga) {
    const attivo = globalThis.document?.activeElement;
    if (!attivo || !voci.contains(attivo)) return null;
    const riga = [...voci.children].find(voce => voce.contains(attivo));
    return riga ? { attivo, chiave: chiave(riga), posizione: controlliRiga(riga).indexOf(attivo) } : null;
}

/**
 * {@return se il focus è ancora dove stava prima del ridisegno, o si è perso con la riga tolta: chi nel frattempo ha
 * scelto un altro controllo resta lì}
 */
function fuocoDaRiportare(prima) {
    const documento = globalThis.document;
    const attivo = documento?.activeElement;
    return !attivo || attivo === documento.body || attivo === prima;
}

/**
 * Riporta il focus sulla stessa riga ridisegnata e sullo stesso controllo, o sul primo della riga. Se durante la
 * lettura chi usa la pagina si è spostato su un altro controllo, il focus resta lì.
 *
 * @param {HTMLElement} voci contenitore delle righe
 * @param {ReturnType<typeof focusNelleRighe>} focus dove stava il focus prima
 * @param {(riga: HTMLElement) => string | undefined} [chiave] la stessa usata per {@link focusNelleRighe}
 * @returns {boolean} false se la riga non c'è più e il focus va rimesso: il chiamante sceglie dove
 */
export function ripristinaFocusRighe(voci, focus, chiave = chiaveRiga) {
    if (!focus || voci.contains(focus.attivo) || !fuocoDaRiportare(focus.attivo)) return true;
    const riga = [...voci.children].find(voce => chiave(voce) === focus.chiave);
    const controlli = riga ? controlliRiga(riga) : [];
    const destinazione = controlli[focus.posizione] ?? controlli[0];
    destinazione?.focus({ preventScroll: true });
    return Boolean(destinazione);
}
