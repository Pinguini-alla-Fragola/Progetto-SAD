/**
 * Referente dell'OPT, dalla scheda Referente del Profilo: la persona che il Banco può contattare. Il valore attuale
 * arriva già nella pagina; qui si salva il nuovo e si mostrano gli esiti accanto ai campi.
 */
import { api } from './area-client.js';
import { mostraErroriForm, mostraEsito, pulisciErroriForm } from './esiti-form.js';

const URL_REFERENTE = '/api/opt/profilo/referente';
const CAMPI = { nome: 'Indica il nome del referente', cognome: 'Indica il cognome del referente' };

/**
 * @param {Document} [doc]
 * @param {{api?: typeof api}} [dipendenze] sostituibili nei test
 */
export function collegaReferenteOpt(doc = document, { api: chiamata = api } = {}) {
    const modulo = doc.getElementById('modulo-referente-opt');
    if (!modulo) return;
    const esito = modulo.querySelector('.picus-esito');
    const invio = modulo.querySelector('button[type="submit"]');
    const campo = nome => modulo.elements.namedItem(nome);

    modulo.addEventListener('submit', async event => {
        event.preventDefault();
        if (invio.disabled) return;
        pulisciErroriForm(modulo);
        const valori = Object.fromEntries(Object.keys(CAMPI).map(nome => [nome, campo(nome).value.trim()]));
        const mancanti = Object.fromEntries(Object.entries(CAMPI).filter(([nome]) => !valori[nome]));
        if (Object.keys(mancanti).length) {
            mostraEsito(esito, '');
            mostraErroriForm(modulo, mancanti);
            return;
        }
        invio.disabled = true;
        mostraEsito(esito, 'Salvataggio del referente…');
        try {
            const salvato = await chiamata(URL_REFERENTE, { method: 'PUT', body: valori });
            for (const nome of Object.keys(CAMPI)) campo(nome).value = salvato?.[nome] ?? valori[nome];
            mostraEsito(esito, 'Referente salvato: il Banco vede subito il nuovo nome.');
        } catch (causa) {
            if (Object.keys(causa?.campi ?? {}).some(nome => nome in CAMPI)) {
                mostraEsito(esito, '');
                mostraErroriForm(modulo, causa.campi);
            } else {
                mostraEsito(esito, causa?.message || 'Impossibile salvare il referente. Riprova.',
                    { errore: true, mostraLogin: causa?.stato === 401 });
            }
        } finally {
            invio.disabled = false;
        }
    });
}
