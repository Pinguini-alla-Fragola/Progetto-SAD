import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { dalGiorno, formattaDataOra } from './formato-data.js';
import { el } from './dom.js';
import { EVENTI, ascolta } from './eventi-area.js';
import { EVENTO_ESITO } from './esiti-form.js';
import { chiaveRiga, focusNelleRighe, ripristinaFocusRighe } from './focus-righe.js';
import { PannelloLaterale } from './pannello-laterale.js';
import { ETICHETTE_STATO, STATI_CODA } from './stati-richiesta.js';

const byId = id => document.getElementById(id);

/** Panoramica ed elenco delle organizzazioni nelle offerte del Banco. */
export function avviaAreaBanco() {
    collegaRimandiAlleSezioni();
    collegaPanoramica();
    collegaElencoOfferte();
}

/** I collegamenti della panoramica aprono la sezione come la voce del menu. */
function collegaRimandiAlleSezioni() {
    for (const link of document.querySelectorAll('a[data-vai]')) {
        link.addEventListener('click', evento => {
            evento.preventDefault();
            document.querySelector(`.area-nav a[href="${link.hash}"]`)?.click();
        });
    }
}

/* ---------------------------------------------------------------- panoramica */

/** Lavoro che aspetta il Banco in ogni stato della coda. */
const LAVORO = Object.freeze({
    CREATA: 'Da prendere in carico', PRESA_IN_CARICO: 'Serve un erogatore', IN_PROGRAMMAZIONE: 'Appuntamento da concordare'
});
const TAPPE = STATI_CODA.map(stato => [stato, ETICHETTE_STATO[stato], LAVORO[stato]]);
const MASSIMO_VOCI = 5;

function attesa(dal) {
    const ore = Math.max(0, Math.floor((Date.now() - Date.parse(dal)) / 3600000));
    if (ore < 1) return 'Meno di 1 ora';
    if (ore < 24) return ore === 1 ? '1 ora' : `${ore} ore`;
    const giorni = Math.floor(ore / 24);
    return giorni === 1 ? '1 giorno' : `${giorni} giorni`;
}

function apriCoda(stato) {
    document.querySelector('.area-nav a[href="#richieste"]').click();
    byId('richieste-tab-coda').click();
    const filtro = document.querySelector('#coda select[data-filter="stato"]');
    if (!filtro || ![...filtro.options].some(opzione => opzione.value === stato)) return;
    filtro.value = stato;
    filtro.dispatchEvent(new Event('change', { bubbles: true }));
}

async function mostraRichieste({ automatica = false, primaDelRidisegno = null } = {}) {
    // Una sola pagina, le richieste in attesa da più tempo, con i conteggi per stato di tutta la coda.
    const { elementi: prime, perStato = {} } = await api(
        '/banco/richieste/coda?ordine=meno-recenti&dimensione=' + MASSIMO_VOCI, { automatica });
    primaDelRidisegno?.();
    byId('pan-stati').replaceChildren(...TAPPE.map(([stato, nome, azione]) => {
        const numero = Number(perStato[stato] ?? 0);
        const voce = el('button', null, 'pan-stato');
        voce.type = 'button';
        voce.dataset.stato = stato;
        voce.disabled = !numero;
        voce.append(el('strong', String(numero)), el('span', nome, 'pan-stato-nome'), el('span', azione, 'pan-stato-azione'));
        voce.addEventListener('click', () => apriCoda(stato));
        return voce;
    }));
    byId('pan-lista').replaceChildren(...prime.map(({ richiesta, optRichiedente, comune }) => {
        const voce = el('li');
        const link = el('a', richiesta.nomeMisura || 'Richiesta');
        link.href = '/richieste/' + encodeURIComponent(richiesta.id) + '?da=coda';
        const identita = el('div');
        identita.append(link, el('span', [optRichiedente, comune].filter(Boolean).join(', ')));
        const tempo = el('time', attesa(richiesta.inviataIl));
        tempo.dateTime = richiesta.inviataIl;
        tempo.title = 'Inviata il ' + formattaDataOra(richiesta.inviataIl);
        voce.append(identita, el('span', richiesta.etichettaStato, 'badge-stato badge-' + richiesta.stato.toLowerCase()), tempo);
        return voce;
    }));
    if (!prime.length) byId('pan-lista').append(el('li', 'Nessuna richiesta in corso.', 'pan-vuoto'));
}

