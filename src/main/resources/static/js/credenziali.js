import { api } from './area-client.js';
import { messaggioErrore } from './esiti-form.js';
import { segnalaFunzioniInattive } from './funzioni-inattive.js';
import { leggiTokenDelLink } from './link-monouso.js';

const MESSAGGIO_TROPPE_RICHIESTE = 'Hai chiesto troppi link per questo indirizzo. Riprova tra qualche minuto.';

/** Il server dà già un messaggio leggibile; il limite di richieste ha il suo testo, perché non dura un minuto. */
function descriviErrore(causa) {
    if (causa?.stato === 429) return MESSAGGIO_TROPPE_RICHIESTE;
    return messaggioErrore(causa);
}

/**
 * Password iniziale o richiesta di un nuovo link. Senza link, o con un link non più valido, il modulo chiede l'email;
 * con un link valido chiede la password e la invia insieme al token, che resta in memoria e non passa dal server
 * con la pagina.
 */
export async function avviaCredenziali(form = document.getElementById('credenziali')) {
    segnalaFunzioniInattive();
    if (!form) return;
    const campi = form.querySelector('fieldset');
    const button = form.querySelector('button[type="submit"]');
    const esito = document.getElementById('esito');
    let tokenLink = null;

    /** Abilita un gruppo di campi e disabilita l'altro: i campi disabilitati non si validano e non si inviano. */
    function mostraGruppo(gruppoAttivo, gruppoInattivo) {
        gruppoAttivo.hidden = false;
        gruppoAttivo.querySelector('input').disabled = false;
        gruppoInattivo.hidden = true;
        gruppoInattivo.querySelector('input').disabled = true;
    }

    function mostraAvviso(id) {
        document.getElementById('descrizione-richiesta').hidden = true;
        document.getElementById(id).hidden = false;
        button.textContent = button.dataset.testoNuovoLink;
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
        esito.textContent = '';
        document.getElementById('troppi-tentativi').hidden = true;
        try {
            const { valido } = await api('/api/auth/attiva/verifica', { method: 'POST', body: { token } });
            if (valido === false) {
                riprova.hidden = true;
                tokenDaVerificare = null;
                mostraAvviso('link-non-valido');
                return;
            }
            if (valido !== true) {
                esito.textContent = 'Verifica del link non confermata. Riprova.';
                riprova.hidden = false;
                return;
            }
            riprova.hidden = true;
            tokenDaVerificare = null;
            tokenLink = token;
            document.getElementById('descrizione-richiesta').hidden = true;
            mostraGruppo(document.getElementById('gruppo-password'), document.getElementById('gruppo-email'));
            button.textContent = button.dataset.testoPassword;
        } catch (causa) {
            if (causa?.stato === 429) mostraAvviso('troppi-tentativi');
            else esito.textContent = descriviErrore(causa);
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
        if (form.hasAttribute('data-form-anteprima') || !endpoint) return;
        const corpo = Object.fromEntries(new FormData(form));
        if (conLink) corpo.token = tokenLink;
        button.disabled = true;
        esito.textContent = '';
        try {
            const risultato = await api(endpoint, { method: 'POST', body: corpo });
            esito.textContent = risultato.messaggio || risultato.message || 'Operazione completata.';
            form.reset();
            if (conLink) {
                // password salvata: il link non vale più, il modulo non serve altro
                tokenLink = null;
                campi.disabled = true;
                document.getElementById('vai-al-login').hidden = false;
            }
        } catch (causa) {
            esito.textContent = descriviErrore(causa);
        } finally {
            // dopo l'attivazione il modulo resta chiuso: il pulsante torna attivo solo se si può riprovare
            if (!campi.disabled) button.disabled = false;
        }
    });

    tokenDaVerificare = form.hasAttribute('data-form-anteprima') ? null : leggiTokenDelLink();
    if (tokenDaVerificare) await verificaLink(tokenDaVerificare);
}
