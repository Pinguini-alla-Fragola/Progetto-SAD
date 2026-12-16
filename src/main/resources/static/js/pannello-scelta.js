/**
 * Il pannello che si apre sotto un menu a tendina o un calendario di PICUS. Sta in fondo al body, così nessun
 * contenitore con overflow lo taglia: sul computer si apre sotto il campo, o sopra se sotto non c'è posto; sui telefoni
 * sale dal basso come un foglio, con un velo dietro, e si chiude anche trascinandolo giù. Un solo pannello aperto per
 * volta: aprirne uno chiude l'altro. Si chiude con Esc, con un tocco fuori o quando il campo esce dalla pagina.
 */
import { chiudiTrascinando } from './foglio-trascinabile.js';

/** Sotto questa larghezza, in rem, il pannello è un foglio dal basso (come in selettori.css). */
const FOGLIO = '(max-width: 40rem)';
const MARGINE = 8;

let aperto = null;
let progressivo = 0;

/** {@return un id nuovo per gli elementi dei componenti} */
export const nuovoId = prefisso => `${prefisso}-${++progressivo}`;

/** {@return se il pannello si apre come foglio dal basso} */
export const comeFoglio = (finestra = globalThis.window) => Boolean(finestra?.matchMedia?.(FOGLIO).matches);

/** Icona dello sprite comune. */
export function icona(documento, nome, classe = 'icon') {
    const svg = documento.createElementNS('http://www.w3.org/2000/svg', 'svg');
    svg.setAttribute('class', classe);
    svg.setAttribute('aria-hidden', 'true');
    const uso = documento.createElementNS('http://www.w3.org/2000/svg', 'use');
    uso.setAttribute('href', `/img/icons.svg#${nome}`);
    svg.append(uso);
    return svg;
}

/**
 * Il testo dell'etichetta di un controllo, senza il testo dei controlli che contiene (le voci di un menu, il valore di
 * un campo) e senza messaggi di errore o note.
 */
export function testoEtichetta(controllo) {
    const etichetta = controllo.labels?.[0];
    if (etichetta) {
        const copia = etichetta.cloneNode(true);
        for (const nodo of copia.querySelectorAll('select, input, textarea, button, .picus-errore, .picus-meta, .sel-campo, .data-campo, [aria-hidden="true"]')) nodo.remove();
        const testo = copia.textContent.replace(/\s+/g, ' ').trim();
        if (testo) return testo;
    }
    const riferimenti = controllo.getAttribute('aria-labelledby');
    if (riferimenti) {
        const documento = controllo.ownerDocument;
        const testo = riferimenti.split(/\s+/).map(id => documento.getElementById(id)?.textContent ?? '').join(' ').trim();
        if (testo) return testo;
    }
    return controllo.getAttribute('aria-label') ?? controllo.getAttribute('title') ?? '';
}

/**
 * Nasconde il controllo originale senza toglierlo dal modulo: resta con nome, valore e validazione, fuori dall'ordine
 * del Tab e dai lettori di schermo; se riceve il fuoco (per esempio da un errore del server) lo passa al controllo nuovo.
 * Il clic sulla sua etichetta esegue {@code attiva}, che di norma dà il fuoco al controllo nuovo.
 */
export function nascondiOriginale(originale, sostituto, attiva = () => sostituto().focus()) {
    originale.classList.add('sel-originale');
    originale.tabIndex = -1;
    originale.setAttribute('aria-hidden', 'true');
    originale.addEventListener('focus', () => sostituto().focus());
    // Il clic su un'etichetta attiva il suo controllo: sarebbe l'originale nascosto, e il browser aprirebbe il menu o il
    // calendario del sistema, minuscolo, attaccato a un elemento di un pixel. Il clic va invece al componente di PICUS.
    for (const etichetta of originale.labels ?? []) {
        etichetta.addEventListener('click', evento => {
            const interattivo = evento.target.closest?.(INTERATTIVI);
            if (evento.defaultPrevented || (interattivo && interattivo !== originale)) return;
            evento.preventDefault();
            attiva();
        });
    }
}

/** Gli elementi che dentro un'etichetta ricevono il clic da soli, senza attivare il controllo dell'etichetta. */
const INTERATTIVI = 'button, input, select, textarea, a[href], [tabindex]:not([tabindex="-1"]), [contenteditable]';

