import { EVENTI, pubblica } from './eventi-area.js';

/** Codice del 403 con cui il server segnala le impostazioni del Banco bloccate. */
export const CODICE_IMPOSTAZIONI_BLOCCATE = 'IMPOSTAZIONI_BLOCCATE';
/** Intestazione con la chiave dello sblocco delle impostazioni del Banco, che vale per una sola apertura. */
export const INTESTAZIONE_SBLOCCO = 'X-Sblocco-Impostazioni';
/** Codice del 409 con cui il server segnala che la pratica è cambiata dopo che la pagina l'ha letta. */
export const CODICE_PRATICA_CAMBIATA = 'PRATICA_CAMBIATA';

/**
 * Opzioni di un comando sulla pratica con lo stato che la pagina ha mostrato: se nel frattempo la pratica è cambiata,
 * il server rifiuta il comando con {@link CODICE_PRATICA_CAMBIATA} invece di eseguirlo su una pratica diversa.
 *
 * @param {string|undefined} stato stato della pratica mostrato, per esempio `PRESA_IN_CARICO`; senza, nessun controllo
 * @param {object} opzioni opzioni della chiamata
 * @returns {object} le stesse opzioni, con l'intestazione `If-Match` se c'è uno stato
 */
export function conStatoVisto(stato, opzioni) {
    if (!stato) return opzioni;
    return { ...opzioni, headers: { ...opzioni.headers, 'If-Match': '"' + stato + '"' } };
}

export class ErroreHttp extends Error {
    constructor(stato, dati) {
        const messaggi = {
            401: 'La sessione è terminata. Accedi di nuovo per continuare.',
            403: 'Non hai il permesso di eseguire questa operazione. Ricarica la pagina se la sessione è cambiata.',
            404: 'La risorsa richiesta non è disponibile.',
            409: 'I dati sono cambiati. Aggiorna la vista prima di riprovare.',
            429: 'Troppi tentativi. Attendi un minuto prima di riprovare.'
        };
        const messaggioServer = dati?.messaggio || dati?.detail || null;
        // Le impostazioni bloccate non sono un permesso mancante e una pratica cambiata va riletta: il testo del server
        // dice che cosa fare.
        const parlaIlServer = [CODICE_IMPOSTAZIONI_BLOCCATE, CODICE_PRATICA_CAMBIATA].includes(dati?.codice);
        const proprio = parlaIlServer ? messaggioServer : messaggi[stato];
        super(proprio || messaggioServer || 'Operazione non riuscita. Riprova tra poco.');
        this.stato = stato;
        this.campi = dati?.campi || {};
        this.codice = dati?.codice ?? null;
        // testo del server, anche quando il messaggio mostrato è quello generico dello stato HTTP
        this.messaggioServer = messaggioServer;
    }
}

const METODI_SICURI = ['GET', 'HEAD', 'OPTIONS', 'TRACE'];

// Il token CSRF non cambia per tutta la sessione: si legge una volta e si riusa per ogni modifica.
let tokenCsrf = null;

function leggiTokenCsrf() {
    tokenCsrf ??= api('/api/auth/csrf').catch(causa => {
        tokenCsrf = null;
        throw causa;
    });
    return tokenCsrf;
}

/** Dimentica il token CSRF memorizzato, per esempio dopo un cambio di sessione. */
export function dimenticaTokenCsrf() {
    tokenCsrf = null;
}

// Chiave dello sblocco delle impostazioni in corso: solo in memoria, così non sopravvive a una nuova pagina.
let chiaveSblocco = null;

/**
 * Manda la chiave dello sblocco delle impostazioni con ogni richiesta che parte da adesso, oppure smette di mandarla.
 *
 * @param {string | null} chiave chiave dell'apertura in corso, null all'uscita dalle impostazioni
 */
export function usaChiaveSblocco(chiave) {
    chiaveSblocco = chiave || null;
}

// Letture identiche in corso nello stesso momento condividono una sola richiesta di rete, se partono con la stessa
// chiave dello sblocco: una lettura partita prima di un'apertura non risponde per quella successiva.
const lettureInCorso = new Map();
// Le richieste sono numerate in ordine di partenza: chi riceve il 403 delle impostazioni bloccate sa se la richiesta
// era partita prima di uno sblocco.
let ultimoNumero = 0;

/** Numero dell'ultima richiesta partita; quelle che partono dopo hanno un numero più alto. */
export function ultimaRichiesta() {
    return ultimoNumero;
}

/** Intestazione delle richieste che la pagina fa da sola: il server non le conta come attività dell'utente (ADR-011). */
export const INTESTAZIONE_LETTURA_AUTOMATICA = 'X-Lettura-Automatica';

/**
 * Chiama l'API. Una lettura uguale a una già in corso ne riceve il risultato; con `condividi: false` va comunque al
 * server, per esempio dopo una modifica che la lettura in corso potrebbe non vedere.
 *
 * Con `automatica: true` la chiamata è una di quelle che la pagina fa da sola, dopo un segnale del server o per
 * riallinearsi (#441): porta {@link INTESTAZIONE_LETTURA_AUTOMATICA}, così una pagina lasciata aperta non allunga la
 * sessione, e non si unisce a letture già partite, che potrebbero non vedere la novità segnalata. L'indicazione vale
 * solo per questa chiamata: quelle che chi usa la pagina fa nel frattempo restano attività dell'utente.
 */