/** Stati degli account nella card «Account», con il loro nome; il pallino prende il colore dallo stato. */
const STATI_ACCOUNT_PANORAMICA = Object.freeze([
    ['ATTIVO', 'Attivi'], ['IN_ATTESA_DI_ATTIVAZIONE', 'In attesa di attivazione'], ['REVOCATO', 'Revocati']
]);

/**
 * Card «Account»: i conteggi per stato di tutti gli account di OPT e operatori. Si leggono dall'elenco Account con
 * una pagina di una sola voce, perché la panoramica si apre prima della scheda Utenze e non può aspettarla.
 */
async function mostraAccount({ automatica = false, primaDelRidisegno = null } = {}) {
    const { perStato = {} } = await api('/api/utenze/account?pagina=0&dimensione=1', { automatica });
    primaDelRidisegno?.();
    byId('pan-utenze').replaceChildren(...STATI_ACCOUNT_PANORAMICA.map(([stato, nome]) => {
        const voce = el('div');
        voce.dataset.stato = stato;
        const etichetta = el('dt');
        etichetta.append(el('span', nome, 'status-label'));
        voce.append(etichetta, el('dd', String(Number(perStato[stato]) || 0)));
        return voce;
    }));
}

const NUMERO = new Intl.NumberFormat('it-IT');

/**
 * Percentuale intera di destinatari che hanno confermato la lettura. Si arrotonda, ma 100 vale solo quando hanno
 * confermato tutti e 0 solo quando non ha confermato nessuno: 451 su 452 resta 99%, 1 su 452 è 1%.
 */
export function percentualeConferme(confermate, destinatari) {
    const lette = Number(confermate) || 0;
    const totale = Number(destinatari) || 0;
    if (lette <= 0 || totale <= 0) return 0;
    if (lette >= totale) return 100;
    return Math.min(99, Math.max(1, Math.round((lette / totale) * 100)));
}

/** Riga della card: titolo della comunicazione, barra e quota di conferme («45%» e «202 su 452»). */
export function rigaConferme({ titolo: oggetto, destinatari, confermate }) {
    const titolo = oggetto || 'Senza oggetto';
    const percentuale = percentualeConferme(confermate, destinatari);
    const quota = `${NUMERO.format(confermate)} su ${NUMERO.format(destinatari)}`;
    const riga = el('li');
    riga.title = `${titolo}: ${quota} hanno confermato la lettura`;
    const piena = el('span', null, 'pan-piena');
    piena.style.width = `${percentuale}%`;
    // La barra ripete il numero accanto: i lettori di schermo leggono solo il testo.
    const traccia = el('span', null, 'pan-traccia');
    traccia.setAttribute('aria-hidden', 'true');
    traccia.append(piena);
    const numeri = el('span', null, 'pan-quota');
    numeri.append(el('strong', `${percentuale}%`), el('span', quota));
    riga.append(el('span', titolo, 'pan-nome'), traccia, numeri);
    return riga;
}

async function mostraRicezioni({ automatica = false, primaDelRidisegno = null } = {}) {
    const { elementi } = await api('/api/comunicazioni/inviate?pagina=0', { automatica });
    primaDelRidisegno?.();
    const lista = el('ul', null, 'pan-barre');
    // L'elenco delle inviate porta già destinatari e conferme: una sola richiesta per tutto il riepilogo.
    lista.append(...elementi.slice(0, MASSIMO_VOCI).map(rigaConferme));
    byId('pan-comunicazioni').replaceChildren(elementi.length ? lista : el('p', 'Nessuna comunicazione inviata.', 'pan-vuoto'));
}

/** Tipologie del riepilogo delle aperture, nell'ordine delle colonne. */
const TIPOLOGIE_APERTURE = Object.freeze([['COMUNICAZIONE', 'Comunicazioni'], ['PROMEMORIA', 'Promemoria']]);
const MESE = new Intl.DateTimeFormat('it-IT', { month: 'long', year: 'numeric', timeZone: 'UTC' });
const GIORNO = new Intl.DateTimeFormat('it-IT', { day: 'numeric', month: 'short', timeZone: 'Europe/Rome' });

/** «Novembre 2026» da «2026-11», il mese d'invio nell'ora di Roma che arriva dal server. */
export function nomeMese(mese) {
    const testo = MESE.format(new Date(`${mese}-15T12:00:00Z`));
    return testo.charAt(0).toLocaleUpperCase('it') + testo.slice(1);
}

