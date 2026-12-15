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

/** {@return se chi usa la pagina ha chiesto meno movimento: lo scorrimento allora salta invece di scivolare} */
function menoMovimento() {
    return globalThis.matchMedia?.('(prefers-reduced-motion: reduce)').matches === true;
}

/**
 * Navigazione tra le sezioni della dashboard: mostra il pannello dell'hash corrente con il suo titolo, aggiorna la
 * cronologia ai clic sul menu laterale e sulla voce Impostazioni o Profilo del menu dell'account, e porta il focus
 * sul pannello aperto. Ogni sezione ricorda fin dove era scorsa la pagina e la ritrova quando si torna; un altro tocco
 * sulla sezione aperta riporta in cima. Il pannello che arriva entra dal lato della voce scelta (sezione-entra in
 * scrivania.css, solo sul telefono).
 */
export function collegaNavigazioneSezioni(doc = document) {
    const byId = id => doc.getElementById(id);
    // Prima le voci del menu laterale, la prima è la sezione predefinita; poi le sezioni personali, che si aprono dal
    // menu dell'account.
    const voci = [...doc.querySelectorAll(VOCI_MENU), ...doc.querySelectorAll('a[data-sezione]')];
    const sezioni = voci.map(link => ({ link, pannello: byId(link.hash.slice(1)) }));
    /** {@return la sezione che l'hash mostra: senza hash, o con uno sconosciuto, la predefinita} */
    const sezioneDi = hash => sezioni.find(sezione => sezione.link.hash === hash) || sezioni[0];
    /** Scorrimento di ogni sezione lasciata: pannello → posizione verticale della pagina. */
    const posizioni = new Map();
    let mostrata = null;
    /** Mostra la sezione dell'hash; {@return il pannello e se prima ne era mostrato un altro} */
    function selezionaSezione(hash, scorrimentoUscente = window.scrollY) {
        const attiva = sezioneDi(hash);
        const cambiata = mostrata !== null && mostrata !== attiva;
        if (cambiata) {
            if (typeof scorrimentoUscente === 'number') posizioni.set(mostrata.pannello, scorrimentoUscente);
            attiva.pannello.dataset.verso = sezioni.indexOf(attiva) < sezioni.indexOf(mostrata) ? 'indietro' : 'avanti';
            attiva.pannello.classList.add('sezione-entra');
        }
        mostrata = attiva;
        for (const sezione of sezioni) {
            sezione.pannello.hidden = sezione !== attiva;
            if (sezione === attiva) sezione.link.setAttribute('aria-current', 'location');
            else sezione.link.removeAttribute('aria-current');
        }
        mostraTitolo(doc, attiva.link);
        pubblica(EVENTI.SEZIONE_MOSTRATA, { pannello: attiva.pannello }, doc);
        return { pannello: attiva.pannello, cambiata };
    }
    /** Torna dove la sezione era rimasta; {@return se la pagina è stata spostata} */
    function ritrovaScorrimento(pannello) {
        const posizione = posizioni.get(pannello);
        if (!(posizione > 0)) return false;
        window.scrollTo(0, posizione);
        return true;
    }
    selezionaSezione(location.hash);
    // Con Indietro e Avanti il browser rimette da solo lo scorrimento della voce di cronologia prima di hashchange:
    // a popstate la pagina è ancora dove la sezione uscente era rimasta, ed è quella la posizione da ricordare. Poi
    // la sezione che torna ritrova la sua, zero compreso, qualunque cosa abbia fatto il browser.
    let scorrimentoAPopstate = null;
    window.addEventListener('popstate', () => { scorrimentoAPopstate = window.scrollY; });
    window.addEventListener('hashchange', () => {
        const uscente = scorrimentoAPopstate ?? window.scrollY;
        scorrimentoAPopstate = null;
        const { pannello, cambiata } = selezionaSezione(location.hash, uscente);
        if (cambiata) window.scrollTo(0, posizioni.get(pannello) ?? 0);
    });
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
            const { pannello, cambiata } = selezionaSezione(link.hash);
            pannello.focus({ preventScroll: true });
            if (cambiata && ritrovaScorrimento(pannello)) return;
            if (pannello.getBoundingClientRect().top >= 0) return;
            if (cambiata) window.scrollTo(0, 0);
            else window.scrollTo({ top: 0, behavior: menoMovimento() ? 'auto' : 'smooth' });
        });
    }
}
