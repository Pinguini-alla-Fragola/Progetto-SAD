import { EVENTI, pubblica } from './eventi-area.js';

/** Codice del 403 con cui il server segnala le impostazioni del Banco bloccate. */
export const CODICE_IMPOSTAZIONI_BLOCCATE = 'IMPOSTAZIONI_BLOCCATE';
/** Intestazione con la chiave dello sblocco delle impostazioni del Banco, che vale per una sola apertura. */
export const INTESTAZIONE_SBLOCCO = 'X-Sblocco-Impostazioni';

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
        // Le impostazioni bloccate non sono un permesso mancante: il testo del server dice come sbloccarle.
        const proprio = dati?.codice === CODICE_IMPOSTAZIONI_BLOCCATE ? messaggioServer : messaggi[stato];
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

/**
 * Chiama l'API. Una lettura uguale a una già in corso ne riceve il risultato; con `condividi: false` va comunque al
 * server, per esempio dopo una modifica che la lettura in corso potrebbe non vedere.
 */
export async function api(url, opzioni = {}) {
    const numero = ++ultimoNumero;
    const { method = 'GET', body, headers, decodificaJson, condividi = true } = opzioni;
    const condivisibile = condividi && method === 'GET' && body === undefined && !decodificaJson && !headers;
    if (!condivisibile) return eseguiRichiesta(url, opzioni, false, numero);
    const chiave = chiaveSblocco ? `${url}\n${chiaveSblocco}` : url;
    let lettura = lettureInCorso.get(chiave);
    if (!lettura) {
        lettura = eseguiRichiesta(url, opzioni, false, numero).finally(() => lettureInCorso.delete(chiave));
        lettureInCorso.set(chiave, lettura);
        return lettura;
    }
    // Chi si aggiunge riceve una copia, così nessun modulo modifica i dati letti da un altro.
    return lettura.then(dati => dati === null ? null : structuredClone(dati));
}

async function eseguiRichiesta(url, { method = 'GET', body, bodyJson = false, bodyJsonSerializzato = false, contentType = 'application/json', headers: aggiuntive = {}, csrf, decodificaJson, keepalive = false } = {}, ritentato = false, numero = ultimoNumero) {
    const headers = { ...aggiuntive, Accept: 'application/json' };
    if (chiaveSblocco && !(INTESTAZIONE_SBLOCCO in headers)) headers[INTESTAZIONE_SBLOCCO] = chiaveSblocco;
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
    // Un 403 su una modifica può dipendere da un token scaduto: si rilegge il token e si riprova una volta.
    if (res.status === 403 && protetta && !csrf && !ritentato) {
        dimenticaTokenCsrf();
        return eseguiRichiesta(url, { method, body, bodyJson: giaSerializzato, contentType, headers: aggiuntive, csrf, decodificaJson, keepalive }, true, numero);
    }
    if (res.status === 204) return null;
    const dati = await (decodificaJson ? res.text().then(decodificaJson) : res.json()).catch(() => null);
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
