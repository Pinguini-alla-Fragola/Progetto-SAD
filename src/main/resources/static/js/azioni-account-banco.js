/**
 * Azioni della scheda Account del Banco oltre a revoca e reinvio: il cambio dell'email di accesso di un'OPT e la
 * riattivazione di un account revocato. Qui stanno i testi delle conferme e il modulo del cambio email; l'elenco
 * (account-banco.js) aggiorna righe ed esiti.
 */
import { api } from './area-client.js';
import { mostraErroriForm, pulisciErroriForm } from './esiti-form.js';

const FORMATO_GIORNO = new Intl.DateTimeFormat('it-IT', { dateStyle: 'long', timeZone: 'Europe/Rome' });
/** Nome di un errore del modulo che non riguarda un campo: compare accanto ai pulsanti. */
const ERRORE_DEL_MODULO = 'modulo';

const giorno = valore => {
    const data = valore ? new Date(valore) : null;
    return data && !Number.isNaN(data.getTime()) ? FORMATO_GIORNO.format(data) : null;
};

/**
 * Che cosa ritrova un account revocato se il Banco lo riattiva, dagli attributi della sua riga: un'OPT ritrova il
 * profilo entro la conservazione e riparte con il profilo vuoto dopo.
 *
 * @param {{ ruolo?: string, conservatoFino?: string, profiloConservato?: string }} dati attributi della riga
 * @returns {string} testo per la scheda e per la conferma
 */
export function descriviConservazione({ ruolo, conservatoFino, profiloConservato }) {
    if (ruolo !== 'OPT') return 'L’operatore tornerà a entrare con un nuovo accesso.';
    const fine = giorno(conservatoFino);
    if (profiloConservato === 'false') {
        return `La conservazione del profilo è finita${fine ? ' il ' + fine : ''}: `
            + 'riattivata, l’organizzazione ripartirà con sede, orari, foto e referente vuoti.';
    }
    return fine ? `Profilo conservato fino al ${fine}: riattivata, l’organizzazione lo ritroverà.`
        : 'Riattivata, l’organizzazione ritroverà il suo profilo.';
}

/** Dati del dialog di conferma della riattivazione. */
export function confermaRiattivazione(dati) {
    return {
        titolo: dati.ruolo === 'OPT' ? 'Riattivare l’accesso all’organizzazione?' : 'Riattivare l’accesso all’operatore?',
        richiesta: [dati.nome, dati.email].filter(Boolean).join(' · '),
        testo: descriviConservazione(dati) + ' Le sessioni e i link di prima della revoca restano annullati; '
            + 'chi non aveva ancora attivato l’account riceverà un nuovo link di attivazione.',
        azione: 'Riattiva accesso'
    };
}

/** Dati del dialog di conferma del cambio email, diversi per un'OPT attiva e per una in attesa di attivazione. */
export function confermaCambioEmail(dati, nuova) {
    return {
        titolo: 'Cambiare l’email di accesso?',
        richiesta: `${dati.nome}: da ${dati.email} a ${nuova}`,
        testo: dati.stato === 'ATTIVO'
            ? 'L’organizzazione entrerà con il nuovo indirizzo e la password di sempre. I link già inviati al vecchio indirizzo smettono di valere.'
            : 'Il link di attivazione partirà verso il nuovo indirizzo; quello inviato al vecchio smette di valere.',
        azione: 'Cambia email'
    };
}

/** Errore da mostrare sul campo prima di chiedere la conferma, oppure null se l'indirizzo si può inviare. */
function erroreEmail(campo, attuale) {
    const email = campo.value.trim();
    if (!email) return 'Indica il nuovo indirizzo email';
    if (campo.validity?.typeMismatch) return 'Inserisci un indirizzo email valido';
    if (email.toLowerCase() === String(attuale ?? '').toLowerCase()) {
        return 'È già l’indirizzo di accesso di questa organizzazione';
    }
    return null;
}

/**
 * Collega il modulo del cambio email nella scheda Account: si apre sotto il suo pulsante, controlla l'indirizzo,
 * chiede una conferma esplicita e mostra sui campi gli esiti del server (dati non validi, indirizzo già usato,
 * account cambiato nel frattempo, permesso negato).
 *
 * @param {HTMLElement | null} scheda dialog della scheda Account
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
            const esito = await chiamata(`/api/opt/${encodeURIComponent(dati.id)}/email`, { method: 'PUT', body: { email } });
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