/**
 * Cella del riepilogo delle aperture (#262). I numeri compaiono solo nel riepilogo definitivo; altrimenti la cella dice
 * perché mancano, così il dato nascosto non si confonde con zero aperture né con il mese in corso.
 *
 * @param {object|undefined} gruppo riepilogo di un mese e una tipologia, assente se non ci sono email misurate
 */
export function cellaAperture(gruppo) {
    const cella = el('td');
    const contenuto = el('span', null, 'pan-cella');
    contenuto.dataset.stato = gruppo?.stato ?? 'NESSUNA';
    if (!gruppo) {
        contenuto.append(el('span', 'Nessuna email misurata'));
    } else if (gruppo.stato === 'DEFINITIVO') {
        const aperture = Number(gruppo.aperture) || 0;
        const invii = Number(gruppo.invii) || 0;
        contenuto.append(el('strong', `${percentualeConferme(aperture, invii)}%`),
            el('span', `${NUMERO.format(aperture)} ${aperture === 1 ? 'aperta' : 'aperte'} su ${NUMERO.format(invii)}`));
    } else if (gruppo.stato === 'DATI_INSUFFICIENTI') {
        contenuto.append(el('strong', 'Dati insufficienti'), el('span', 'Meno di 10 destinatari'));
    } else {
        contenuto.append(el('strong', 'In corso'),
            el('span', `Definitivo ${dalGiorno(GIORNO.format(new Date(gruppo.definitivoDal)))}`));
    }
    cella.append(contenuto);
    return cella;
}

/**
 * Riepilogo delle aperture: una riga per mese d'invio, dal più recente, e una colonna per tipologia. Senza totali, che
 * permetterebbero di ricavare i gruppi nascosti.
 *
 * @param {{misurazioneAttiva: boolean, gruppi: object[]}} riepilogo risposta di /api/comunicazioni/aperture-email
 * @returns {HTMLElement[]} gli elementi del riquadro
 */
export function riepilogoAperture({ misurazioneAttiva, gruppi = [] }) {
    const spenta = misurazioneAttiva ? []
        : [el('p', 'La misurazione è spenta: si accende dalle Impostazioni, nella scheda Privacy dei dati.', 'pan-vuoto')];
    if (!gruppi.length) {
        return misurazioneAttiva ? [el('p', 'Nessuna email misurata finora.', 'pan-vuoto')] : spenta;
    }
    const perGruppo = new Map(gruppi.map(gruppo => [`${gruppo.mese}|${gruppo.genere}`, gruppo]));
    const tabella = el('table', null, 'pan-tabella');
    tabella.append(el('caption', 'Aperture stimate per mese d’invio e tipologia', 'sr-only'));
    const testata = el('tr');
    for (const nome of ['Mese', ...TIPOLOGIE_APERTURE.map(([, etichetta]) => etichetta)]) {
        const colonna = el('th', nome);
        colonna.scope = 'col';
        testata.append(colonna);
    }
    const intestazione = el('thead');
    intestazione.append(testata);
    const corpo = el('tbody');
    for (const mese of [...new Set(gruppi.map(gruppo => gruppo.mese))]) {
        const riga = el('tr');
        riga.dataset.mese = mese;
        const nome = el('th', nomeMese(mese));
        nome.scope = 'row';
        riga.append(nome, ...TIPOLOGIE_APERTURE.map(([genere]) => cellaAperture(perGruppo.get(`${mese}|${genere}`))));
        corpo.append(riga);
    }
    tabella.append(intestazione, corpo);
    return [...spenta, tabella];
}

async function mostraAperture({ automatica = false, primaDelRidisegno = null } = {}) {
    const riepilogo = await api('/api/comunicazioni/aperture-email', { automatica });
    primaDelRidisegno?.();
    byId('pan-aperture').replaceChildren(...riepilogoAperture(riepilogo));
}

async function aggiornaPanoramica() {
    const esiti = await Promise.allSettled([mostraRichieste(), mostraRicezioni(), mostraAccount(), mostraAperture()]);
    for (const [indice, contenitore] of [byId('pan-stati'), byId('pan-comunicazioni'), byId('pan-utenze'),
        byId('pan-aperture')].entries()) {
        if (esiti[indice].status === 'rejected') {
            contenitore.replaceChildren(el('p', 'Dati non disponibili. Riapri la panoramica per riprovare.', 'picus-errore'));
        }
    }
}

