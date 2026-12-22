/**
 * Azioni del dettaglio di un account del Banco oltre a revoca e reinvio: il cambio dell'email di accesso di un'OPT o
 * di un operatore e la riattivazione di un account revocato. Qui stanno i testi delle conferme e il modulo del cambio
 * email; l'elenco (account-banco.js) aggiorna righe ed esiti.
 */
import { api } from './area-client.js';
import { el } from './dom.js';
import { mostraErroriForm, pulisciErroriForm } from './esiti-form.js';
import { alGiorno, ilGiorno } from './formato-data.js';

const FORMATO_GIORNO = new Intl.DateTimeFormat('it-IT', { dateStyle: 'long', timeZone: 'Europe/Rome' });
/** Nome di un errore del modulo che non riguarda un campo: compare accanto ai pulsanti. */
const ERRORE_DEL_MODULO = 'modulo';

const giorno = valore => {
    const data = valore ? new Date(valore) : null;
    return data && !Number.isNaN(data.getTime()) ? FORMATO_GIORNO.format(data) : null;
};

/**
 * Che cosa ritrova un account revocato se il Banco lo riattiva, dai dati letti dal server: un'OPT ritrova il
 * profilo entro la conservazione e riparte con il profilo vuoto dopo; un operatore, dopo, riparte dal solo comune
 * scelto dal Banco, senza i comuni di lavoro che aveva indicato.
 *
 * @param {{ ruolo?: string, conservatoFino?: string, profiloConservato?: boolean }} dati account letto dal server
 * @returns {string} testo per la scheda e per la conferma
 */
export function descriviConservazione({ ruolo, conservatoFino, profiloConservato }) {
    const fine = giorno(conservatoFino);
    if (ruolo !== 'OPT') {
        return profiloConservato === false
            ? `La conservazione dei dati è finita${fine ? ' ' + ilGiorno(fine) : ''}: riattivato, l’operatore tornerà `
                + 'a entrare con un nuovo accesso e ripartirà dal solo comune scelto dal Banco.'
            : 'L’operatore tornerà a entrare con un nuovo accesso.';
    }
    if (profiloConservato === false) {
        return `La conservazione del profilo è finita${fine ? ' ' + ilGiorno(fine) : ''}: `
            + 'riattivata, l’organizzazione ripartirà con sede, foto e referente vuoti.';
    }
    return fine ? `Profilo conservato fino ${alGiorno(fine)}: riattivata, l’organizzazione lo ritroverà.`
        : 'Riattivata, l’organizzazione ritroverà il suo profilo.';
}

/** Dati del dialog di conferma della riattivazione. */
export function confermaRiattivazione(dati) {
    return {
        titolo: `Riattivare l’accesso di ${dati.nome}?`,
        testo: descriviConservazione(dati),
        azione: 'Riattiva'
    };
}

/** Dati del dialog di conferma del cambio email, diversi per un account attivo e per uno in attesa di attivazione. */
export function confermaCambioEmail(dati, nuova) {
    return {
        titolo: `Cambiare l’email di accesso di ${dati.nome}?`,
        testo: dati.stato === 'ATTIVO'
            ? `Da ora entrerà con ${nuova} e la password di sempre. I link inviati al vecchio indirizzo smettono di valere.`
            : `Il link di attivazione partirà verso ${nuova}; quello inviato al vecchio indirizzo smette di valere.`,
        azione: 'Cambia'
    };
}

/** Errore da mostrare sul campo prima di chiedere la conferma, oppure null se l'indirizzo si può inviare. */
function erroreEmail(campo, attuale) {
    const email = campo.value.trim();
    if (!email) return 'Indica il nuovo indirizzo email';
    if (campo.validity?.typeMismatch) return 'Inserisci un indirizzo email valido';
    if (email.toLowerCase() === String(attuale ?? '').toLowerCase()) {
        return 'È già l’indirizzo di accesso di questo account';
    }
    return null;
}

/**
 * Sezione del dettaglio con l'email di accesso, il pulsante «Modifica» e il modulo nascosto del cambio, come la legge
 * {@link collegaModificaEmail}.
 *
 * @returns {HTMLElement} sezione da mettere nel pannello dell'account
 */
