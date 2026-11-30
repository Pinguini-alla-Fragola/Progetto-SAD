import { api } from './area-client.js';
import { collegaRicercaComune } from './nuova-richiesta.js';

/** Modulo «Nuova OPT» del Banco: valida il comune scelto, crea l'organizzazione e aggiorna l'elenco account. */
export function collegaModuloNuovaOpt(form, aggiornaAccountBanco) {
    const button = form.querySelector('button[type="submit"]');
    const esito = form.querySelector('.picus-esito');
    const input = form.querySelector('#nuova-opt-cerca-comune');
    const stato = form.querySelector('#nuova-opt-aiuto-comune');
    const errore = form.querySelector('#nuova-opt-errore-comune');
    const select = form.elements.comune;
    const codici = new Set(Array.from(select.options, voce => voce.value).filter(Boolean));
    const selezioneRichiesta = 'Seleziona un comune dall’elenco.';
    const mostraErrore = testo => {
        errore.textContent = testo;
        if (testo) select.setAttribute('aria-invalid', 'true');
        else select.removeAttribute('aria-invalid');
    };

    collegaRicercaComune({ input, select, stato, form });
    input?.addEventListener('input', () => {
        select.value = '';
        mostraErrore('');
    });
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
        const dati = Object.fromEntries(new FormData(form));
        button.disabled = true;
        esito.textContent = 'Creazione in corso…';
        try {
            const risultato = await api('/api/opt', { method: 'POST', body: dati });
            esito.textContent = risultato.messaggio || 'Organizzazione partner registrata.';
            if (!risultato.erroreInvio) form.reset();
            await aggiornaAccountBanco().catch(() => {});
        } catch (causa) {
            const erroreComune = causa?.campi?.comune;
            if (erroreComune) {
                esito.textContent = '';
                mostraErrore(erroreComune);
                select.focus();
                return;
            }
            esito.textContent = causa?.stato ? causa.message : 'Connessione non disponibile. Riprova.';
            const campo = Object.keys(causa?.campi ?? {})[0];
            const inputErrato = campo ? form.elements.namedItem(campo) : null;
            inputErrato?.setAttribute('aria-invalid', 'true');
            inputErrato?.focus();
        } finally {
            button.disabled = false;
        }
    });
}