/** I riquadri della panoramica si riconoscono dallo stato o dal collegamento della richiesta. */
const chiavePanoramica = voce => voce.dataset.stato ?? chiaveRiga(voce);

/**
 * Rilettura automatica di una parte della panoramica (#441): chi la usa con la tastiera resta sullo stesso riquadro
 * o sulla stessa richiesta; se non c'è più, il focus va alla sezione. Se la lettura non riesce resta
 * quello che c'era. Il focus si legge subito prima di ridisegnare: durante la lettura chi usa la pagina può aver
 * scelto un altro riquadro.
 */
async function rileggiPanoramica(contenitori, mostra, occasione) {
    let posizioni = [];
    const primaDelRidisegno = () => {
        posizioni = contenitori.map(id => [byId(id), focusNelleRighe(byId(id), chiavePanoramica)]);
    };
    await mostra({ ...occasione, primaDelRidisegno });
    for (const [contenitore, focus] of posizioni) {
        if (!ripristinaFocusRighe(contenitore, focus, chiavePanoramica)) byId('panoramica').focus({ preventScroll: true });
    }
}

/**
 * Segue i segnali del server per la panoramica (#441). Sullo schermo rilegge subito la parte cambiata; nascosta non
 * legge nulla e si rilegge tutta quando torna in vista, anche con «Indietro» del browser.
 *
 * @param {HTMLElement} panoramica sezione della panoramica
 * @param {{segui?: typeof iscrivi, rileggi?: typeof rileggiPanoramica, aggiornaTutta?: () => Promise<void>,
 *     documento?: Document}} [dipendenze] iscrizione ai segnali, riletture e pagina, sostituibili nei test
 */
export function seguiPanoramica(panoramica, {
    segui = iscrivi, rileggi = rileggiPanoramica, aggiornaTutta = aggiornaPanoramica, documento = document
} = {}) {
    let indietro = false;
    const seInVista = (contenitori, mostra) => occasione => {
        if (!panoramica.hidden) return rileggi(contenitori, mostra, occasione);
        indietro = true;
        return undefined;
    };
    segui('richieste', seInVista(['pan-stati', 'pan-lista'], mostraRichieste));
    segui('comunicazioni', seInVista(['pan-comunicazioni'], mostraRicezioni));
    segui('utenze', seInVista(['pan-utenze'], mostraAccount));
    // L'interruttore della misurazione è un'impostazione: il riquadro dice se è spenta.
    segui('impostazioni', seInVista(['pan-aperture'], mostraAperture));
    ascolta(EVENTI.SEZIONE_MOSTRATA, dettaglio => {
        if (dettaglio?.pannello !== panoramica || !indietro) return;
        indietro = false;
        void aggiornaTutta();
    }, { documento });
}

function collegaPanoramica() {
    if (!byId('panoramica')) return;
    document.querySelector('.area-nav a[href="#panoramica"]').addEventListener('click', aggiornaPanoramica);
    seguiPanoramica(byId('panoramica'));
    void aggiornaPanoramica();
}

/* ---------------------------------------------------------------- offerte: elenco a sinistra, offerta a destra */

/** Fin qui l'offerta sta sotto l'elenco (scrivania.css): si apre invece in un pannello, sul telefono un foglio dal basso. */
export const SCHERMO_OFFERTA_IN_PANNELLO = '(max-width: 800px)';

/**
 * Offerta in un pannello sugli schermi stretti, come il dettaglio di un account nelle Utenze: la sezione dell'offerta
 * lascia il suo posto sotto l'elenco, entra nel pannello e ci torna alla chiusura, con ricerca, righe e aggiornamenti
 * automatici. Sugli schermi larghi l'offerta resta accanto all'elenco e il pannello non si apre; se lo schermo si
 * allarga con il pannello aperto, il pannello si chiude e l'offerta torna al suo posto.
 *
 * @param {HTMLElement} sezione sezione dell'offerta scelta
 * @param {{schermo?: MediaQueryList, creaPannello?: (opzioni: object) => PannelloLaterale}} [dipendenze]
 * @returns {{mostra: (nome: string, origine: HTMLElement) => boolean, riprendiDa: (riga: HTMLElement) => void}}
 *     mostra dice se ha aperto il pannello; riprendiDa indica dove torna il fuoco alla chiusura dopo un ridisegno
 */
