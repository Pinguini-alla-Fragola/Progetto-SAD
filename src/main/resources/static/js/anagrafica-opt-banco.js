/**
 * Denominazione e comune di un'OPT nel dettaglio dell'account del Banco: l'OPT li vede nel suo profilo ma solo il
 * Banco li cambia. Il modulo si apre sotto il suo pulsante, come quello dell'email; i comuni sono quelli del modulo
 * «Nuova OPT», con lo stesso campo di ricerca.
 */
import { api } from './area-client.js';
import { collegaCampoComune } from './campo-comune.js';
import { el } from './dom.js';
import { mostraErroriForm, pulisciErroriForm } from './esiti-form.js';

/** Nome di un errore del modulo che non riguarda un campo: compare accanto ai pulsanti. */
const ERRORE_DEL_MODULO = 'modulo';
const ID_MODULO = 'account-anagrafica-modulo';

/** Dati del dialog di conferma quando cambia il comune: la sede salvata dall'OPT non vale più. */
export function confermaCambioComune(dati, comune) {
    return {
        titolo: `Spostare ${dati.nome} a ${comune}?`,
        testo: 'La sede indicata dall’organizzazione nel suo profilo si cancella: dovrà indicarla di nuovo nel nuovo '
            + 'comune. La foto resta.',
        azione: 'Cambia comune'
    };
}

/** Errori da mostrare sui campi prima di inviare, oppure null se il modulo si può inviare. */
export function erroriAnagrafica({ nome, comune }, attuale) {
    const errori = {};
    if (!nome.trim()) errori.nome = 'Indica la denominazione';
    if (!comune) errori.comune = 'Scegli il comune della sede';
    if (Object.keys(errori).length) return errori;
    if (nome.trim() === attuale.nome && comune === attuale.comuneCodice) {
        return { [ERRORE_DEL_MODULO]: 'Denominazione e comune sono già questi.' };
    }
    return null;
}

/**
 * Sezione del dettaglio con il pulsante «Modifica» e il modulo nascosto, come la legge
 * {@link collegaModificaAnagrafica}.
 *
 * @param {HTMLSelectElement | null} comuni select dei comuni da copiare, quella del modulo «Nuova OPT»
 * @returns {HTMLElement} sezione da mettere nel pannello di un'OPT
 */
export function sezioneModificaAnagrafica(comuni) {
    const sezione = el('div', null, 'pannello-azione');
    const testo = el('div');
    testo.append(el('strong', 'Denominazione e comune'), el('p', 'L’organizzazione li vede nel profilo ma non può cambiarli.'));
    const apri = el('button', 'Modifica', 'btn btn-secondary btn-sm');
    apri.type = 'button';
    apri.setAttribute('data-apri-modifica-anagrafica', '');
    apri.setAttribute('aria-expanded', 'false');
    apri.setAttribute('aria-controls', ID_MODULO);
    const modulo = el('form', null, 'picus-form account-email-modulo');
    modulo.id = ID_MODULO;
    modulo.noValidate = true;
    modulo.hidden = true;
    const etichettaNome = el('label', 'Denominazione', 'campo');
    const nome = el('input', null, 'form-control');
    Object.assign(nome, { name: 'nome', type: 'text', maxLength: 200, autocomplete: 'off', required: true });
    etichettaNome.append(nome);
    const campoComune = el('div', null, 'campo');
    const etichettaComune = el('label', 'Comune della sede');
    etichettaComune.htmlFor = 'account-anagrafica-comune';
    const select = el('select', null, 'form-control');
    Object.assign(select, { id: 'account-anagrafica-comune', name: 'comune', required: true });
    // Diventa il campo con la ricerca dei comuni alla prima apertura: il menu a tendina delle altre scelte non lo tocca.
    select.dataset.campoComune = '';
    select.append(...[...(comuni?.options ?? [])].map(opzione => opzione.cloneNode(true)));
    if (!select.options?.length) {
        const vuota = el('option', 'Seleziona un comune');
        vuota.value = '';
        select.append(vuota);
    }
    campoComune.append(etichettaComune, select);
    const pulsanti = el('div', null, 'form-submit');
    const invio = el('button', 'Salva', 'btn btn-primary btn-sm');
    invio.type = 'submit';
    const annulla = el('button', 'Annulla', 'btn btn-ghost btn-sm');
    annulla.type = 'button';
    annulla.setAttribute('data-annulla-modifica-anagrafica', '');
    pulsanti.append(invio, annulla);
    modulo.append(etichettaNome, campoComune, pulsanti);
    sezione.append(testo, apri, modulo);
    return sezione;
}

