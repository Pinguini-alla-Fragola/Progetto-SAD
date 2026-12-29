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
 * Tiene la chiave dello sblocco delle impostazioni per le chiamate che la chiedono con `sblocco: true`, oppure la
 * dimentica.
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
export function numeroUltimaRichiesta() {
    return ultimoNumero;
}

/** Intestazione delle richieste che la pagina fa da sola: il server non le conta come attività dell'utente (ADR-011). */
export const INTESTAZIONE_LETTURA_AUTOMATICA = 'X-Lettura-Automatica';

/** Attesa massima di una lettura, in millisecondi: con la connessione appesa la pagina può dire di riprovare. */
export const ATTESA_LETTURA = 30_000;

/**
 * Chiama l'API. Una lettura uguale a una già in corso ne riceve il risultato; con `condividi: false` va comunque al
 * server, per esempio dopo una modifica che la lettura in corso potrebbe non vedere.
 *
 * Con `automatica: true` la chiamata è una di quelle che la pagina fa da sola, dopo un segnale del server o per
 * riallinearsi (#441): porta {@link INTESTAZIONE_LETTURA_AUTOMATICA}, così una pagina lasciata aperta non allunga la
 * sessione, e non si unisce a letture già partite, che potrebbero non vedere la novità segnalata. L'indicazione vale
 * solo per questa chiamata: quelle che chi usa la pagina fa nel frattempo restano attività dell'utente.
 *
 * Con `sblocco: true` la chiamata porta la chiave dello sblocco delle impostazioni del Banco ({@link usaChiaveSblocco})
 * e resta legata all'apertura in cui parte: la usano solo le impostazioni e le passkey dell'account.
 *
 * Con `signal` la chiamata si annulla quando il segnale scatta, per esempio perché una lettura più recente ha preso il
 * suo posto ({@link LetturaRecente}): non si unisce a letture già partite, che altri moduli potrebbero ancora aspettare.
 * Con `timeout` (millisecondi) si annulla anche se il server non risponde in tempo. Senza, una lettura aspetta al
 * massimo {@link ATTESA_LETTURA}, anche quando è condivisa; una modifica non ha limite, perché interromperla
 * lascerebbe incerto il suo esito.
 */
export async function api(url, opzioniChiamata = {}) {
    const numero = ++ultimoNumero;
    const { automatica = false, sblocco = false, timeout, ...richiesta } = opzioniChiamata;
    const opzioni = {
        ...richiesta,
        ...(automatica ? { headers: { ...richiesta.headers, [INTESTAZIONE_LETTURA_AUTOMATICA]: '1' } } : {}),
        ...(timeout > 0 ? { signal: conScadenza(richiesta.signal, timeout) } : {})
    };
    const { method = 'GET', body, headers, decodificaJson, signal, condividi = true } = opzioni;
    // La richiesta resta legata all'apertura delle impostazioni in cui parte, anche se poi ne comincia un'altra.
    const contesto = {
        ritentato: false, numero, apertura: sblocco ? chiaveSblocco : null,
        // Il limite predefinito si aggiunge alla partenza, così la lettura resta condivisibile.
        attesa: timeout === undefined && method === 'GET' ? ATTESA_LETTURA : 0
    };
    const condivisibile = condividi && method === 'GET' && body === undefined && !decodificaJson && !headers && !signal;
    if (!condivisibile) return eseguiRichiesta(url, opzioni, contesto);
    const chiave = contesto.apertura ? `${url}\n${contesto.apertura}` : url;
    let lettura = lettureInCorso.get(chiave);
    if (!lettura) {
        lettura = eseguiRichiesta(url, opzioni, contesto).finally(() => lettureInCorso.delete(chiave));
        lettureInCorso.set(chiave, lettura);
        return lettura;
    }
    // Chi si aggiunge riceve una copia, così nessun modulo modifica i dati letti da un altro.
    return lettura.then(dati => dati === null ? null : structuredClone(dati));
}

/**
 * {@return il segnale di chi chiama unito a una scadenza; un browser che non sa unirli conserva quello di chi chiama}
 */
