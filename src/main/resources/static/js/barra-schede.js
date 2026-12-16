import { EVENTI, ascolta } from './eventi-area.js';
import { vibraLeggero } from './vibrazione.js';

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
    const barra = doc.querySelector?.('.barra-schede');
    const cursore = barra ? collegaTrascinamento(barra) : null;
    const menu = doc.getElementById('workspace-sidebar');
    if (!menu) {
        const ritorno = doc.querySelector('.testata-destra a.nav-link');
        segnaSezioneAperta(doc, ritorno?.hash.slice(1) ?? '');
        cursore?.aggancia();
        return;
    }
    for (const voce of voci) {
        voce.addEventListener('click', evento => {
            if (evento.button !== 0 || evento.metaKey || evento.ctrlKey || evento.shiftKey || evento.altKey) return;
            const corrispondente = [...menu.querySelectorAll('a')].find(link => link.hash === voce.hash);
            if (!corrispondente) return;
            evento.preventDefault();
            // Il tocco vibra; l'apertura dopo un trascinamento no, perché ha già vibrato sotto il dito.
            if (evento.isTrusted && voce.getAttribute('aria-current') !== 'page') vibraLeggero();
            corrispondente.click();
        });
    }
    // Ruotando il telefono la barra compare o sparisce: il titolo segue la disposizione senza aspettare un cambio di
    // sezione.
    const schermo = doc.defaultView?.matchMedia?.(SCHERMO_TELEFONO);
    ascolta(EVENTI.SEZIONE_MOSTRATA, dettaglio => {
        segnaSezioneAperta(doc, dettaglio?.pannello?.id ?? '');
        mostraTitolo(doc, menu, schermo);
        cursore?.aggancia();
    }, { documento: doc });
    schermo?.addEventListener?.('change', () => {
        mostraTitolo(doc, menu, schermo);
        cursore?.aggancia();
    });
}

/** Oltre questo spostamento orizzontale, in pixel, il dito sulla barra non è più un tocco ma un trascinamento. */
export const SOGLIA_TRASCINAMENTO = 8;

/**
 * Millisecondi in cui, all'inizio del trascinamento, la pastiglia raggiunge il dito (scrivania.css); poi lo segue
 * senza ritardo.
 */
export const RAGGIUNGI_DITO_MS = 140;

/**
 * Dopo un tocco la voce si apre con il clic che il sistema manda subito dopo il rilascio, e la pastiglia resta dove
 * il dito l'ha portata. Se il clic non arriva entro questo tempo, in millisecondi, torna sulla voce aperta.
 */
export const ATTESA_CLIC_MS = 300;

/**
 * La pastiglia unica della barra (.cursore): la crea e la sposta al centro orizzontale dato, all'altezza delle
 * pastiglie delle voci. Le misure si leggono a ogni spostamento: la barra può essere nascosta, per esempio mentre si
 * scrive, e allora non si sposta nulla.
 *
 * @return {{segui: (x: number) => void, aggancia: () => void}}
 */
function cursoreDellaBarra(barra) {
    const doc = barra.ownerDocument;
    const cursore = doc.createElement('span');
    cursore.className = 'cursore';
    cursore.setAttribute('aria-hidden', 'true');
    barra.prepend(cursore);
    const sposta = centro => {
        const riquadro = barra.getBoundingClientRect();
        const pastiglia = barra.querySelector('.pastiglia')?.getBoundingClientRect();
        if (!riquadro.width || !pastiglia) return false;
        const meta = cursore.offsetWidth / 2;
        const x = Math.min(riquadro.right - meta - 4, Math.max(riquadro.left + meta + 4, centro)) - riquadro.left - meta;
        cursore.style.translate = `${x}px ${pastiglia.top - riquadro.top}px`;
        return true;
    };
    const aggancia = () => {
        const voce = barra.querySelector('a[aria-current="page"] .pastiglia');
        cursore.hidden = !voce;
        if (!voce) return;
        const { left, width } = voce.getBoundingClientRect();
        // Al primo posizionamento la pastiglia compare al suo posto; da lì in poi scivola.
        if (sposta(left + width / 2) && !barra.classList.contains('cursore-pronto')) {
            doc.defaultView?.requestAnimationFrame?.(() => barra.classList.add('cursore-pronto'));
        }
    };
    barra.classList.add('con-cursore');
    doc.defaultView?.addEventListener?.('resize', aggancia);
    return { segui: sposta, aggancia };
}

