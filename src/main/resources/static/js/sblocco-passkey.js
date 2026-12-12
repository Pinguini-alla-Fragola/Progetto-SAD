/**
 * Sblocco delle impostazioni del Banco con una passkey dell'account: opzioni dal server, conferma sul dispositivo
 * (impronta, volto o PIN) e risposta al server, che sblocca. Il dispositivo propone solo le passkey dell'account e il
 * server rifiuta le altre. Il pannello di sblocco decide quando offrirla e mostra l'esito.
 */
import { api } from './area-client.js';
import { credenzialeJson, messaggioPasskey, opzioniAccesso, passkeySupportate } from './passkey.js';

const URL_PASSKEY = '/api/impostazioni/sblocco/passkey';
const NON_USATA = 'La passkey non è stata usata. Riprova, oppure sblocca con la password delle impostazioni.';

/**
 * La passkey si offre solo se il server dice che l'account ne ha una e il browser le sa usare.
 *
 * @param {{passkey?: boolean} | null | undefined} stato stato dello sblocco dal server
 * @returns {boolean}
 */
export const offrePasskey = stato => stato?.passkey === true && passkeySupportate();

/**
 * Conferma l'identità con una passkey dell'account e sblocca le impostazioni per questa apertura.
 *
 * @param {CredentialsContainer} [credenziali] accesso alle credenziali del browser
 * @returns {Promise<{chiave: string}>} chiave dell'apertura data dal server
 */
export async function sbloccaConPasskey(credenziali = globalThis.navigator?.credentials) {
    const { publicKey } = await api(`${URL_PASSKEY}/opzioni`, { method: 'POST' });
    const credenziale = await credenziali.get({ publicKey: opzioniAccesso(publicKey) });
    return api(URL_PASSKEY, { method: 'POST', body: { credenziale: credenzialeJson(credenziale) } });
}

/**
 * Messaggio di uno sblocco con passkey non riuscito. Annullata, scaduta o senza una passkey dell'account sul
 * dispositivo: si può riprovare o usare la password. Gli altri casi come le altre cerimonie passkey.
 *
 * @param {unknown} causa errore del browser o del server
 * @returns {string}
 */
export function messaggioSbloccoPasskey(causa) {
    if (causa?.name === 'NotAllowedError' || causa?.name === 'AbortError') return NON_USATA;
    return messaggioPasskey(causa);
}