/**
 * Tiene il componente allineato quando il codice cambia valore al controllo originale senza eventi: il setter di
 * {@code value} (e di {@code selectedIndex} per i menu) dell'elemento richiama {@code aggiorna}.
 */
export function osservaValore(originale, aggiorna, proprieta = ['value']) {
    for (const nome of proprieta) {
        let prototipo = Object.getPrototypeOf(originale);
        let descrittore = null;
        while (prototipo && !descrittore) {
            descrittore = Object.getOwnPropertyDescriptor(prototipo, nome);
            prototipo = Object.getPrototypeOf(prototipo);
        }
        if (!descrittore?.set) continue;
        Object.defineProperty(originale, nome, {
            configurable: true,
            get() { return descrittore.get.call(this); },
            set(valore) {
                descrittore.set.call(this, valore);
                aggiorna();
            }
        });
    }
}

/** Scrive un valore nel controllo originale e avvisa il modulo come farebbe l'utente. */
export function scriviValore(originale, valore) {
    if (originale.value === valore) return false;
    originale.value = valore;
    originale.dispatchEvent(new Event('input', { bubbles: true }));
    originale.dispatchEvent(new Event('change', { bubbles: true }));
    return true;
}

/**
 * Crea un pannello vuoto, già nel body e nascosto.
 *
 * @param {Document} documento pagina
 * @param {{titolo: string, ruolo?: string, classe?: string}} opzioni titolo del foglio e ruolo del pannello
 */
export function creaPannello(documento, { titolo, ruolo = null, classe = '' }) {
    const velo = documento.createElement('div');
    velo.className = 'sel-velo';
    velo.hidden = true;
    const pannello = documento.createElement('div');
    pannello.className = `sel-pannello ${classe}`.trim();
    pannello.id = nuovoId('sel-pannello');
    pannello.hidden = true;
    if (ruolo) pannello.setAttribute('role', ruolo);
    const testa = documento.createElement('div');
    testa.className = 'sel-testa';
    const nome = documento.createElement('strong');
    nome.textContent = titolo;
    const chiudi = documento.createElement('button');
    chiudi.type = 'button';
    chiudi.setAttribute('aria-label', 'Chiudi');
    chiudi.append(icona(documento, 'close'));
    testa.append(nome, chiudi);
    pannello.append(testa);
    documento.body.append(velo, pannello);
    return { velo, pannello, testa, nome, chiudi };
}

/** Spazio, in pixel, tra il campo e il pannello. */
const DISTACCO = 6;

/**
 * Dove mettere il pannello di un campo, dentro la finestra: sotto il campo, o sopra se sotto non c'è posto e sopra ce
 * n'è di più; se non entra né sotto né sopra, sale quanto basta per restare tutto visibile. In orizzontale parte dal
 * bordo sinistro del campo e, se così uscirebbe a destra, finisce al suo bordo destro.
 *
 * @param {{top: number, bottom: number, left: number, right: number}} riquadro il campo, come getBoundingClientRect
 * @param {{offsetHeight: number, offsetWidth: number}} pannello le misure del pannello
 * @param {{innerHeight: number, innerWidth: number}} finestra le misure della finestra
 * @returns {{top: number, left: number}} la posizione nella finestra
 */
export function posizionePannello(riquadro, { offsetHeight: altezza, offsetWidth: larghezza }, { innerHeight, innerWidth }) {
    const sotto = innerHeight - riquadro.bottom - MARGINE;
    const sopra = riquadro.top - MARGINE;
    const inAlto = sotto < altezza && sopra > sotto;
    const top = inAlto ? riquadro.top - altezza - DISTACCO
        : Math.min(riquadro.bottom + DISTACCO, innerHeight - altezza - MARGINE);
    const left = riquadro.left + larghezza > innerWidth - MARGINE ? riquadro.right - larghezza : riquadro.left;
    return {
        top: Math.max(MARGINE, top),
        left: Math.max(MARGINE, Math.min(left, innerWidth - larghezza - MARGINE))
    };
}

