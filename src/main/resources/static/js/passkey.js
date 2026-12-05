/**
 * Passkey (#317) sugli endpoint WebAuthn standard di Spring Security: opzioni chieste al server, cerimonia affidata
 * al browser e risultato rimandato al server. I valori binari viaggiano in base64url, come vuole Spring Security.
 * Le regole (verifica dell'utente, sessione, ruolo, revoca) restano del server.
 */
import { api, ErroreHttp } from './area-client.js';

const MESSAGGI = {
    annullata: 'Operazione annullata. Puoi riprovare o usare la password.',
    nonRiconosciuta: 'Passkey non riconosciuta. Riprova o accedi con la password.',
    giaPresente: 'Questa passkey è già registrata per il tuo account.',
    generico: 'Passkey non disponibile in questo momento. Riprova o usa la password.'
};

/** Il browser sa creare e usare passkey: senza, restano password e recupero. */
export const passkeySupportate = () => typeof globalThis.PublicKeyCredential === 'function'
    && typeof globalThis.navigator?.credentials?.get === 'function';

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

/** Credenziale restituita dal browser nel formato JSON atteso da Spring Security. */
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

/** Solo percorsi dello stesso sito: un indirizzo esterno nella risposta non porta fuori da PICUS. */
export const destinazioneSicura = indirizzo => typeof indirizzo === 'string' && /^\/(?![/\\])/.test(indirizzo) ? indirizzo : '/';

/** Accesso con passkey: restituisce l'indirizzo da aprire dopo l'accesso. */
export async function accediConPasskey() {
    const opzioni = await api('/webauthn/authenticate/options', { method: 'POST' });
    const credenziale = await navigator.credentials.get({ publicKey: opzioniAccesso(opzioni) });
    try {
        const esito = await api('/login/webauthn', { method: 'POST', body: credenzialeJson(credenziale) });
        return destinazioneSicura(esito?.redirectUrl);
    } catch (causa) {
        throw causa instanceof ErroreHttp && causa.stato === 401 ? new PasskeyNonRiconosciuta(causa.message, { cause: causa }) : causa;
    }
}

/** Registra una nuova passkey per l'account corrente con il nome scelto. */
export async function registraPasskey(etichetta) {
    const opzioni = await api('/webauthn/register/options', { method: 'POST' });
    const credenziale = await navigator.credentials.create({ publicKey: opzioniCreazione(opzioni) });
    await api('/webauthn/register', { method: 'POST', body: { publicKey: { credential: credenzialeJson(credenziale), label: etichetta } } });
}

export const rimuoviPasskey = id => api(`/webauthn/register/${encodeURIComponent(id)}`, { method: 'DELETE' });

/** Passkey dell'account corrente: [{ id, etichetta, creataIl, ultimoUsoIl }]. */
export const elencoPasskey = () => api('/api/account/passkey');
