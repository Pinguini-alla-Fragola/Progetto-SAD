import { mostraErroreLista, opzioniLista } from './richieste-area.js';
import { el as elemento } from './dom.js';
import { renderList, listRow } from './list-view.js';
import { api } from './area-client.js';
import { iscrivi } from './aggiornamenti.js';
import {
    contattoRispondibile, letturaAvvisiDashboard, mostraContatoreDisponibilita, nomeComune
} from './avvisi-operativi.js';
import { formattaDataOra } from './formato-data.js';
import { LetturaRecente } from './lettura-recente.js';

/**
 * Richieste di disponibilità ricevute da OPT e operatori: sopra quelle a cui rispondere, con i due pulsanti nella
 * riga; sotto quelle già risposte o chiuse, una riga compatta che apre la pratica assegnata o il contatto.
 */
let aggiornamentoDisponibilita;
let firmaDisponibilita;
/**
 * Letture dell'elenco: una risposta inviata dalla pagina rende superata la lettura in corso, partita prima, che così
 * non ridisegna l'elenco. La lettura è condivisa con gli altri avvisi della dashboard, quindi non si annulla in rete.
 */
const letture = new LetturaRecente();

const DESTINATARI = { PERSONA: 'Persona', NUCLEO: 'Nucleo familiare' };
const FUSO = 'Europe/Rome';
const GIORNO = new Intl.DateTimeFormat('en-GB', { timeZone: FUSO, year: 'numeric', month: 'numeric', day: 'numeric' });
const ORA = new Intl.DateTimeFormat('it-IT', { timeZone: FUSO, hour: '2-digit', minute: '2-digit' });
const GIORNO_MESE = new Intl.DateTimeFormat('it-IT', { timeZone: FUSO, day: 'numeric', month: 'short' });
const DATA_BREVE = new Intl.DateTimeFormat('it-IT', { timeZone: FUSO, day: 'numeric', month: 'short', year: 'numeric' });
const UN_GIORNO = 86400000;
const AVVERTIMENTO = 'Alcuni contatti non sono aggiornati. Ricarica la pagina per riprovare.';
const ERRORE_AGGIORNAMENTO = 'Impossibile aggiornare i contatti. Ricarica la pagina per riprovare.';

/**
 * Legge le richieste di disponibilità, o si unisce alla lettura in corso.
 *
 * @param {{automatica?: boolean, rilancia?: boolean}} [occasione] con {@code automatica} la lettura è una di quelle
 *     che la pagina fa da sola (#441); un evento del DOM vale come richiesta di chi usa la pagina. Con
 *     {@code rilancia} un errore, dopo essere stato mostrato, torna a chi chiama
 */
export async function caricaAvvisi({ automatica = false, rilancia = false } = {}) {
    const box = document.getElementById('assegnazioni');
    if (!box) return;
    aggiornamentoDisponibilita ??= aggiornaDisponibilita(box, { automatica: automatica === true })
        .finally(() => { aggiornamentoDisponibilita = null; });
    const errore = await aggiornamentoDisponibilita;
    if (errore && rilancia === true) throw errore;
}

/**
 * Dopo una risposta l'elenco si rilegge con una lettura partita dopo il salvataggio. Quella automatica eventualmente
 * in corso è partita prima: si aspetta senza mostrarla, poi ne parte una nuova.
 */
async function ricaricaDopoRisposta() {
    letture.annulla();
    if (aggiornamentoDisponibilita) await aggiornamentoDisponibilita;
    await caricaAvvisi();
}

/**
 * Rilettura automatica (#441): una lettura in corso può essere partita prima del cambiamento, quindi si aspetta che
 * finisca e se ne fa una nuova.
 */
async function rileggiAvvisi({ automatica = false, rilancia = false } = {}) {
    while (aggiornamentoDisponibilita) await aggiornamentoDisponibilita;
    await caricaAvvisi({ automatica, rilancia });
}

/**
 * Le richieste di disponibilità si leggono la prima volta quando gli aggiornamenti automatici sono pronti, poi si
 * rileggono quando cambia un contatto o arriva un avviso (#441).
 */
export function avviaAggiornamentoDisponibilita() {
    if (document.getElementById('assegnazioni')) {
        iscrivi(['contatti', 'notifiche'], rileggiAvvisi, { primaLettura: ({ rilancia }) => caricaAvvisi({ rilancia }) });
    }
}

function giornoDiRoma(data) {
    const parti = Object.fromEntries(GIORNO.formatToParts(data).map(({ type, value }) => [type, Number(value)]));
    return Date.UTC(parti.year, parti.month - 1, parti.day);
}

