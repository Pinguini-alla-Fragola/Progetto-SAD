import { EVENTI, ascolta } from './eventi-area.js';

/*
 * Barra delle sezioni in basso, solo sul telefono: lì prende il posto del menu laterale (fragments/layout.html,
 * scrivania.css). Nel Banco la voce «Gestione» porta a Utenze e la scelta tra Utenze e Catalogo è in cima alle due
 * sezioni (.gestione-scelta): le due scelte si comportano come le voci della barra.
 */

/** Sotto questa larghezza le sezioni sono nella barra in basso: la stessa soglia di scrivania.css. */
export const SCHERMO_TELEFONO = '(max-width: 660px)';

const VOCI = '.barra-schede a, .gestione-scelta a';

/** {@return le sezioni in cui la voce risulta aperta: quelle di data-sezioni, altrimenti quella del suo indirizzo} */
function sezioniDellaVoce(voce) {
    return (voce.dataset.sezioni ?? voce.hash.slice(1)).split(/\s+/).filter(Boolean);
}

/**
 * Segna come aperte le voci della barra che portano alla sezione indicata e toglie il segno alle altre.
 *
 * @param {ParentNode} radice pagina o parte di pagina con la barra
 * @param {string} sezione id del pannello aperto; vuota, nessuna voce è aperta
 */
export function segnaSezioneAperta(radice, sezione) {
    for (const voce of radice.querySelectorAll(VOCI)) {
        if (sezione && sezioniDellaVoce(voce).includes(sezione)) voce.setAttribute('aria-current', 'page');
        else voce.removeAttribute('aria-current');
    }
}

/**
 * Collega la barra. Nella dashboard un tocco su una voce fa quello che fa la voce del menu laterale con lo stesso
 * indirizzo, compresi gli aggiornamenti che le sezioni legano al suo clic, e la voce aperta segue la sezione mostrata.
 * Nelle altre pagine le voci sono collegamenti alla dashboard e risulta aperta la sezione a cui porta «indietro».
 *
 * @param {Document} doc pagina con la barra
 */
export function collegaBarraSchede(doc = document) {
    const voci = [...doc.querySelectorAll(VOCI)];
    if (!voci.length) return;
    const menu = doc.getElementById('workspace-sidebar');
    if (!menu) {
        const ritorno = doc.querySelector('.testata-destra a.nav-link');
        segnaSezioneAperta(doc, ritorno?.hash.slice(1) ?? '');
        return;
    }
    for (const voce of voci) {
        voce.addEventListener('click', evento => {
            if (evento.button !== 0 || evento.metaKey || evento.ctrlKey || evento.shiftKey || evento.altKey) return;
            const corrispondente = [...menu.querySelectorAll('a')].find(link => link.hash === voce.hash);
            if (!corrispondente) return;
            evento.preventDefault();
            corrispondente.click();
        });
    }
    // Ruotando il telefono la barra compare o sparisce: il titolo segue la disposizione senza aspettare un cambio di
    // sezione.
    const schermo = doc.defaultView?.matchMedia?.(SCHERMO_TELEFONO);
    ascolta(EVENTI.SEZIONE_MOSTRATA, dettaglio => {
        segnaSezioneAperta(doc, dettaglio?.pannello?.id ?? '');
        mostraTitolo(doc, menu, schermo);
    }, { documento: doc });
    schermo?.addEventListener?.('change', () => mostraTitolo(doc, menu, schermo));
}

/**
 * Titolo della pagina per la disposizione corrente. Sul telefono una voce che raccoglie più sezioni, come
 * «Gestione», dà il titolo alla pagina, perché la sezione si sceglie subito sotto, in .gestione-scelta; altrimenti il
 * titolo è quello della sezione aperta nel menu laterale o nel menu dell'account, come in navigazione.js.
 */
function mostraTitolo(doc, menu, schermo) {
    const titolo = doc.getElementById('workspace-title');
    if (!titolo) return;
    const gruppo = schermo?.matches === true
        ? doc.querySelector('.barra-schede a[aria-current="page"][data-sezioni]') : null;
    const aperta = menu.querySelector('a[aria-current]') ?? doc.querySelector('a[data-sezione][aria-current]');
    const fonte = gruppo?.querySelector('.etichetta') ?? aperta?.querySelector(':scope > span') ?? aperta;
    if (!fonte) return;
    titolo.textContent = fonte.textContent.trim();
    doc.title = titolo.textContent + ' · PICUS';
}
