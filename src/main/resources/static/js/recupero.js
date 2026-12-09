import { api } from './area-client.js';
import { messaggioErrore } from './esiti-form.js';
import { leggiTokenDelLink } from './link-monouso.js';

const MESSAGGIO_TROPPE_RICHIESTE = 'Hai fatto troppe richieste per questo indirizzo. Riprova tra qualche minuto.';
const RICHIESTA_NON_INVIATA = 'Richiesta non inviata. Riprova tra qualche minuto.';
const TROPPE_RICHIESTE_NON_INVIATA =
    'Richiesta non inviata: hai fatto troppe richieste per questo indirizzo. Riprova tra qualche minuto.';
const LINK_NON_VALIDO = 410;

/** Il server dà già un messaggio leggibile; il limite di richieste ha il suo testo, perché non dura un minuto. */
function descriviErrore(causa) {
    if (causa?.stato === 429) return MESSAGGIO_TROPPE_RICHIESTE;
    return messaggioErrore(causa);
}

/**
 * Richiesta del link che non è partita: un'email da correggere ha il testo del server, il limite il suo; per
 * servizio occupato, errore del server o rete basta dire che la richiesta non è stata inviata.
 */
function descriviRichiestaNonInviata(causa) {
    if (causa?.stato === 429) return TROPPE_RICHIESTE_NON_INVIATA;
    if (causa?.stato === 400) return messaggioErrore(causa);
    return RICHIESTA_NON_INVIATA;
}

/** Scrive l'esito della pagina: in rosso se è un errore, altrimenti nel colore normale. */
function scriviEsito(esito, testo, errore = false) {
    esito.textContent = testo;
    esito.classList.toggle('picus-errore', errore);
}

/** Richiesta del link e, con il link ricevuto, scelta della nuova password. */
export async function avviaRecupero() {
    const richiesta = document.getElementById('richiesta-recupero');
    collegaRichiesta(richiesta);
    await collegaCambio(document.getElementById('cambio-password'), richiesta);
}

/** Richiesta del link: la risposta è la stessa per ogni indirizzo, quindi non dice se l'account esiste. */
function collegaRichiesta(richiesta) {
    if (!richiesta) return;
    richiesta.addEventListener('submit', async (event) => {
        event.preventDefault();
        const button = richiesta.querySelector('button[type="submit"]');
        const esito = document.getElementById('esito');
        button.disabled = true;
        scriviEsito(esito, '');
        try {
            const risultato = await api(richiesta.dataset.endpoint, { method: 'POST', body: Object.fromEntries(new FormData(richiesta)) });
            scriviEsito(esito, risultato.messaggio || 'Richiesta inviata con successo.');
            richiesta.reset();
        } catch (causa) {
            scriviEsito(esito, descriviRichiestaNonInviata(causa), true);
        } finally {
            button.disabled = false;
        }
    });
}

async function collegaCambio(cambio, richiesta) {
    if (!cambio) return;
    // Il token del link resta in memoria: non passa dal server con la pagina e non viene scritto nel documento.
    let tokenLink = null;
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
                body: { token: tokenLink, nuovaPassword: password.value }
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
                esito.textContent = descriviErrore(causa);
            }
        } finally {
            inCorso = false;
            aggiornaConferma();
        }
    });

    /** Mostra la scelta della password al posto della richiesta del link. */
    function mostraCambioPassword() {
        const titolo = document.getElementById('titolo-recupero');
        titolo.textContent = titolo.dataset.titoloCambio;
        document.getElementById('descrizione-richiesta').hidden = true;
        if (richiesta) richiesta.hidden = true;
        cambio.hidden = false;
        campi.disabled = false;
        aggiornaConferma();
        password.focus();
    }

    /** Link non utilizzabile o troppi tentativi: resta la richiesta di un nuovo link, con il motivo sopra il modulo. */
    function mostraAvviso(id) {
        document.getElementById('descrizione-richiesta').hidden = true;
        document.getElementById(id).hidden = false;
    }

    const riprova = document.getElementById('riprova-verifica');
    const pulsanteRiprova = document.getElementById('pulsante-riprova-verifica');
    // Token del link non ancora verificato: resta in memoria finché il server non lo dichiara non valido, così una
    // verifica non riuscita si può ripetere senza riaprire l'email. Non va nel documento, nell'URL o nello storage.
    let tokenDaVerificare = null;

    /**
     * Con un link, verifica il token prima di mostrare la scelta della password. Un link scaduto, già usato o
     * inventato ha la stessa risposta; il limite di tentativi ha un avviso proprio. Errori di rete, del server o
     * del limite non dicono nulla sul link: si può riprovare la verifica.
     */
    async function verificaLink(token) {
        scriviEsito(esito, '');
        document.getElementById('troppi-tentativi').hidden = true;
        try {
            const { valido } = await api(cambio.dataset.endpointVerifica, { method: 'POST', body: { token } });
            if (valido === true) {
                riprova.hidden = true;
                tokenDaVerificare = null;
                tokenLink = token;
                mostraCambioPassword();
            } else if (valido === false) {
                riprova.hidden = true;
                tokenDaVerificare = null;
                mostraAvviso('link-non-valido');
            } else {
                esito.textContent = 'Verifica del link non confermata. Riprova.';
                riprova.hidden = false;
            }
        } catch (causa) {
            if (causa?.stato === 429) mostraAvviso('troppi-tentativi');
            else esito.textContent = descriviErrore(causa);
            riprova.hidden = false;
        }
    }

    pulsanteRiprova.addEventListener('click', async () => {
        if (pulsanteRiprova.disabled || !tokenDaVerificare) return;
        pulsanteRiprova.disabled = true;
        try {
            await verificaLink(tokenDaVerificare);
        } finally {
            pulsanteRiprova.disabled = false;
        }
    });

    tokenDaVerificare = leggiTokenDelLink();
    if (tokenDaVerificare) await verificaLink(tokenDaVerificare);
}