/** «chiesta oggi alle 9:41», «chiesta ieri alle 18:05», «chiesta il 3 dic alle 10:00»: giorni del calendario di Roma. */
export function quandoChiesta(iso, adesso = new Date()) {
    const data = new Date(iso ?? '');
    if (Number.isNaN(data.getTime())) return '';
    const giorni = Math.round((giornoDiRoma(adesso) - giornoDiRoma(data)) / UN_GIORNO);
    const giorno = giorni === 0 ? 'oggi' : giorni === 1 ? 'ieri' : `${articolo(data)}${GIORNO_MESE.format(data)}`;
    return `chiesta ${giorno} alle ${ORA.format(data)}`;
}

/** «il 3 dic», ma «l’8 dic» e «l’11 dic». */
function articolo(data) {
    const giorno = Number(GIORNO.formatToParts(data).find(({ type }) => type === 'day')?.value);
    return giorno === 8 || giorno === 11 ? 'l’' : 'il ';
}

function icona(nome) {
    const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
    svg.setAttribute('class', 'icon');
    svg.setAttribute('aria-hidden', 'true');
    const uso = document.createElementNS('http://www.w3.org/2000/svg', 'use');
    uso.setAttribute('href', '/img/icons.svg#' + nome);
    svg.append(uso);
    return svg;
}

function dove(dettaglio, comuni) {
    return [
        nomeComune(dettaglio.comuneCodice, comuni),
        DESTINATARI[dettaglio.tipoDestinatario],
        dettaglio.contatto.ambito === 'CENTRO_PICUS_A_DISTANZA' ? 'a distanza' : null
    ].filter(Boolean).join(' · ');
}

const linkContatto = id => '/richieste/contatti/' + encodeURIComponent(id) + '?da=assegnazioni';
const linkPratica = id => '/richieste/' + encodeURIComponent(id) + '?da=assegnazioni';

/** Riga di una domanda ancora aperta: misura, dove, quando, e le due risposte. */
function rigaDomanda({ avviso, dettaglio }, comuni) {
    const contatto = dettaglio.contatto;
    const titolo = dettaglio.nomeMisura || 'Nome della misura non disponibile';
    const nodo = elemento('li', null, 'domanda-disponibilita');
    nodo.dataset.contatto = contatto.id;
    const testo = elemento('div', null, 'domanda-testo');
    const apri = elemento('a', titolo, 'domanda-titolo');
    apri.href = linkContatto(contatto.id);
    const quando = quandoChiesta(contatto.inviatoIl ?? avviso.registratoIl);
    testo.append(apri, elemento('span', [dove(dettaglio, comuni), quando].filter(Boolean).join(' · '), 'domanda-sotto'));

    const azioni = elemento('div', null, 'domanda-azioni');
    const si = elemento('button', null, 'btn btn-primary btn-sm');
    si.type = 'button';
    si.dataset.disponibile = 'true';
    si.append(icona('check'), 'Sono disponibile');
    const no = elemento('button', 'Non disponibile', 'btn btn-secondary btn-sm');
    no.type = 'button';
    no.dataset.disponibile = 'false';
    azioni.append(si, no);
    const esito = elemento('p', null, 'domanda-esito picus-errore');
    esito.setAttribute('role', 'alert');
    esito.hidden = true;
    for (const pulsante of [si, no]) {
        pulsante.setAttribute('aria-describedby', 'spiega-disponibilita');
        pulsante.addEventListener('click', () => rispondi(contatto.id, nodo, pulsante, [si, no], esito));
    }
    nodo.append(testo, azioni, esito);
    return nodo;
}

/** Stato di una domanda chiusa: il punto colorato e la frase della riga. */
function statoChiusa(dettaglio, ritiro, tardiva) {
    const esito = dettaglio?.contatto.esito;
    if (!dettaglio) return { punto: 'spento', testo: 'Contatto non disponibile' };
    if (esito === 'DISPONIBILE') {
        return { punto: 'ok', testo: dettaglio.assegnato ? 'Disponibile · assegnata a te' : 'Disponibile' };
    }
    if (esito === 'NON_DISPONIBILE') return { punto: 'no', testo: 'Non disponibile' };
    if (esito === 'RITIRATO') {
        const nota = tardiva ? 'Hai risposto dopo il ritiro: la risposta non è stata registrata.' : '';
        return { punto: 'spento', testo: 'Ritirata dal Banco', nota, quando: ritiro?.registratoIl };
    }
    return { punto: 'spento', testo: 'Non serve più una risposta' };
}

