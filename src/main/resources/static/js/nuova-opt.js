import { api } from './area-client.js';
import { conAttesa } from './attesa-pulsante.js';
import { messaggioErrore, mostraErroriForm, mostraEsito } from './esiti-form.js';
import { ripiega } from './registro-errori.js';

/** Modulo «Nuova OPT» del Banco: valida il comune scelto, crea l'organizzazione e aggiorna l'elenco account. */
export function collegaModuloNuovaOpt(form, aggiornaAccountBanco) {
    const button = form.querySelector('button[type="submit"]');
    const esito = form.querySelector('.picus-esito');
    const errore = form.querySelector('#nuova-opt-errore-comune');
    const select = form.elements.comune;
    const codici = new Set(Array.from(select.options, voce => voce.value).filter(Boolean));
    const selezioneRichiesta = 'Seleziona un comune dall’elenco.';
    const mostraErrore = testo => {
        errore.textContent = testo;
        if (testo) select.setAttribute('aria-invalid', 'true');
        else select.removeAttribute('aria-invalid');
    };

    select.addEventListener('input', () => mostraErrore(''));
    select.addEventListener('change', () => mostraErrore(''));
    select.addEventListener('invalid', () => mostraErrore(selezioneRichiesta));
    form.addEventListener('reset', () => mostraErrore(''));

    button.disabled = codici.size === 0;
    if (button.disabled) esito.textContent = 'Il catalogo dei comuni non è disponibile. Ricarica la pagina e riprova.';
    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (button.disabled) return;
        if (!codici.has(select.value)) {
            mostraErrore(selezioneRichiesta);
            select.focus();
            return;
        }

        mostraErrore('');
        for (const controllo of form.querySelectorAll('.form-control')) controllo.removeAttribute('aria-invalid');
        for (const vecchio of form.querySelectorAll('.errore-campo')) vecchio.remove();
        const dati = Object.fromEntries(new FormData(form));
        mostraEsito(esito, '');
        try {
            const risultato = await conAttesa(button, () => api('/api/opt', { method: 'POST', body: dati }),
                { fatto: 'Registrata' });
            if (!risultato) return;
            mostraEsito(esito, risultato.messaggio || 'Organizzazione partner registrata.', { errore: Boolean(risultato.erroreInvio) });
            if (!risultato.erroreInvio) form.reset();
            await aggiornaAccountBanco().catch(ripiega('Elenco Account non aggiornato dopo la registrazione'));
        } catch (causa) {
            const erroreComune = causa?.campi?.comune;
            if (erroreComune) {
                mostraErrore(erroreComune);
                select.focus();
                return;
            }
            mostraEsito(esito, messaggioErrore(causa), { errore: true, mostraLogin: causa?.stato === 401 });
            // Un errore su un campo si legge sotto il campo; accanto al pulsante restano solo gli altri.
            mostraErroriForm(form, causa?.campi);
        }
    });
}

/**
 * Scelta tra un account alla volta e «Da file CSV» nelle viste Nuova OPT e Nuovo operatore: mostra il modulo della
 * modalità scelta e nasconde l'altro, senza perdere quello che vi era stato scritto.
 *
 * @param {HTMLSelectElement | null} scelta select con le due modalità
 */
export function collegaModiCreazione(scelta) {
    const radice = scelta?.closest('.modi-creazione');
    if (!radice) return;
    const moduli = Array.from(radice.querySelectorAll('form[data-modo]'));
    const mostra = () => {
        for (const modulo of moduli) modulo.hidden = modulo.dataset.modo !== scelta.value;
        // Il report del CSV appartiene alla sua modalità.
        const rapporto = radice.querySelector('.rapporto-csv');
        if (rapporto && scelta.value !== 'csv') rapporto.hidden = true;
        else if (rapporto) rapporto.hidden = !rapporto.children.length;
    };
    scelta.addEventListener('change', mostra);
    mostra();
}
