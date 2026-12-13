/**
 * Preferenze sulle email nel profilo di OPT e operatori (#262): misurazione delle aperture complessive, attiva finché
 * l'account non se ne esclude, con conferma, e riattivabile subito sull'informativa in vigore letta con la pagina;
 * Termini accettati all'attivazione. Le email misurate portano qui con il link «preferenze del tuo account».
 */
import { api } from './area-client.js';
import { confermaOperazione } from './conferma.js';
import { dalGiorno, formattaDataOra, ilGiorno } from './formato-data.js';

const ENDPOINT = '/api/account/consensi';
const ENDPOINT_SCELTA = '/api/account/consensi/misurazione';
const CODICE_TESTI_CAMBIATI = 'TESTI_CAMBIATI';

/** Dopo la riattivazione: la misurazione dipende anche dal Banco e vale solo per alcuni avvisi. */
export const CONSENSO_REGISTRATO = 'Misurazione riattivata. Le aperture si contano solo negli avvisi di comunicazioni '
    + 'e promemoria del Banco, e solo se il Banco ha attivato la misurazione.';
export const ESCLUSIONE_REGISTRATA = 'Esclusione registrata: le prossime email partiranno senza immagine.';
export const INFORMATIVA_CAMBIATA = 'L’informativa è cambiata da quando hai aperto la pagina: rileggila e scegli di '
    + 'nuovo.';

/**
 * Stato della misurazione come lo mostra la riga, con la data dell'ultima scelta se c'è. Lo stato è neutro: la
 * scelta all'attivazione con la casella lasciata spuntata e una riattivazione dal profilo si leggono allo stesso modo.
 *
 * @param {{attiva: boolean, sceltaIl: string|null}} misurazione scelta letta dal server
 * @returns {{testo: string, tono: string}}
 */
export function descriviConsenso({ attiva, sceltaIl }) {
    const stato = attiva ? 'Attiva' : 'Esclusa';
    return { testo: sceltaIl ? `${stato} ${dalGiorno(formattaDataOra(sceltaIl))}` : stato, tono: attiva ? 'ok' : '' };
}

/**
 * Riga dei Termini: versione e data dell'accettazione, se c'è.
 *
 * @param {{accettati: boolean, versione: string|null, sceltaIl: string|null}} termini accettazione letta dal server
 */
export function descriviTermini({ accettati, versione, sceltaIl }) {
    return accettati ? ` accettati ${ilGiorno(formattaDataOra(sceltaIl))}, versione ${versione}.` : '';
}

const confermaEsclusione = () => confermaOperazione({
    titolo: 'Escluderti dalla misurazione delle aperture?',
    testo: 'Le prossime email partiranno senza immagine. Quelle già ricevute hanno la stessa immagine di tutti gli '
        + 'altri destinatari e restano nei totali anonimi.',
    azione: 'Escludimi', pericolo: true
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
        if (!consenso && !await confermaEsclusione()) return;
        occupa(true);
        esito.textContent = '';
        const versione = letta.misurazione.versioneInVigore;
        let cambiata = false;
        try {
            mostra(await api(ENDPOINT_SCELTA, { method: 'PUT', body: { consenso, versione } }));
            esito.textContent = consenso ? CONSENSO_REGISTRATO : ESCLUSIONE_REGISTRATA;
        } catch (errore) {
            cambiata = errore?.codice === CODICE_TESTI_CAMBIATI;
            esito.textContent = cambiata ? INFORMATIVA_CAMBIATA : errore.message;
        } finally {
            occupa(false);
        }
        // La riattivazione non è registrata: si rileggono le scelte con la versione nuova, l'avviso resta.
        if (cambiata) await rileggi();
    });
    riprova.addEventListener('click', () => void leggi());
    return leggi();
}