/** Riga compatta di una domanda già risposta, ritirata o chiusa. */
function rigaRisposta({ avviso, dettaglio, errore, ritiro, tardiva }, comuni) {
    const stato = statoChiusa(dettaglio, ritiro, tardiva);
    const quando = stato.quando ?? dettaglio?.contatto.inviatoIl ?? avviso.registratoIl;
    const titolo = dettaglio ? dettaglio.nomeMisura || 'Nome della misura non disponibile' : 'Contatto non disponibile';
    const sotto = dettaglio
        ? dove(dettaglio, comuni)
        : errore === 'temporaneo' ? 'Ricarica la pagina per riprovare.' : 'Il dettaglio di questo contatto non è consultabile.';
    const nodo = elemento(dettaglio ? 'a' : 'div', null, 'risposta-disponibilita');
    if (dettaglio) {
        nodo.href = dettaglio.assegnato ? linkPratica(dettaglio.contatto.richiestaId) : linkContatto(dettaglio.contatto.id);
    }
    const punto = elemento('span', null, 'risposta-punto');
    punto.dataset.punto = stato.punto;
    const testo = elemento('span', null, 'risposta-testo');
    testo.append(elemento('strong', titolo), elemento('span', sotto, 'risposta-sotto'));
    if (stato.nota) testo.append(elemento('span', stato.nota, 'risposta-sotto'));
    nodo.append(punto, testo, elemento('span', stato.testo, 'risposta-stato'));
    if (quando && !Number.isNaN(Date.parse(quando))) {
        const ora = elemento('time', DATA_BREVE.format(new Date(quando)), 'risposta-quando');
        ora.dateTime = quando;
        ora.title = formattaDataOra(quando);
        nodo.append(ora);
    }
    return listRow(nodo, {
        text: [titolo, sotto, stato.testo, dettaglio?.comuneCodice, dettaglio?.contatto.richiestaId].filter(Boolean).join(' ')
    });
}

/** Le domande accanto alla riga, prima la successiva: dopo la risposta una di loro prende il suo posto. */
function domandeVicine(riga) {
    const righe = [...(riga.parentElement?.children ?? [])];
    const indice = righe.indexOf(riga);
    return [righe[indice + 1], righe[indice - 1]].map(vicina => vicina?.dataset?.contatto).filter(Boolean);
}

/**
 * Dopo una risposta il fuoco va alla domanda che ne prende il posto, così si risponde alla successiva e la pagina non
 * salta in fondo, dove finiscono le risposte; senza più domande aperte va al titolo delle risposte.
 */
function fuocoDopoRisposta(vicine) {
    const box = document.getElementById('assegnazioni');
    const destinazione = vicine.map(id => box?.querySelector(`[data-contatto="${id}"] .domanda-titolo`)).find(Boolean)
        ?? document.getElementById('titolo-risposte');
    destinazione?.focus({ preventScroll: true });
    destinazione?.scrollIntoView({ block: 'nearest' });
}

async function rispondi(contattoId, riga, pulsante, pulsanti, esito) {
    if (pulsante.disabled) return;
    const vicine = domandeVicine(riga);
    const disponibile = pulsante.dataset.disponibile === 'true';
    pulsanti.forEach(azione => { azione.disabled = true; });
    esito.hidden = true;
    const stato = document.getElementById('stato-disponibilita');
    try {
        await api('/api/contatti-disponibilita/' + encodeURIComponent(contattoId) + '/risposta', {
            method: 'POST', body: { disponibile }
        });
        if (stato) stato.textContent = disponibile ? 'Hai comunicato la tua disponibilità.' : 'Hai comunicato che non sei disponibile.';
    } catch (causa) {
        pulsanti.forEach(azione => { azione.disabled = false; });
        const messaggi = {
            401: 'La sessione è terminata. Accedi di nuovo.',
            409: 'Non serve più una risposta: il Banco ha ritirato la domanda o la richiesta è andata avanti.'
        };
        esito.textContent = messaggi[causa?.stato] ?? (causa?.stato ? causa.message : 'Risposta non inviata: connessione interrotta. Riprova.');
        esito.hidden = false;
        if (causa?.stato !== 409) return;
    }
    // La domanda passa tra le risposte (o sparisce se chiusa).
    await ricaricaDopoRisposta();
    fuocoDopoRisposta(vicine);
}