/**
 * Apre il pannello vicino al campo. {@code chiudi} è chiamata quando il pannello si deve chiudere da fuori: Esc, un
 * tocco fuori, il velo, il pulsante Chiudi, un altro pannello che si apre. Con {@code stessaLarghezza} il pannello è largo
 * almeno quanto il campo (i menu); senza, ha la larghezza del suo contenuto (i calendari).
 *
 * @returns {() => void} riposiziona il pannello (dopo che il contenuto è cambiato)
 */
export function apriPannello({ pannello, velo, chiudi: pulsanteChiudi }, campo, chiudi, { stessaLarghezza = true } = {}) {
    if (aperto && aperto.pannello !== pannello) aperto.chiudi();
    const documento = pannello.ownerDocument;
    const finestra = documento.defaultView;
    pannello.hidden = false;
    // Foglio o menu sotto il campo si decide a ogni posizionamento: allargando o stringendo la finestra con il pannello
    // aperto si passa dall'uno all'altro, con il velo solo dietro al foglio.
    const posiziona = () => {
        if (pannello.hidden) return;
        const foglio = comeFoglio(finestra);
        velo.hidden = !foglio;
        pannello.classList.toggle('sel-foglio', foglio);
        if (foglio) {
            for (const nome of ['top', 'left', 'min-width', 'max-height']) pannello.style.removeProperty(nome);
            return;
        }
        const riquadro = campo.getBoundingClientRect();
        if (!riquadro.width && !riquadro.height) {
            chiudi();
            return;
        }
        if (stessaLarghezza) pannello.style.minWidth = `${Math.round(riquadro.width)}px`;
        // Mai più alto della finestra: in una finestra bassa il contenuto scorre dentro il pannello, che resta visibile.
        pannello.style.maxHeight = `${Math.max(0, finestra.innerHeight - 2 * MARGINE)}px`;
        const { top, left } = posizionePannello(riquadro, pannello, finestra);
        pannello.style.top = `${Math.round(top)}px`;
        pannello.style.left = `${Math.round(left)}px`;
    };
    const fuori = evento => {
        if (!pannello.contains(evento.target) && !campo.contains(evento.target)) chiudi();
    };
    const tasto = evento => {
        if (evento.key === 'Escape') {
            evento.preventDefault();
            evento.stopPropagation();
            chiudi({ riporta: true });
        }
    };
    const chiudiDalPulsante = () => chiudi({ riporta: true });
    // Come foglio si chiude anche trascinando giù la testata; per questo sul telefono la X non si vede.
    const testa = pannello.querySelector?.('.sel-testa');
    const staccaTrascinamento = testa
        ? chiudiTrascinando(testa, pannello, { attivo: () => pannello.classList.contains('sel-foglio'), chiudi: chiudiDalPulsante }).stacca
        : () => {};
    documento.addEventListener('pointerdown', fuori, true);
    pannello.addEventListener('keydown', tasto);
    velo.addEventListener('click', chiudiDalPulsante);
    pulsanteChiudi.addEventListener('click', chiudiDalPulsante);
    // Dopo un cambio della finestra (un tablet che ruota) la pagina può cambiare impaginazione dopo questo evento: il
    // pannello si rimette a posto anche al fotogramma seguente, quando il campo è già al suo nuovo posto.
    const dopoIlCambio = () => {
        posiziona();
        finestra.requestAnimationFrame?.(posiziona);
    };
    finestra.addEventListener('resize', dopoIlCambio);
    finestra.addEventListener('scroll', posiziona, true);
    const registrato = {
        pannello,
        chiudi: () => chiudi(),
        smonta: () => {
            documento.removeEventListener('pointerdown', fuori, true);
            pannello.removeEventListener('keydown', tasto);
            velo.removeEventListener('click', chiudiDalPulsante);
            pulsanteChiudi.removeEventListener('click', chiudiDalPulsante);
            staccaTrascinamento();
            finestra.removeEventListener('resize', dopoIlCambio);
            finestra.removeEventListener('scroll', posiziona, true);
        }
    };
    aperto = registrato;
    posiziona();
    return posiziona;
}

/** Chiude il pannello aperto da {@link apriPannello}. */
export function chiudiPannello({ pannello, velo }) {
    pannello.hidden = true;
    velo.hidden = true;
    if (aperto?.pannello === pannello) {
        aperto.smonta();
        aperto = null;
    }
}
