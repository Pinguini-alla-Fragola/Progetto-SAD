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
    ascolta(EVENTI.SEZIONE_MOSTRATA, dettaglio => {
        segnaSezioneAperta(doc, dettaglio?.pannello?.id ?? '');
        mostraTitoloDelGruppo(doc);
    }, { documento: doc });
}

/**
 * Sul telefono una voce che raccoglie più sezioni, come «Gestione», dà il titolo alla pagina: la sezione si sceglie
 * subito sotto, in .gestione-scelta.
 */
function mostraTitoloDelGruppo(doc) {
    const voce = doc.querySelector('.barra-schede a[aria-current="page"][data-sezioni]');
    const titolo = doc.getElementById('workspace-title');
    if (!voce || !titolo || doc.defaultView?.matchMedia?.(SCHERMO_TELEFONO).matches !== true) return;
    titolo.textContent = voce.querySelector('.etichetta')?.textContent.trim() ?? titolo.textContent;
    doc.title = titolo.textContent + ' · PICUS';
}