export async function api(url, opzioniChiamata = {}) {
    const numero = ++ultimoNumero;
    const { automatica = false, ...richiesta } = opzioniChiamata;
    const opzioni = automatica
        ? { ...richiesta, headers: { ...richiesta.headers, [INTESTAZIONE_LETTURA_AUTOMATICA]: '1' } }
        : richiesta;
    const { method = 'GET', body, headers, decodificaJson, condividi = true } = opzioni;
    // La richiesta resta legata all'apertura delle impostazioni in cui parte, anche se poi ne comincia un'altra.
    const apertura = chiaveSblocco;
    const condivisibile = condividi && method === 'GET' && body === undefined && !decodificaJson && !headers;
    if (!condivisibile) return eseguiRichiesta(url, opzioni, false, numero, apertura);
    const chiave = apertura ? `${url}\n${apertura}` : url;
    let lettura = lettureInCorso.get(chiave);
    if (!lettura) {
        lettura = eseguiRichiesta(url, opzioni, false, numero, apertura).finally(() => lettureInCorso.delete(chiave));
        lettureInCorso.set(chiave, lettura);
        return lettura;
    }
    // Chi si aggiunge riceve una copia, così nessun modulo modifica i dati letti da un altro.
    return lettura.then(dati => dati === null ? null : structuredClone(dati));
}

/** Una chiave scritta da chi chiama vale per sé; altrimenti la richiesta porta quella dell'apertura in cui è nata. */
const legataAllApertura = (apertura, aggiuntive) => Boolean(apertura) && !(INTESTAZIONE_SBLOCCO in aggiuntive);

/** L'apertura delle impostazioni a cui la richiesta era legata è finita, o un nuovo sblocco l'ha sostituita. */
const aperturaCambiata = (apertura, aggiuntive) => legataAllApertura(apertura, aggiuntive) && apertura !== chiaveSblocco;

/**
 * Un 403 su una modifica può dipendere da un token CSRF scaduto: si rilegge il token e si riprova una volta, con la
 * stessa chiave dello sblocco. Non si riprova con le impostazioni bloccate, che arrivano subito a chi ha chiamato, né se
 * intanto l'apertura delle impostazioni è cambiata: la modifica apparteneva a quella di prima e non finisce nella nuova.
 */
function daRitentare(res, dati, { protetta, csrf, ritentato, apertura, aggiuntive }) {
    return res.status === 403 && protetta && !csrf && !ritentato && dati?.codice !== CODICE_IMPOSTAZIONI_BLOCCATE
        && !aperturaCambiata(apertura, aggiuntive);
}

/**
 * Ritenta la modifica con un token CSRF nuovo e la chiave dell'apertura in cui era nata. Il rinnovo del token è
 * asincrono: se intanto l'apertura è cambiata, la modifica non riparte e chi ha chiamato riceve il 403.
 */
async function ritentaConNuovoToken(url, opzioni, numero, apertura, rifiuto) {
    dimenticaTokenCsrf();
    const csrf = await leggiTokenCsrf();
    if (aperturaCambiata(apertura, opzioni.headers)) throw rifiuto;
    return eseguiRichiesta(url, { ...opzioni, csrf }, true, numero, apertura);
}

async function eseguiRichiesta(url, { method = 'GET', body, bodyJson = false, bodyJsonSerializzato = false, contentType = 'application/json', headers: aggiuntive = {}, csrf, decodificaJson, keepalive = false } = {}, ritentato = false, numero = ultimoNumero, apertura = chiaveSblocco) {
    const headers = { ...aggiuntive, Accept: 'application/json' };
    if (legataAllApertura(apertura, aggiuntive)) headers[INTESTAZIONE_SBLOCCO] = apertura;
    const protetta = !METODI_SICURI.includes(method);
    if (protetta) {
        const { headerName, token } = csrf ?? await leggiTokenCsrf();
        headers[headerName] = token;
    }
    const multipart = typeof FormData !== 'undefined' && body instanceof FormData;
    const giaSerializzato = Boolean(bodyJson || bodyJsonSerializzato);
    if (body !== undefined && !multipart && contentType != null) {
        headers['Content-Type'] = contentType;
    }
    const payload = body !== undefined && !multipart && !giaSerializzato && contentType === 'application/json'
        ? JSON.stringify(body)
        : body;
    const res = await fetch(url, keepalive ? { method, headers, body: payload, keepalive } : { method, headers, body: payload });
    if (res.status === 204) return null;
    const dati = await (decodificaJson ? res.text().then(decodificaJson) : res.json()).catch(() => null);
    if (daRitentare(res, dati, { protetta, csrf, ritentato, apertura, aggiuntive })) {
        return ritentaConNuovoToken(url, { method, body, bodyJson: giaSerializzato, contentType, headers: aggiuntive, decodificaJson, keepalive }, numero, apertura, new ErroreHttp(res.status, dati));
    }
    if (!res.ok) {
        const errore = new ErroreHttp(res.status, dati);
        if (errore.codice === CODICE_IMPOSTAZIONI_BLOCCATE) pubblica(EVENTI.IMPOSTAZIONI_BLOCCATE, { url, messaggio: errore.message, richiesta: numero });
        throw errore;
    }
    if (dati === null || res.redirected) throw new ErroreHttp(res.redirected ? 401 : 502);
    return dati;
}

export async function esci() {
    try {
        await api('/api/auth/logout', { method: 'POST' });
    } catch (err) {
        if (err.stato !== 401) throw err;
    }
    location.assign('/login?logout');
}