export function sezioneModificaEmail() {
    const sezione = el('div', null, 'pannello-azione');
    const testo = el('div');
    testo.append(el('strong', 'Email di accesso'), el('p', 'Qui arrivano i link di attivazione e di recupero.'));
    const apri = el('button', 'Modifica', 'btn btn-secondary btn-sm');
    apri.type = 'button';
    apri.setAttribute('data-apri-modifica-email', '');
    apri.setAttribute('aria-expanded', 'false');
    apri.setAttribute('aria-controls', 'account-email-modulo');
    const modulo = el('form', null, 'picus-form account-email-modulo');
    modulo.id = 'account-email-modulo';
    modulo.noValidate = true;
    modulo.hidden = true;
    const etichetta = el('label', 'Nuova email di accesso', 'campo');
    const campo = el('input', null, 'form-control');
    Object.assign(campo, { name: 'email', type: 'email', maxLength: 254, autocomplete: 'off', spellcheck: false, required: true });
    etichetta.append(campo);
    const pulsanti = el('div', null, 'form-submit');
    const invio = el('button', 'Cambia email', 'btn btn-primary btn-sm');
    invio.type = 'submit';
    const annulla = el('button', 'Annulla', 'btn btn-ghost btn-sm');
    annulla.type = 'button';
    annulla.setAttribute('data-annulla-modifica-email', '');
    pulsanti.append(invio, annulla);
    modulo.append(etichetta, pulsanti);
    sezione.append(testo, apri, modulo);
    return sezione;
}

/**
 * Collega il modulo del cambio email nel dettaglio dell'account: si apre sotto il suo pulsante, controlla l'indirizzo,
 * chiede una conferma esplicita e mostra sui campi gli esiti del server (dati non validi, indirizzo già usato,
 * account cambiato nel frattempo, permesso negato).
 *
 * @param {HTMLElement | null} scheda sezione con il pulsante e il modulo
 * @param {{
 *   accountAperto: () => (Record<string, string> | null),
 *   conferma: (dati: object) => Promise<boolean> | boolean,
 *   dopoCambio: (id: string, esito: object) => void,
 *   chiamata?: typeof api
 * }} opzioni dati dell'account mostrato, conferma, aggiornamento dell'elenco e chiamata al server
 * @returns {{ chiudi: () => void }} richiude il modulo, per esempio quando si apre un altro account
 */
export function collegaModificaEmail(scheda, { accountAperto, conferma, dopoCambio, chiamata = api }) {
    const apri = scheda?.querySelector('button[data-apri-modifica-email]');
    const modulo = scheda?.querySelector('#account-email-modulo');
    if (!apri || !modulo) return { chiudi: () => {} };
    const campo = modulo.elements.namedItem('email');
    const invio = modulo.querySelector('button[type="submit"]');

    const mostra = aperto => {
        modulo.hidden = !aperto;
        apri.setAttribute('aria-expanded', String(aperto));
        pulisciErroriForm(modulo);
        campo.value = '';
        if (aperto) campo.focus();
    };

    apri.addEventListener('click', () => mostra(modulo.hidden));
    modulo.querySelector('button[data-annulla-modifica-email]')?.addEventListener('click', () => {
        mostra(false);
        apri.focus();
    });

    modulo.addEventListener('submit', async event => {
        event.preventDefault();
        const dati = accountAperto();
        if (!dati?.id || invio.disabled) return;
        pulisciErroriForm(modulo);
        const errore = erroreEmail(campo, dati.email);
        if (errore) return mostraErroriForm(modulo, { email: errore });
        const email = campo.value.trim();
        if (!await conferma(confermaCambioEmail(dati, email))) return;
        invio.disabled = true;
        try {
            const risorsa = dati.ruolo === 'OPERATORE' ? 'operatori' : 'opt';
            const esito = await chiamata(`/api/${risorsa}/${encodeURIComponent(dati.id)}/email`, { method: 'PUT', body: { email } });
            mostra(false);
            apri.focus();
            dopoCambio(dati.id, esito);
        } catch (causa) {
            const messaggio = causa?.messaggioServer || causa?.message || 'Impossibile cambiare l’email. Riprova.';
            mostraErroriForm(modulo, causa?.campi?.email ? { email: causa.campi.email } : { [ERRORE_DEL_MODULO]: messaggio });
        } finally {
            invio.disabled = false;
        }
    });

    return { chiudi: () => mostra(false) };
}
