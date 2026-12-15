import { EVENTI, pubblica } from './eventi-area.js';

/*
 * Valori della navigazione condivisi con workspace.js. avvio-menu.js e prima-vista.js partono prima dei moduli e non
 * possono importarli: ne ripetono una copia, da cambiare insieme a questa.
 */

/** Preferenza del menu laterale aperto o chiuso sugli schermi larghi. */
export const CHIAVE_MENU = 'picus.sidebar';
/** Sotto questa larghezza il menu laterale si apre sopra il contenuto. */
export const SCHERMO_STRETTO = '(max-width: 900px)';
/** Voci delle sezioni nel menu laterale: la firma in fondo al menu porta fuori da PICUS e non è una sezione. */
export const VOCI_MENU = '.area-nav a:not(.area-nav-firma)';

/**
 * Il nome della sezione è nella prima etichetta della voce: elementi aggiunti dopo, come il contatore delle
 * comunicazioni, non fanno parte del titolo.
 */
function titoloSezione(voce) {
    return (voce.querySelector(':scope > span') ?? voce).textContent.trim();
}

function mostraTitolo(doc, voce) {
    const titolo = doc.getElementById('workspace-title');
    if (!titolo) return;
    titolo.textContent = titoloSezione(voce);
    doc.title = titolo.textContent + ' · PICUS';
}

/**
 * Navigazione tra le sezioni della dashboard: mostra il pannello dell'hash corrente con il suo titolo, aggiorna la
 * cronologia ai clic sul menu laterale e sulla voce Impostazioni o Profilo del menu dell'account, e porta il focus
 * sul pannello aperto.
 */
export function collegaNavigazioneSezioni(doc = document) {
    const byId = id => doc.getElementById(id);
    // Prima le voci del menu laterale, la prima è la sezione predefinita; poi le sezioni personali, che si aprono dal
    // menu dell'account.
    const voci = [...doc.querySelectorAll(VOCI_MENU), ...doc.querySelectorAll('a[data-sezione]')];
    const sezioni = voci.map(link => ({ link, pannello: byId(link.hash.slice(1)) }));
    /** {@return la sezione che l'hash mostra: senza hash, o con uno sconosciuto, la predefinita} */
    const sezioneDi = hash => sezioni.find(sezione => sezione.link.hash === hash) || sezioni[0];
    function selezionaSezione(hash) {
        const attiva = sezioneDi(hash);
        for (const sezione of sezioni) {
            sezione.pannello.hidden = sezione !== attiva;
            if (sezione === attiva) sezione.link.setAttribute('aria-current', 'location');
            else sezione.link.removeAttribute('aria-current');
        }
        mostraTitolo(doc, attiva.link);
        pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: attiva.pannello }, doc);
        return attiva.pannello;
    }
    selezionaSezione(location.hash);
    window.addEventListener('hashchange', () => selezionaSezione(location.hash));
    doc.querySelector('.skip-link').addEventListener('click', event => {
        event.preventDefault();
        byId('contenuto').focus();
    });
    for (const { link } of sezioni) {
        link.addEventListener('click', event => {
            if (event.button !== 0 || event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
            event.preventDefault();
            // La sezione già mostrata, anche entrando senza hash, corregge l'indirizzo senza una voce in più
            // nella cronologia: Indietro non deve riportare alla stessa schermata.
            if (link.hash !== location.hash) {
                const stessa = sezioneDi(location.hash).link === link;
                history[stessa ? 'replaceState' : 'pushState'](null, '', link.hash);
            }
            const pannello = selezionaSezione(link.hash);
            pannello.focus({ preventScroll: true });
            if (pannello.getBoundingClientRect().top < 0) window.scrollTo(0, 0);
        });
    }
}