/**
 * Tenendo il dito sulla barra e muovendolo, la pastiglia segue il dito e la voce sotto il dito si accende; lasciando
 * il dito, la pastiglia si aggancia e la voce si apre come con un tocco. Un tocco semplice resta un clic normale, e
 * anche allora la pastiglia scivola sulla voce aperta. Ogni nuova voce sotto il dito dà una vibrazione leggera, nell'app
 * che la offre. Il mouse e la tastiera non cambiano.
 *
 * @param {HTMLElement} barra la barra delle schede
 * @return {{aggancia: () => void}} per riportare la pastiglia sulla voce aperta
 */
export function collegaTrascinamento(barra) {
    const doc = barra.ownerDocument;
    const cursore = cursoreDellaBarra(barra);
    let inizio = null;
    let sotto = null;
    let trascinando = false;
    let ignoraClic = false;
    let raggiunto = null;
    // Ritorno della pastiglia atteso dopo un tocco: un nuovo tocco lo annulla, così non la sposta mentre il dito è giù.
    let riaggancio = null;

    /** {@return la voce sotto il dito; fuori dalla barra, di lato o sopra, nessuna} */
    const voceA = (x, y) => {
        const { left, right, top, bottom } = barra.getBoundingClientRect();
        if (x < left || x > right || y < top || y > bottom) return null;
        const voce = doc.elementFromPoint(x, y)?.closest?.('a');
        return voce && barra.contains(voce) ? voce : null;
    };
    /** Accende la voce sotto il dito; uscendo dalle voci si spegne, e al rilascio non si apre nulla. */
    const accendi = voce => {
        if (voce === sotto) return;
        sotto?.classList.remove('sotto-dito');
        sotto = voce;
        if (!voce) return;
        voce.classList.add('sotto-dito');
        vibraLeggero();
    };
    const fine = () => {
        clearTimeout(raggiunto);
        barra.classList.remove('premuta', 'trascinando', 'segue-dito');
        sotto?.classList.remove('sotto-dito');
        inizio = null;
        sotto = null;
        trascinando = false;
    };

    barra.addEventListener('pointerdown', evento => {
        if (evento.pointerType === 'mouse' || !evento.isPrimary) return;
        clearTimeout(riaggancio);
        inizio = { x: evento.clientX, id: evento.pointerId };
        // Appena il dito tocca una voce la pastiglia ci va sotto e si ingrandisce un poco, come una lente.
        const premuta = voceA(evento.clientX, evento.clientY);
        if (!premuta) return;
        const { left, width } = (premuta.querySelector?.('.pastiglia') ?? premuta).getBoundingClientRect();
        cursore.segui(left + width / 2);
        barra.classList.add('premuta');
        sotto = premuta;
        premuta.classList.add('sotto-dito');
    });
    barra.addEventListener('pointermove', evento => {
        if (!inizio || evento.pointerId !== inizio.id) return;
        if (!trascinando && Math.abs(evento.clientX - inizio.x) < SOGLIA_TRASCINAMENTO) return;
        if (!trascinando) {
            trascinando = true;
            barra.setPointerCapture?.(evento.pointerId);
            barra.classList.add('trascinando');
            raggiunto = setTimeout(() => barra.classList.add('segue-dito'), RAGGIUNGI_DITO_MS);
        }
        cursore.segui(evento.clientX);
        accendi(voceA(evento.clientX, evento.clientY));
    });
    barra.addEventListener('pointerup', evento => {
        if (!inizio || evento.pointerId !== inizio.id) return;
        // Conta il punto del rilascio: un dito uscito dalla barra dopo essere passato su una voce non la apre.
        const scelta = trascinando ? voceA(evento.clientX, evento.clientY) : null;
        const trascinato = trascinando;
        fine();
        if (trascinato) {
            // Il clic che il sistema manda dopo il trascinamento non deve aprire la voce da cui si era partiti.
            ignoraClic = true;
            setTimeout(() => { ignoraClic = false; });
        }
        if (scelta) scelta.click();
        if (trascinato) cursore.aggancia();
        else riaggancio = setTimeout(cursore.aggancia, ATTESA_CLIC_MS);
    });
    barra.addEventListener('pointercancel', () => {
        fine();
        cursore.aggancia();
    });
    barra.addEventListener('click', evento => {
        if (!ignoraClic || !evento.isTrusted) return;
        evento.preventDefault();
        evento.stopImmediatePropagation();
    }, true);
    cursore.aggancia();
    return { aggancia: cursore.aggancia };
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