function sezione(id, titolo, ...contenuto) {
    const nodo = elemento('section', null, 'gruppo-disponibilita');
    nodo.setAttribute('aria-labelledby', id);
    const intestazione = elemento('h3', titolo, 'etichetta-sezione');
    intestazione.id = id;
    intestazione.tabIndex = -1;
    nodo.append(intestazione, ...contenuto);
    return nodo;
}

function mostraContatti(box, contatti, comuni) {
    const conteggio = document.querySelector('[data-conteggio="assegnazioni"]');
    if (conteggio) conteggio.textContent = contatti.length ? String(contatti.length) : '';
    if (!contatti.length) {
        box.replaceChildren(elemento('p', 'Nessuna richiesta di disponibilità ricevuta.', 'picus-empty'));
        return;
    }
    // Le domande aperte dalla più vecchia, che aspetta da più tempo; le risposte dalla più recente.
    const istante = ({ avviso, dettaglio }) => Date.parse(dettaglio?.contatto.inviatoIl ?? avviso.registratoIl) || 0;
    const aperte = contatti.filter(({ dettaglio }) => contattoRispondibile(dettaglio))
        .sort((a, b) => istante(a) - istante(b));
    const chiuse = contatti.filter(({ dettaglio }) => !contattoRispondibile(dettaglio))
        .sort((a, b) => istante(b) - istante(a));
    const sezioni = [];
    if (aperte.length) {
        const elenco = elemento('ul', null, 'domande-disponibilita');
        elenco.append(...aperte.map(dato => rigaDomanda(dato, comuni)));
        sezioni.push(sezione('titolo-da-rispondere', 'Da rispondere', elenco));
    }
    // L'elenco delle risposte resta lo stesso nodo tra un aggiornamento e l'altro: ricerca e pagina non si perdono.
    const elenco = box.querySelector('#assegnazioni-risposte') ?? elemento('div', null, 'picus-list risposte-disponibilita');
    elenco.id = 'assegnazioni-risposte';
    if (chiuse.length) sezioni.push(sezione('titolo-risposte', 'Già risposte', elenco));
    box.replaceChildren(...sezioni);
    if (chiuse.length) {
        renderList(elenco, chiuse.map(dato => rigaRisposta(dato, comuni)),
            opzioniLista('assegnazioni-risposte', 'Nessuna risposta.'));
    }
}

/**
 * Legge e mostra le richieste di disponibilità.
 *
 * @returns {Promise<unknown>} l'errore della lettura, già mostrato, se non è riuscita; altrimenti nulla
 */
async function aggiornaDisponibilita(box, { automatica = false } = {}) {
    const stato = document.getElementById('stato-disponibilita');
    const primaLettura = firmaDisponibilita == null;
    const lettura = letture.avvia();
    if (primaLettura) {
        box.setAttribute('aria-busy', 'true');
        stato.textContent = 'Caricamento dei contatti…';
    }
    try {
        const { contatti, comuni, inAttesa, incompleta } = await letturaAvvisiDashboard().disponibilita({ automatica });
        // Partita prima di una risposta inviata nel frattempo: mostrerebbe ancora la domanda aperta.
        if (!lettura.attuale()) return;
        const badge = document.getElementById('contatore-disponibilita');
        if (badge) mostraContatoreDisponibilita(badge, document.getElementById('attesa-disponibilita'), inAttesa);
        // L'esito di una risposta appena inviata resta; gli avvisi della lettura precedente si tolgono.
        if (incompleta) stato.textContent = AVVERTIMENTO;
        else if (primaLettura || [AVVERTIMENTO, ERRORE_AGGIORNAMENTO].includes(stato.textContent)) stato.textContent = '';
        const firma = JSON.stringify(contatti.map(dato => [dato, comuni.get(dato.dettaglio?.comuneCodice)]));
        if (firmaDisponibilita === firma) return;
        // Un pulsante con il fuoco sparisce col nuovo elenco: il fuoco passa alla stessa riga ridisegnata.
        const rigaAttiva = document.activeElement?.closest?.('.domanda-disponibilita')?.dataset.contatto;
        mostraContatti(box, contatti, comuni);
        if (rigaAttiva) box.querySelector(`[data-contatto="${rigaAttiva}"] .domanda-titolo`)?.focus({ preventScroll: true });
        firmaDisponibilita = firma;
    } catch (causa) {
        if (!lettura.attuale()) return;
        const errore = primaLettura ? '' : ERRORE_AGGIORNAMENTO;
        if (stato.textContent !== errore) stato.textContent = errore;
        if (primaLettura) mostraErroreLista(box, causa, caricaAvvisi);
        return causa;
    } finally {
        if (primaLettura) box.setAttribute('aria-busy', 'false');
    }
}
