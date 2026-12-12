/**
 * Preferenze sulle email nel profilo di OPT e operatori (#262): consenso alla misurazione delle aperture, che si dà
 * subito sull'informativa in vigore letta con la pagina e si revoca con conferma, e Termini accettati all'attivazione.
 * Le email misurate portano qui con il link «preferenze del tuo account».
 */
import { api } from './area-client.js';
import { confermaOperazione } from './conferma.js';
import { dalGiorno, formattaDataOra, ilGiorno } from './formato-data.js';

const ENDPOINT = '/api/account/consensi';
const ENDPOINT_SCELTA = '/api/account/consensi/misurazione';
const CODICE_TESTI_CAMBIATI = 'TESTI_CAMBIATI';

/** Dopo un consenso: la misurazione dipende anche dal Banco e vale solo per alcuni avvisi. */
export const CONSENSO_REGISTRATO = 'Consenso registrato. Le aperture si misurano solo negli avvisi di comunicazioni e '
    + 'promemoria del Banco, e solo se il Banco ha attivato la misurazione.';
export const INFORMATIVA_CAMBIATA = 'L’informativa è cambiata da quando hai aperto la pagina: rileggila e scegli di '
    + 'nuovo.';

/**
 * Stato del consenso come lo mostra la riga.
 *
 * @param {{attiva: boolean, consenso: boolean, sceltaIl: string|null}} misurazione scelta letta dal server
 * @returns {{testo: string, tono: string}}
 */
export function descriviConsenso({ attiva, consenso, sceltaIl }) {
    if (attiva) return { testo: `Consenso dato ${ilGiorno(formattaDataOra(sceltaIl))}`, tono: 'ok' };
    if (consenso) {
        // Consenso su un'informativa precedente: non vale più finché non lo si dà sul testo in vigore.
        return { testo: 'L’informativa è cambiata: per la misurazione serve di nuovo il tuo consenso.', tono: 'attesa' };
    }
    if (sceltaIl) return { testo: `Nessun consenso ${dalGiorno(formattaDataOra(sceltaIl))}`, tono: '' };
    return { testo: 'Nessun consenso', tono: '' };
}

/**
 * Riga dei Termini: versione e data dell'accettazione, se c'è.
 *
 * @param {{accettati: boolean, versione: string|null, sceltaIl: string|null}} termini accettazione letta dal server
 */
export function descriviTermini({ accettati, versione, sceltaIl }) {
    return accettati ? ` accettati ${ilGiorno(formattaDataOra(sceltaIl))}, versione ${versione}.` : '';
}

const confermaRevoca = () => confermaOperazione({
    titolo: 'Revocare il consenso alla misurazione?',
    testo: 'Le email che hai già ricevuto smettono subito di essere contate, anche se poi lo dai di nuovo.',
    azione: 'Revoca', pericolo: true
});

/**
 * Collega le preferenze sulle email della pagina, se ci sono.
 *
 * @param {Document} [documento] pagina con le preferenze
 * @returns {Promise<void>|undefined} la prima lettura
 */
export function collegaPreferenzeEmail(documento = document) {
    const sezione = documento.querySelector('[data-preferenze-email]');
    if (!sezione) return undefined;
    const byId = id => documento.getElementById(id);
    const leva = byId('leva-misurazione-account');
    const stato = byId('stato-misurazione-account');
    const riprova = byId('riprova-misurazione-account');
    const termini = byId('termini-account');
    const esito = byId('preferenze-email-esito');
    const collegamentoTermini = termini.querySelector('a');
    let letta = null;
    let inCorso = false;

    const mostra = consensi => {
        letta = consensi;
        const { testo, tono } = descriviConsenso(consensi.misurazione);
        stato.textContent = testo;
        if (tono) stato.dataset.tono = tono;
        else delete stato.dataset.tono;
        leva.setAttribute('aria-checked', String(consensi.misurazione.attiva));
        leva.hidden = false;
        riprova.hidden = true;
        termini.replaceChildren(collegamentoTermini, descriviTermini(consensi.termini));
    };
    const occupa = attivo => {
        inCorso = attivo;
        leva.disabled = attivo || !letta;
        if (attivo) leva.setAttribute('aria-busy', 'true');
        else leva.removeAttribute('aria-busy');
    };

    const leggi = async ({ conservaEsito = false } = {}) => {
        occupa(true);
        if (!conservaEsito) esito.textContent = '';
        riprova.hidden = true;
        try {
            mostra(await api(ENDPOINT, { condividi: false }));
        } catch (errore) {
            letta = null;
            stato.textContent = '';
            leva.hidden = true;
            riprova.hidden = false;
            esito.textContent = errore.message;
        } finally {
            occupa(false);
        }
    };

    const rileggi = () => leggi({ conservaEsito: true });

    leva.addEventListener('click', async () => {
        if (inCorso || !letta) return;
        const consenso = !letta.misurazione.attiva;
        if (!consenso && !await confermaRevoca()) return;
        occupa(true);
        esito.textContent = '';
        const versione = letta.misurazione.versioneInVigore;
        let cambiata = false;
        try {
            mostra(await api(ENDPOINT_SCELTA, { method: 'PUT', body: { consenso, versione } }));
            esito.textContent = consenso ? CONSENSO_REGISTRATO : 'Consenso revocato: nessuna email sarà più contata.';
        } catch (errore) {
            cambiata = errore?.codice === CODICE_TESTI_CAMBIATI;
            esito.textContent = cambiata ? INFORMATIVA_CAMBIATA : errore.message;
        } finally {
            occupa(false);
        }
        // Il consenso non è registrato: si rileggono le scelte con la versione nuova, l'avviso resta.
        if (cambiata) await rileggi();
    });
    riprova.addEventListener('click', () => void leggi());
    return leggi();
}
