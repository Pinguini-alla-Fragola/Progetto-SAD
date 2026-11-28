import { api, ErroreHttp } from './area-client.js';

const MESSAGGIO_RETE = 'Connessione non disponibile. Riprova.';
const MESSAGGIO_TROPPE_RICHIESTE = 'Hai fatto troppe richieste per questo indirizzo. Riprova tra qualche minuto.';
const LINK_NON_VALIDO = 410;

/** Il server dà già un messaggio leggibile; il limite di richieste ha il suo testo, perché non dura un minuto. */
function messaggioErrore(causa) {
    if (causa?.stato === 429) return MESSAGGIO_TROPPE_RICHIESTE;
    return causa instanceof ErroreHttp ? causa.message : MESSAGGIO_RETE;
}

/** Richiesta del link: la risposta è la stessa per ogni indirizzo, quindi non dice se l'account esiste. */
const richiesta = document.getElementById('richiesta-recupero');
if (richiesta) {
    richiesta.addEventListener('submit', async (event) => {
        event.preventDefault();
        const button = richiesta.querySelector('button[type="submit"]');
        const esito = document.getElementById('esito');
        button.disabled = true;
        esito.textContent = '';
        try {
            const risultato = await api(richiesta.dataset.endpoint, { method: 'POST', body: Object.fromEntries(new FormData(richiesta)) });
            esito.textContent = risultato.messaggio || 'Richiesta inviata.';
            richiesta.reset();
        } catch (causa) {
            esito.textContent = messaggioErrore(causa);
        } finally {
            button.disabled = false;
        }
    });
}

const cambio = document.getElementById('cambio-password');
if (cambio) {
    const campi = cambio.querySelector('fieldset');
    const button = cambio.querySelector('button[type="submit"]');
    const esito = document.getElementById('esito');
    const errore = document.getElementById('errore-password');
    const erroreConferma = document.getElementById('errore-conferma-password');
    const password = cambio.elements.nuovaPassword;
    const conferma = cambio.elements.confermaPassword;
    let inCorso = false;

    function aggiornaConferma() {
        const compilate = password.value !== '' && conferma.value !== '';
        const diverse = compilate && password.value !== conferma.value;
        const testo = diverse ? 'Le password non coincidono.' : '';
        if (erroreConferma.textContent !== testo) erroreConferma.textContent = testo;
        if (diverse) conferma.setAttribute('aria-invalid', 'true');
        else conferma.removeAttribute('aria-invalid');
        const valide = compilate && !diverse;
        button.disabled = inCorso || campi.disabled || !valide;
        return valide;
    }

    function pulisciErrorePassword() {
        errore.hidden = true;
        password.removeAttribute('aria-invalid');
    }

    password.addEventListener('input', () => {
        pulisciErrorePassword();
        aggiornaConferma();
    });
    conferma.addEventListener('input', aggiornaConferma);
    cambio.addEventListener('change', aggiornaConferma);
    cambio.addEventListener('focusin', aggiornaConferma);
    window.addEventListener('pageshow', aggiornaConferma);
    aggiornaConferma();

    cambio.addEventListener('submit', async (event) => {
        event.preventDefault();
        if (inCorso || campi.disabled) return;
        if (!aggiornaConferma()) {
            if (!password.value) password.focus();
            else conferma.focus();
            return;
        }
        inCorso = true;
        button.disabled = true;
        esito.textContent = 'Salvataggio in corso…';
        pulisciErrorePassword();
        try {
            const risultato = await api(cambio.dataset.endpoint, {
                method: 'POST',
                body: { token: cambio.elements.token.value, nuovaPassword: password.value }
            });
            if (typeof risultato?.messaggio !== 'string' || !risultato.messaggio.trim()) {
                esito.textContent = 'Salvataggio non confermato. Riprova.';
                return;
            }
            cambio.reset();
            campi.disabled = true;
            campi.hidden = true;
            location.replace('/login');
        } catch (causa) {
            if (causa?.stato === LINK_NON_VALIDO) {
                cambio.reset();
                campi.disabled = true;
                campi.hidden = true;
                esito.textContent = causa.message;
                document.getElementById('nuova-richiesta').hidden = false;
                esito.focus();
            } else if (causa?.campi?.nuovaPassword) {
                esito.textContent = '';
                errore.textContent = causa.campi.nuovaPassword;
                errore.hidden = false;
                password.setAttribute('aria-invalid', 'true');
                password.focus();
            } else {
                esito.textContent = messaggioErrore(causa);
            }
        } finally {
            inCorso = false;
            aggiornaConferma();
        }
    });
}