/**
 * Collega il modulo di denominazione e comune: si apre con i valori attuali, chiede conferma solo se cambia il comune
 * e mostra sui campi gli esiti del server.
 *
 * @param {HTMLElement | null} scheda sezione con il pulsante e il modulo
 * @param {{
 *   accountAperto: () => (Record<string, string> | null),
 *   conferma: (dati: object) => Promise<boolean> | boolean,
 *   dopoCambio: (id: string, esito: object) => void,
 *   chiamata?: typeof api,
 *   collegaComune?: typeof collegaCampoComune
 * }} opzioni dati dell'account mostrato, conferma, aggiornamento dell'elenco e dipendenze sostituibili nei test
 * @returns {{ chiudi: () => void }} richiude il modulo, per esempio quando si apre un altro account
 */
export function collegaModificaAnagrafica(scheda, {
    accountAperto, conferma, dopoCambio, chiamata = api, collegaComune = collegaCampoComune
}) {
    const apri = scheda?.querySelector('button[data-apri-modifica-anagrafica]');
    const modulo = scheda?.querySelector('#' + ID_MODULO);
    if (!apri || !modulo) return { chiudi: () => {} };
    const nome = modulo.elements.namedItem('nome');
    const comune = modulo.elements.namedItem('comune');
    const invio = modulo.querySelector('button[type="submit"]');
    let comuneCollegato = false;

    const mostra = aperto => {
        modulo.hidden = !aperto;
        apri.setAttribute('aria-expanded', String(aperto));
        pulisciErroriForm(modulo);
        if (!aperto) return;
        // Il campo con ricerca nasce alla prima apertura: finché il modulo resta chiuso non serve.
        if (!comuneCollegato) {
            collegaComune(comune);
            comuneCollegato = true;
        }
        const dati = accountAperto() ?? {};
        nome.value = dati.nome ?? '';
        comune.value = dati.comuneCodice ?? '';
        comune.dispatchEvent(new Event('change'));
        nome.focus();
    };

    apri.addEventListener('click', () => mostra(modulo.hidden));
    modulo.querySelector('button[data-annulla-modifica-anagrafica]')?.addEventListener('click', () => {
        mostra(false);
        apri.focus();
    });

    modulo.addEventListener('submit', async event => {
        event.preventDefault();
        const dati = accountAperto();
        if (!dati?.id || invio.disabled) return;
        pulisciErroriForm(modulo);
        const valori = { nome: nome.value, comune: comune.value };
        const errori = erroriAnagrafica(valori, dati);
        if (errori) return mostraErroriForm(modulo, errori);
        if (valori.comune !== dati.comuneCodice) {
            const nomeComune = comune.selectedOptions?.[0]?.dataset.nome || comune.selectedOptions?.[0]?.textContent || '';
            if (!await conferma(confermaCambioComune(dati, nomeComune.trim()))) return;
        }
        invio.disabled = true;
        try {
            const esito = await chiamata(`/api/opt/${encodeURIComponent(dati.id)}/anagrafica`, {
                method: 'PUT', body: { nome: valori.nome.trim(), comune: valori.comune }
            });
            mostra(false);
            apri.focus();
            dopoCambio(dati.id, esito);
        } catch (causa) {
            const campi = Object.fromEntries(['nome', 'comune'].filter(c => causa?.campi?.[c]).map(c => [c, causa.campi[c]]));
            const messaggio = causa?.messaggioServer || causa?.message || 'Impossibile salvare. Riprova.';
            mostraErroriForm(modulo, Object.keys(campi).length ? campi : { [ERRORE_DEL_MODULO]: messaggio });
        } finally {
            invio.disabled = false;
        }
    });

    return { chiudi: () => mostra(false) };
}
