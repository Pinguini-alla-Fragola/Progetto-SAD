import { ErroreHttp } from './area-client.js';
import { el, puntini } from './dom.js';
import { apriSessioneScaduta } from './sessione-scaduta.js';

/** Testo per una richiesta a cui il server non ha risposto, quando chi chiama non dice che cosa fare. */
const MESSAGGIO_RETE = 'Connessione non disponibile. Riprova tra poco.';
/** Inizio dei testi di rete che dicono che cosa fare: il consiglio lo dà chi chiama. */
const RETE_INTERROTTA = 'Connessione interrotta.';

/**
 * {@return il testo per una richiesta a cui il server non ha risposto: «Connessione interrotta.» seguito dal consiglio
 * dato, o il testo generico senza consiglio}
 *
 * @param {string} [consiglio] che cosa fare, per esempio «Riprova a caricare l’elenco.»
 */
export function messaggioRete(consiglio) {
    return consiglio ? `${RETE_INTERROTTA} ${consiglio}` : MESSAGGIO_RETE;
}

/**
 * Il messaggio da mostrare per un errore: quello della risposta se il server ha risposto (o se l'errore porta campi
 * da segnalare), altrimenti il testo di rete. Con {@code preferisciServerSu409} un conflitto mostra il testo del
 * server, che spiega che cosa è cambiato nel frattempo.
 *
 * @param {*} causa l'errore
 * @param {object} [opzioni]
 * @param {string} [opzioni.rete] che cosa fare se il server non ha risposto (vedi {@link messaggioRete})
 * @param {string} [opzioni.ripiego] testo intero se il server non ha risposto, al posto di quello di rete
 * @param {boolean} [opzioni.preferisciServerSu409]
 */
export function messaggioErrore(causa, { rete, ripiego = messaggioRete(rete), preferisciServerSu409 = false } = {}) {
    if (!(causa instanceof ErroreHttp || causa?.stato || causa?.campi)) return ripiego;
    return preferisciServerSu409 && causa.stato === 409 && causa.messaggioServer ? causa.messaggioServer : causa.message;
}

/** Mette o toglie una classe con add e remove, che ogni nodo ha. */
function segna(nodo, classe, attiva) {
    if (attiva) nodo.classList.add(classe);
    else nodo.classList.remove(classe);
}

/** Evento che {@link mostraEsito} invia dal nodo dell'esito dopo ogni nuovo testo; risale fino al documento. */
export const EVENTO_ESITO = 'esito:mostrato';

/**
 * Scrive l'esito di un'operazione in un nodo di stato. Con {@code errore} il nodo diventa il riquadro rosso accanto
 * all'azione, che resta finché non si riprova; senza, un testo diventa il riquadro verde con la spunta (picus.css).
 * Con {@code neutro} il testo resta semplice, senza riquadro: per un avviso che non è né un errore né una conferma,
 * come un'operazione annullata da chi la stava facendo. Un testo vuoto toglie il riquadro. Con {@code mostraLogin} aggiunge il collegamento per accedere di nuovo e apre la
 * finestra della sessione scaduta (401).
 */
export function mostraEsito(nodo, testo, { errore = false, neutro = false, mostraLogin = false } = {}) {
    if (!nodo) return;
    segna(nodo, 'picus-errore', errore);
    segna(nodo, 'picus-riuscito', !errore && !neutro && Boolean(testo));
    nodo.removeAttribute?.('aria-busy');
    nodo.replaceChildren();
    if (testo) nodo.append(testo);
    if (mostraLogin) {
        const link = el('a', 'Accedi di nuovo', 'btn btn-secondary btn-sm');
        link.href = '/login';
        nodo.append(' ', link);
        apriSessioneScaduta();
    }
    nodo.dispatchEvent?.(new CustomEvent(EVENTO_ESITO, { bubbles: true, detail: { errore } }));
}

/**
 * Mostra nel nodo di stato i tre puntini dell'attesa al posto di un testo come «Caricamento in corso…». I lettori di
 * schermo sentono {@code etichetta}; i puntini compaiono dopo 300 ms, così una risposta rapida non fa lampeggiare
 * nulla. Il prossimo {@link mostraEsito} li toglie.
 */
export function mostraAttesa(nodo, etichetta = 'Caricamento') {
    if (!nodo) return;
    nodo.classList.remove('picus-errore', 'picus-riuscito');
    nodo.setAttribute?.('aria-busy', 'true');
    nodo.replaceChildren(puntini(), el('span', etichetta, 'sr-only'));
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
 * Un errore si mostra in un posto solo: sotto il campo se riguarda un campo, accanto al pulsante se no. Toglie quindi
 * dagli esiti del modulo il testo già scritto sotto un campo.
 */
function togliDoppioni(form, testi) {
    if (!testi.size) return;
    for (const esito of form.querySelectorAll?.('.picus-esito') ?? []) {
        if (!testi.has(esito.textContent?.trim())) continue;
        esito.textContent = '';
        esito.classList?.remove('picus-errore');
    }
}

/**
 * Mostra accanto ai campi gli errori restituiti dal server e porta il focus sul primo. Con {@code mappaCampi} il nome
 * usato dal server diventa quello del campo; un errore senza campo va accanto al pulsante di invio. Un testo mostrato
 * sotto un campo non si ripete nell'esito del modulo.
 *
 * @return {boolean} se almeno un errore è finito sotto un campo
 */
export function mostraErroriForm(form, campi, mappaCampi = {}) {
    let primo = null;
    const suiCampi = new Set();
    for (const [campo, testo] of Object.entries(campi || {})) {
        const controllo = trovaControllo(form, mappaCampi[campo] ?? campo);
        if (controllo?.setAttribute) {
            mostraErroreSuControllo(controllo, testo);
            suiCampi.add(String(testo).trim());
            primo ??= controllo;
        } else {
            const messaggio = el('span', testo, 'picus-errore');
            messaggio.setAttribute('role', 'alert');
            form.querySelector?.('.form-submit')?.append(messaggio);
        }
    }
    togliDoppioni(form, suiCampi);
    primo?.focus?.();
    return primo != null;
}

/**
 * Segna il campo come non valido e mostra il messaggio accanto, nella sua etichetta. Per un gruppo di scelte il
 * messaggio va dentro il gruppo, e lo stato non valido resta sui campi che contiene.
 */
export function mostraErroreSuControllo(controllo, messaggio) {
    if (!controllo) return;
    const campo = /^(input|select|textarea)$/i.test(controllo.tagName ?? 'input');
    if (campo) controllo.setAttribute('aria-invalid', 'true');
    const errore = el('span', messaggio, 'picus-errore errore-campo');
    errore.setAttribute('role', 'alert');
    (campo ? controllo.closest?.('label') ?? controllo.parentElement : controllo).append(errore);
}

/**
 * Un modulo diviso in schede: se il primo campo con un errore sta in una scheda nascosta, apre quella scheda, così
 * l'errore si vede accanto al campo anche quando si è premuto «Salva» da un'altra.
 *
 * @param {HTMLFormElement} form
 * @param {Document} [doc]
 */
export function mostraSchedaDelPrimoErrore(form, doc = document) {
    const scheda = form.querySelector?.('[aria-invalid="true"]')?.closest?.('[role="tabpanel"]');
    if (!scheda?.hidden || !scheda.id) return;
    doc.querySelector?.(`[role="tab"][aria-controls="${scheda.id}"]`)?.click?.();
}