export function offertaInPannello(sezione, {
    schermo = globalThis.window?.matchMedia?.(SCHERMO_OFFERTA_IN_PANNELLO),
    creaPannello = opzioni => new PannelloLaterale(opzioni)
} = {}) {
    const posto = sezione.parentElement;
    const seguente = sezione.nextSibling;
    const rimetti = () => {
        if (sezione.parentElement !== posto) posto.insertBefore(sezione, seguente);
    };
    let pannello = null;
    schermo?.addEventListener?.('change', () => {
        if (!schermo.matches) pannello?.chiudi();
    });
    return {
        mostra(nome, origine) {
            if (schermo?.matches !== true) return false;
            pannello ??= creaPannello({ etichetta: 'Offerta', chiudi: 'Chiudi l’offerta', onChiusura: rimetti });
            pannello.apri({ titolo: nome, corpo: [sezione], origine });
            return true;
        },
        riprendiDa(riga) {
            pannello?.riprendiDa(riga);
        }
    };
}

/**
 * Dove torna il fuoco chiudendo l'offerta dopo che la rubrica ha ridisegnato l'elenco: la riga nuova
 * dell'organizzazione scelta se c'è ancora ed è visibile, altrimenti la ricerca.
 *
 * @param {HTMLElement} elenco elenco delle organizzazioni appena ridisegnato
 * @param {string} id organizzazione scelta
 * @param {HTMLElement} ricerca campo di ricerca sopra l'elenco
 * @returns {HTMLElement} la riga o la ricerca
 */
export function rigaDaRiprendere(elenco, id, ricerca) {
    const riga = [...elenco.children].find(voce => voce.dataset.id === id);
    return riga && !riga.hidden ? riga : ricerca;
}

/** L'elenco a sinistra segue le organizzazioni della consultazione; gli errori dell'esito si vedono accanto all'offerta. */
function collegaElencoOfferte() {
    const consulta = byId('consulta-offerta');
    if (!consulta) return;
    const select = consulta.elements.optId;
    const elenco = byId('offerte-opt-elenco');
    const cerca = byId('offerte-opt-cerca');
    const titolo = byId('offerta-scelta-nome').firstChild;
    const vuota = byId('offerta-vuota');
    const errore = byId('offerta-errore');
    const esito = consulta.querySelector('.picus-esito');
    const pannello = offertaInPannello(document.querySelector('.offerta-scelta'));

    const costruisci = () => {
        const voci = [...select.options].filter(opzione => opzione.value);
        byId('offerte-opt-conteggio').textContent = String(voci.length);
        elenco.replaceChildren(...voci.map(opzione => {
            const voce = el('button', null, 'offerte-opt-voce');
            voce.type = 'button';
            voce.dataset.id = opzione.value;
            voce.append(el('strong', opzione.dataset.nome || opzione.textContent), el('span', opzione.dataset.riferimento ?? ''));
            voce.setAttribute('aria-pressed', String(select.value === opzione.value));
            voce.addEventListener('click', () => {
                select.value = opzione.value;
                select.dispatchEvent(new Event('change', { bubbles: true }));
                pannello.mostra(opzione.dataset.nome || opzione.textContent, voce);
            });
            return voce;
        }));
        filtra();
        // Le righe vecchie sono staccate: con l'offerta aperta, alla chiusura il fuoco va alla riga nuova.
        pannello.riprendiDa(rigaDaRiprendere(elenco, select.value, cerca));
    };
    const filtra = () => {
        const testo = cerca.value.trim().toLocaleLowerCase('it');
        for (const voce of elenco.children) voce.hidden = !voce.textContent.toLocaleLowerCase('it').includes(testo);
    };
    cerca.addEventListener('input', filtra);
    cerca.addEventListener('keydown', evento => { if (evento.key === 'Enter') evento.preventDefault(); });
    select.addEventListener('change', () => {
        for (const voce of elenco.children) {
            voce.setAttribute('aria-pressed', String(voce.dataset.id === select.value));
            if (voce.dataset.id === select.value) titolo.textContent = voce.querySelector('strong').textContent + ' ';
        }
        vuota.hidden = Boolean(select.value);
        byId('offerta-scelta-nome').querySelector('.vista-conteggio').textContent = '';
    });
    ascolta(EVENTI.OPT_OFFERTE_ELENCATE, costruisci);
    // L’esito resta disponibile ai lettori di schermo; gli errori si vedono accanto all’offerta.
    esito.addEventListener(EVENTO_ESITO, () => {
        errore.hidden = !esito.classList.contains('picus-errore');
        errore.textContent = errore.hidden ? '' : esito.textContent;
    });
    costruisci();
}
