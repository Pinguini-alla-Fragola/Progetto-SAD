import { ErroreHttp } from './area-client.js';
import { el } from './dom.js';

/** Testo per una richiesta a cui il server non ha risposto. */
const MESSAGGIO_RETE = 'Connessione non disponibile. Riprova tra poco.';

/**
 * Il messaggio da mostrare per un errore: quello del server se ha risposto, altrimenti il ripiego. Con
 * {@code preferisciServerSu409} un conflitto mostra il testo del server, che spiega che cosa è cambiato nel frattempo.
 */
export function messaggioErrore(causa, { ripiego = MESSAGGIO_RETE, preferisciServerSu409 = false } = {}) {
    if (!(causa instanceof ErroreHttp)) return ripiego;
    return preferisciServerSu409 && causa.stato === 409 && causa.messaggioServer ? causa.messaggioServer : causa.message;
}

/** Evento che {@link mostraEsito} invia dal nodo dell'esito dopo ogni nuovo testo; risale fino al documento. */
export const EVENTO_ESITO = 'esito:mostrato';

/**
 * Scrive l'esito di un'operazione in un nodo di stato. Con {@code mostraLogin} aggiunge il collegamento
 * per accedere di nuovo, utile quando la sessione è scaduta (401).
 */
export function mostraEsito(nodo, testo, { errore = false, mostraLogin = false } = {}) {
    if (!nodo) return;
    nodo.classList.toggle('picus-errore', errore);
    nodo.replaceChildren();
    if (testo) nodo.append(document.createTextNode(testo));
    if (mostraLogin) {
        const link = el('a', 'Accedi di nuovo', 'btn btn-secondary btn-sm');
        link.href = '/login';
        nodo.append(' ', link);
    }
    nodo.dispatchEvent?.(new CustomEvent(EVENTO_ESITO, { bubbles: true, detail: { errore } }));
}

/** Toglie dal modulo i messaggi di errore sui campi e lo stato aria-invalid, lasciando l'esito generale. */
export function pulisciErroriForm(form) {
    for (const errore of form.querySelectorAll('.picus-errore')) {
        if (!errore.classList.contains('picus-esito')) errore.remove();
    }
    for (const campo of form.querySelectorAll('[aria-invalid]')) campo.removeAttribute('aria-invalid');
}

/**
 * Il controllo di un campo del modulo: un gruppo di scelte si riconosce dall'attributo data-<nome>, gli altri campi
 * dal nome.
 */
function trovaControllo(form, nome) {
    const gruppo = form.querySelector?.(`[data-${nome}]`);
    if (gruppo && gruppo.tagName !== 'OPTION') return gruppo;
    return form.elements?.namedItem?.(nome) ?? form.elements?.[nome] ?? form.querySelector?.(`[name="${nome}"]`) ?? null;
}

/**
 * Mostra accanto ai campi gli errori restituiti dal server e porta il focus sul primo. Con {@code mappaCampi} il nome
 * usato dal server diventa quello del campo; un errore senza campo va accanto al pulsante di invio.
 */
export function mostraErroriForm(form, campi, mappaCampi = {}) {
    let primo = null;
    for (const [campo, testo] of Object.entries(campi || {})) {
        const controllo = trovaControllo(form, mappaCampi[campo] ?? campo);
        if (controllo?.setAttribute) {
            mostraErroreSuControllo(controllo, testo);
            primo ??= controllo;
        } else {
            const messaggio = el('span', testo, 'picus-errore');
            messaggio.setAttribute('role', 'alert');
            form.querySelector?.('.form-submit')?.append(messaggio);
        }
    }
    primo?.focus?.();
}

/**
 * Segna il campo come non valido e mostra il messaggio accanto, nella sua etichetta. Per un gruppo di scelte il
 * messaggio va dentro il gruppo, e lo stato non valido resta sui campi che contiene.
 */
export function mostraErroreSuControllo(controllo, messaggio) {
    if (!controllo) return;
    const campo = /^(input|select|textarea)$/i.test(controllo.tagName ?? 'input');
    if (campo) controllo.setAttribute('aria-invalid', 'true');
    const errore = el('span', messaggio, 'picus-errore');
    errore.setAttribute('role', 'alert');
    (campo ? controllo.closest?.('label') ?? controllo.parentElement : controllo).append(errore);
}
