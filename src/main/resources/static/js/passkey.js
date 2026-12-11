/**
 * Collega le cerimonie WebAuthn del browser alle API di accesso e gestione delle passkey di PICUS.
 * I valori binari viaggiano in base64url. Il server verifica la risposta e gestisce la sessione.
 */
import { api, dimenticaTokenCsrf, ErroreHttp } from './area-client.js';

const API_GESTIONE = '/api/utenze/passkey';

const MESSAGGI = {
    annullata: 'Operazione annullata. Puoi riprovare o usare la password.',
    nonRiconosciuta: 'Passkey non riconosciuta. Riprova o accedi con la password.',
    giaPresente: 'Questa passkey è già registrata per il tuo account.',
    generico: 'Passkey non disponibile in questo momento. Riprova o usa la password.'
};

/** @param {'get'|'create'} operazione verifica l'accesso e lo sblocco (get) oppure la registrazione (create). */
export const passkeySupportate = (operazione = 'get') => typeof globalThis.PublicKeyCredential === 'function'
    && typeof globalThis.navigator?.credentials?.[operazione] === 'function';

export function daBase64Url(testo) {
    const base64 = testo.replaceAll('-', '+').replaceAll('_', '/').padEnd(Math.ceil(testo.length / 4) * 4, '=');
    return Uint8Array.from(atob(base64), carattere => carattere.charCodeAt(0)).buffer;
}

export function aBase64Url(buffer) {
    const testo = String.fromCharCode(...new Uint8Array(buffer));
    return btoa(testo).replaceAll('+', '-').replaceAll('/', '_').replaceAll('=', '');
}

const conIdBinario = credenziali => (credenziali ?? []).map(credenziale => ({ ...credenziale, id: daBase64Url(credenziale.id) }));

/** Opzioni di registrazione del server pronte per navigator.credentials.create. */
export function opzioniCreazione(opzioni) {
    return {
        ...opzioni,
        challenge: daBase64Url(opzioni.challenge),
        user: { ...opzioni.user, id: daBase64Url(opzioni.user.id) },
        excludeCredentials: conIdBinario(opzioni.excludeCredentials)
    };
}

/** Opzioni di accesso del server pronte per navigator.credentials.get. */
export function opzioniAccesso(opzioni) {
    return { ...opzioni, challenge: daBase64Url(opzioni.challenge), allowCredentials: conIdBinario(opzioni.allowCredentials) };
}

const opzionale = buffer => buffer ? aBase64Url(buffer) : undefined;

/** Serializza la risposta di registrazione o di accesso nel formato JSON WebAuthn. */
export function credenzialeJson(credenziale) {
    const { response: risposta } = credenziale;
    const comune = {
        id: credenziale.id,
        rawId: aBase64Url(credenziale.rawId),
        type: credenziale.type,
        clientExtensionResults: credenziale.getClientExtensionResults?.() ?? {},
        authenticatorAttachment: credenziale.authenticatorAttachment ?? undefined
    };
    const datiRisposta = risposta.attestationObject
        ? { attestationObject: aBase64Url(risposta.attestationObject), transports: risposta.getTransports?.() ?? [] }
        : { authenticatorData: aBase64Url(risposta.authenticatorData), signature: aBase64Url(risposta.signature),
            userHandle: opzionale(risposta.userHandle) };
    return { ...comune, response: { clientDataJSON: aBase64Url(risposta.clientDataJSON), ...datiRisposta } };
}

/** Il server ha rifiutato la passkey presentata per l'accesso: non è una sessione scaduta. */
export class PasskeyNonRiconosciuta extends Error {
    name = 'PasskeyNonRiconosciuta';
}

// Sessione terminata e troppi tentativi hanno già un testo chiaro per stato; per il resto vale quello del server.
const STATI_CON_TESTO_PROPRIO = new Set([401, 429]);

/** Messaggio da mostrare per un errore del browser o del server durante una cerimonia passkey. */
export function messaggioPasskey(causa) {
    if (causa?.name === 'NotAllowedError' || causa?.name === 'AbortError') return MESSAGGI.annullata;
    if (causa?.name === 'InvalidStateError') return MESSAGGI.giaPresente;
    if (causa instanceof PasskeyNonRiconosciuta) return MESSAGGI.nonRiconosciuta;
    if (causa instanceof ErroreHttp) {
        return STATI_CON_TESTO_PROPRIO.has(causa.stato) ? causa.message : causa.messaggioServer || MESSAGGI.generico;
    }
    return MESSAGGI.generico;
}

/**
 * L'accesso apre una nuova sessione. La dashboard leggerà il token CSRF della nuova sessione. Con {@code restaConnesso}
 * il dispositivo resta connesso anche dopo la chiusura di PICUS.
 */
export async function accediConPasskey(restaConnesso = false) {
    const { publicKey } = await api('/api/auth/passkey/opzioni', { method: 'POST' });
    const credenziale = await navigator.credentials.get({ publicKey: opzioniAccesso(publicKey) });
    try {
        const esito = await api('/api/auth/passkey/accesso', { method: 'POST', body: corpoAccesso(credenzialeJson(credenziale), restaConnesso) });
        dimenticaTokenCsrf();
        return esito?.destinazione ?? null;
    } catch (causa) {
        throw causa instanceof ErroreHttp && causa.stato === 401 ? new PasskeyNonRiconosciuta(causa.message, { cause: causa }) : causa;
    }
}

/** Corpo dell'accesso: la scelta di restare connessi c'è solo se l'utente l'ha fatta. */
export const corpoAccesso = (credenziale, restaConnesso = false) =>
    (restaConnesso === true ? { credenziale, restaConnesso: true } : { credenziale });

/** Registra una nuova passkey per l'account corrente con il nome scelto. */
export async function registraPasskey(etichetta, password) {
    const { publicKey } = await api(`${API_GESTIONE}/registrazione/opzioni`, { method: 'POST', body: { password, etichetta }, sblocco: true });
    const credenziale = await navigator.credentials.create({ publicKey: opzioniCreazione(publicKey) });
    await api(`${API_GESTIONE}/registrazione/conferma`, { method: 'POST', body: { credenziale: credenzialeJson(credenziale) }, sblocco: true });
}

/** Cambia il nome di una passkey dell'account: la password non serve. */
export const rinominaPasskey = (id, etichetta) =>
    api(`${API_GESTIONE}/${encodeURIComponent(id)}/etichetta`, { method: 'PUT', body: { etichetta }, sblocco: true });

/** Rimuove la passkey selezionata dopo la verifica della password dell'account. */
export const rimuoviPasskey = (id, password) =>
    api(`${API_GESTIONE}/${encodeURIComponent(id)}/rimozione`, { method: 'POST', body: { password }, sblocco: true });

/** Passkey dell'account corrente: [{ id, etichetta, creataIl, ultimoUsoIl }]. */
export const elencoPasskey = ({ automatica = false, signal } = {}) =>
    api(API_GESTIONE, { condividi: false, sblocco: true, automatica, ...(signal ? { signal } : {}) });
