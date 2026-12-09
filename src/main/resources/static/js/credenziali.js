import { api } from './area-client.js';
import { collegaConferma, collegaOcchi, collegaRobustezza } from './campo-password.js';
import { messaggioErrore } from './esiti-form.js';
import { leggiTokenDelLink } from './link-monouso.js';

const MESSAGGIO_TROPPE_RICHIESTE = 'Hai chiesto troppi link per questo indirizzo. Riprova tra qualche minuto.';
const RICHIESTA_NON_INVIATA = 'Richiesta non inviata. Riprova tra qualche minuto.';
const TROPPI_LINK_NON_INVIATA =
    'Richiesta non inviata: hai chiesto troppi link per questo indirizzo. Riprova tra qualche minuto.';

/** Il server dà già un messaggio leggibile; il limite di richieste ha il suo testo, perché non dura un minuto. */
function descriviErrore(causa) {
    if (causa?.stato === 429) return MESSAGGIO_TROPPE_RICHIESTE;
    return messaggioErrore(causa);
}

/**
 * Richiesta di un nuovo link che non è partita: un'email da correggere ha il testo del server, il limite il suo; per
 * servizio occupato, errore del server o rete basta dire che la richiesta non è stata inviata.
 */
function descriviRichiestaNonInviata(causa) {
    if (causa?.stato === 429) return TROPPI_LINK_NON_INVIATA;
    if (causa?.stato === 400) return messaggioErrore(causa);
    return RICHIESTA_NON_INVIATA;
}

/**
 * Attivazione dell'account o richiesta di un nuovo link. Senza link, o con un link non più valido, il modulo chiede
 * l'email; con un link valido mostra l'email dell'account in sola lettura e chiede la password due volte, con occhio,
 * robustezza e verifica della conferma. La password parte insieme al token, che resta in memoria e non passa dal
 * server con la pagina; la conferma non lascia la pagina.
 */
export async function avviaCredenziali(form = document.getElementById('credenziali')) {
    if (!form) return;
    const campi = form.querySelector('fieldset');
    const button = form.querySelector('button[type="submit"]');
    const esito = document.getElementById('esito');
    const gruppoEmail = document.getElementById('gruppo-email');
    const gruppoPassword = document.getElementById('gruppo-password');
    const password = document.getElementById('password');
    const conferma = document.getElementById('conferma-password');
    const aggiornaRobustezza = collegaRobustezza(password, document.getElementById('robustezza'));
    const aggiornaConferma = collegaConferma(password, conferma, document.getElementById('verifica-password'));
    collegaOcchi(form);
    let tokenLink = null;

    /** Scrive l'esito della pagina; un errore è in rosso. */
    function scriviEsito(testo, errore = false) {
        esito.textContent = testo;
        esito.classList.toggle('picus-errore', errore);
    }

    /** Abilita un gruppo di campi e disabilita l'altro: i campi disabilitati non si validano e non si inviano. */
    function mostraGruppo(gruppoAttivo, gruppoInattivo) {
        gruppoAttivo.hidden = false;
        gruppoAttivo.disabled = false;
        gruppoInattivo.hidden = true;
        gruppoInattivo.disabled = true;
    }

    function mostraAvviso(id) {
        document.getElementById('descrizione-richiesta').hidden = true;
        document.getElementById(id).hidden = false;
        button.textContent = button.dataset.testoNuovoLink;
    }

    /** Link valido: titolo, email dell'account e scelta della password al posto della richiesta del link. */
    function mostraSceltaPassword(email) {
        const titolo = document.getElementById('titolo-attivazione');
        titolo.textContent = titolo.dataset.titoloPassword;
        document.getElementById('descrizione-richiesta').hidden = true;
        // anche come valore iniziale: dopo l'attivazione il modulo si svuota, l'email dell'account resta
        const campoEmail = document.getElementById('email-account');
        campoEmail.defaultValue = typeof email === 'string' ? email : '';
        campoEmail.value = campoEmail.defaultValue;
        mostraGruppo(gruppoPassword, gruppoEmail);
        document.getElementById('link-scaduto').hidden = false;
        button.textContent = button.dataset.testoPassword;
        password.focus();
    }

    const riprova = document.getElementById('riprova-verifica');
    const pulsanteRiprova = document.getElementById('pulsante-riprova-verifica');
    // Token del link non ancora verificato: resta in memoria finché il server non lo dichiara non valido, così una
    // verifica non riuscita si può ripetere senza riaprire l'email. Non va nel documento, nell'URL o nello storage.
    let tokenDaVerificare = null;

    /**
     * Link valido: si sceglie la password. Link scaduto, già usato o inventato: si chiede un nuovo link. Errori di
     * rete, del server o del limite non dicono nulla sul link: si può riprovare la verifica.
     */
    async function verificaLink(token) {
        scriviEsito('');
        document.getElementById('troppi-tentativi').hidden = true;
        try {
            const { valido, email } = await api('/api/auth/attiva/verifica', { method: 'POST', body: { token } });
            if (valido === false) {
                riprova.hidden = true;
                tokenDaVerificare = null;
                mostraAvviso('link-non-valido');
                return;
            }
            if (valido !== true) {
                scriviEsito('Verifica del link non confermata. Riprova.', true);
                riprova.hidden = false;
                return;
            }
            riprova.hidden = true;
            tokenDaVerificare = null;
            tokenLink = token;
            mostraSceltaPassword(email);
        } catch (causa) {
            if (causa?.stato === 429) mostraAvviso('troppi-tentativi');
            else scriviEsito(descriviErrore(causa), true);
            riprova.hidden = false;
        }
    }

    pulsanteRiprova?.addEventListener('click', async () => {
        if (pulsanteRiprova.disabled || !tokenDaVerificare) return;
        pulsanteRiprova.disabled = true;
        try {
            await verificaLink(tokenDaVerificare);
        } finally {
            pulsanteRiprova.disabled = false;
        }
    });

    form.addEventListener('submit', async (event) => {
        event.preventDefault();
        const conLink = tokenLink !== null;
        const endpoint = conLink ? form.dataset.endpointPassword : form.dataset.endpoint;
        if (!endpoint) return;
        // Il browser blocca già l'invio con le password diverse; il controllo resta per un invio fatto da script.
        if (conLink && !aggiornaConferma()) {
            conferma.focus();
            return;
        }
        const corpo = Object.fromEntries(new FormData(form));
        if (conLink) corpo.token = tokenLink;
        button.disabled = true;
        scriviEsito('');
        try {
            const risultato = await api(endpoint, { method: 'POST', body: corpo });
            scriviEsito(risultato.messaggio || risultato.message || 'Operazione completata.');
            form.reset();
            aggiornaRobustezza();
            aggiornaConferma();
            if (conLink) {
                // password salvata: il link non vale più, il modulo non serve altro
                tokenLink = null;
                campi.disabled = true;
                document.getElementById('link-scaduto').hidden = true;
                document.getElementById('vai-al-login').hidden = false;
            }
        } catch (causa) {
            scriviEsito(conLink ? descriviErrore(causa) : descriviRichiestaNonInviata(causa), true);
        } finally {
            // dopo l'attivazione il modulo resta chiuso: il pulsante torna attivo solo se si può riprovare
            if (!campi.disabled) button.disabled = false;
        }
    });

    tokenDaVerificare = leggiTokenDelLink();
    if (tokenDaVerificare) await verificaLink(tokenDaVerificare);
}