function conScadenza(signal, timeout) {
    if (!AbortSignal.timeout || (signal && !AbortSignal.any)) return signal;
    const scadenza = AbortSignal.timeout(timeout);
    return signal ? AbortSignal.any([signal, scadenza]) : scadenza;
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
function daRitentare(res, dati, { protetta, csrf, aggiuntive }, { ritentato, apertura }) {
    return res.status === 403 && protetta && !csrf && !ritentato && dati?.codice !== CODICE_IMPOSTAZIONI_BLOCCATE
        && !aperturaCambiata(apertura, aggiuntive);
}

/**
 * Ritenta la modifica con un token CSRF nuovo e la chiave dell'apertura in cui era nata. Il rinnovo del token è
 * asincrono: se intanto l'apertura è cambiata, la modifica non riparte e chi ha chiamato riceve il 403.
 */
async function ritentaConNuovoToken(url, opzioni, contesto, rifiuto) {
    dimenticaTokenCsrf();
    const csrf = await leggiTokenCsrf();
    if (aperturaCambiata(contesto.apertura, opzioni.headers ?? {})) throw rifiuto;
    return eseguiRichiesta(url, { ...opzioni, csrf }, { ...contesto, ritentato: true });
}

/** {@return intestazioni della richiesta: le aggiuntive di chi chiama, la chiave dello sblocco, il token CSRF e il tipo} */
async function preparaIntestazioni({ aggiuntive, apertura, protetta, csrf, conCorpo, contentType }) {
    const headers = { ...aggiuntive, Accept: 'application/json' };
    if (legataAllApertura(apertura, aggiuntive)) headers[INTESTAZIONE_SBLOCCO] = apertura;
    if (protetta) {
        const { headerName, token } = csrf ?? await leggiTokenCsrf();
        headers[headerName] = token;
    }
    if (conCorpo && contentType != null) headers['Content-Type'] = contentType;
    return headers;
}

/**
 * Esegue una richiesta. {@code bodyJson} dice che il corpo è già una stringa JSON, da inviare così com'è; un altro
 * corpo con il tipo JSON si serializza qui, un FormData parte con il tipo che sceglie il browser.
 */
async function eseguiRichiesta(url, opzioni, contesto) {
    const {
        method = 'GET', body, bodyJson = false, contentType = 'application/json', headers: aggiuntive = {}, csrf,
        keepalive = false
    } = opzioni;
    const signal = contesto.attesa > 0 ? conScadenza(opzioni.signal, contesto.attesa) : opzioni.signal;
    const protetta = !METODI_SICURI.includes(method);
    const multipart = typeof FormData !== 'undefined' && body instanceof FormData;
    const conCorpo = body !== undefined && !multipart;
    const headers = await preparaIntestazioni({ aggiuntive, apertura: contesto.apertura, protetta, csrf, conCorpo, contentType });
    const payload = conCorpo && !bodyJson && contentType === 'application/json' ? JSON.stringify(body) : body;
    const inizio = { method, headers, body: payload };
    if (keepalive) inizio.keepalive = true;
    if (signal) inizio.signal = signal;
    const res = await fetch(url, inizio);
    return interpretaRisposta(url, res, { ...opzioni, signal, aggiuntive, protetta }, contesto);
}

/**
 * Legge la risposta: i dati JSON, null per un 204, l'errore del server come {@link ErroreHttp}. Un 403 che può
 * dipendere dal token CSRF riprova una volta la modifica.
 */
async function interpretaRisposta(url, res, opzioni, contesto) {
    if (res.status === 204) return null;
    const { decodificaJson, signal } = opzioni;
    const dati = await (decodificaJson ? res.text().then(decodificaJson) : res.json()).catch(() => null);
    // Annullata mentre arrivava il corpo: chi ha chiamato riceve l'annullamento, non un errore del server.
    signal?.throwIfAborted();
    if (daRitentare(res, dati, opzioni, contesto)) {
        const { aggiuntive, protetta, ...originali } = opzioni;
        return ritentaConNuovoToken(url, originali, contesto, new ErroreHttp(res.status, dati));
    }
    if (!res.ok) {
        const errore = new ErroreHttp(res.status, dati);
        if (errore.codice === CODICE_IMPOSTAZIONI_BLOCCATE) {
            pubblica(EVENTI.IMPOSTAZIONI_BLOCCATE, { url, messaggio: errore.message, richiesta: contesto.numero });
        }
        throw errore;
    }
    if (dati === null || res.redirected) throw new ErroreHttp(res.redirected ? 401 : 502);
    return dati;
}

/** Inizio della chiave di ogni bozza di comunicazione nel browser; segue l'account. */
export const PREFISSO_BOZZA = 'picus:bozza-comunicazione:';

/** Toglie dal browser le bozze delle comunicazioni, di qualunque account: su un computer condiviso non devono restare. */
function dimenticaBozze() {
    try {
        const memoria = globalThis.localStorage;
        for (const chiave of Object.keys(memoria ?? {})) {
            if (chiave.startsWith(PREFISSO_BOZZA)) memoria.removeItem(chiave);
        }
    } catch {
        // Memoria negata dal browser: non c'è nulla da togliere.
    }
}

/** Chiude la sessione, toglie le bozze dal browser e porta alla pagina di accesso. */
export async function esci() {
    try {
        await api('/api/auth/logout', { method: 'POST' });
    } catch (err) {
        if (err.stato !== 401) throw err;
    }
    dimenticaBozze();
    // L'editor può salvare ancora mentre la pagina si chiude: si ripulisce anche all'ultimo momento.
    globalThis.addEventListener?.('pagehide', dimenticaBozze, { once: true });
    location.assign('/login?logout');
}
