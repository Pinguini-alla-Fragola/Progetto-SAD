import { api } from './area-client.js';
import { collegaConferma, collegaOcchi, collegaRobustezza } from './campo-password.js';
import { collegaVerificaDelLink, messaggiDelLink, scriviEsito as scrivi } from './link-monouso.js';

const { descriviErrore, descriviRichiestaNonInviata } =
    messaggiDelLink('hai chiesto troppi link per questo indirizzo');

/** Codice del server per una scelta fatta su un testo cambiato dopo l'apertura della pagina (#262). */
const CODICE_TESTI_CAMBIATI = 'TESTI_CAMBIATI';
const TESTI_CAMBIATI = 'I testi sono cambiati da quando hai aperto la pagina: rileggili e scegli di nuovo.';

/** Versioni dei testi mostrati, come le dà la verifica del link: tornano al server con le scelte. */
const versioniDa = ({ versioneTermini, versioneInformativa } = {}) => ({ versioneTermini, versioneInformativa });

/**
 * Attivazione dell'account o richiesta di un nuovo link. Senza link, o con un link non più valido, il modulo chiede
 * l'email; con un link valido mostra l'email dell'account in sola lettura e chiede la password due volte, con occhio,
 * robustezza e verifica della conferma. La password parte insieme al token, che resta in memoria e non passa dal
 * server con la pagina; la conferma non lascia la pagina. Le scelte di OPT e operatori partono con le versioni dei
 * testi mostrati: se nel frattempo sono cambiati, le caselle tornano come all'apertura e la pagina chiede di
 * rileggerli.
 */
export async function avviaCredenziali(form = document.getElementById('credenziali')) {
    if (!form) return;
    const campi = form.querySelector('fieldset');
    const button = form.querySelector('button[type="submit"]');
    const esito = document.getElementById('esito');
    const gruppoEmail = document.getElementById('gruppo-email');
    const gruppoPassword = document.getElementById('gruppo-password');
    const gruppoConsensi = document.getElementById('gruppo-consensi');
    const accettaTermini = document.getElementById('accetta-termini');
    const consensoMisurazione = document.getElementById('consenso-misurazione');
    const password = document.getElementById('password');
    const conferma = document.getElementById('conferma-password');
    const aggiornaRobustezza = collegaRobustezza(password, document.getElementById('robustezza'));
    const aggiornaConferma = collegaConferma(password, conferma, document.getElementById('verifica-password'));
    collegaOcchi(form);
    let tokenLink = null;
    let versioni = versioniDa();

    const scriviEsito = (testo, errore = false) => scrivi(esito, testo, errore);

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

    /**
     * Link valido: titolo, email dell'account e scelta della password al posto della richiesta del link. Per OPT e
     * operatori anche Termini, da spuntare, e misurazione delle aperture (#262), già spuntata: chi vuole se ne esclude.
     */
    function mostraSceltaPassword(email, consensiRichiesti) {
        const titolo = document.getElementById('titolo-attivazione');
        titolo.textContent = titolo.dataset.titoloPassword;
        document.getElementById('descrizione-richiesta').hidden = true;
        // anche come valore iniziale: dopo l'attivazione il modulo si svuota, l'email dell'account resta
        const campoEmail = document.getElementById('email-account');
        campoEmail.defaultValue = typeof email === 'string' ? email : '';
        campoEmail.value = campoEmail.defaultValue;
        mostraGruppo(gruppoPassword, gruppoEmail);
        if (gruppoConsensi) {
            gruppoConsensi.hidden = consensiRichiesti !== true;
            gruppoConsensi.disabled = consensiRichiesti !== true;
        }
        document.getElementById('link-scaduto').hidden = false;
        button.textContent = button.dataset.testoPassword;
        password.focus();
    }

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
        // Le scelte partono solo se richieste: per il Banco il gruppo resta chiuso e il server non le aspetta.
        if (conLink && gruppoConsensi && !gruppoConsensi.disabled) {
            corpo.accettaTermini = accettaTermini.checked;
            corpo.consensoMisurazione = consensoMisurazione.checked;
            Object.assign(corpo, versioni);
        }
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
            if (conLink && causa?.codice === CODICE_TESTI_CAMBIATI) await testiCambiati(causa);
            else scriviEsito(conLink ? descriviErrore(causa) : descriviRichiestaNonInviata(causa), true);
        } finally {
            // dopo l'attivazione il modulo resta chiuso: il pulsante torna attivo solo se si può riprovare
            if (!campi.disabled) button.disabled = false;
        }
    });

    /**
     * I testi sono cambiati dopo l'apertura della pagina: nessuna scelta è registrata e il link vale ancora. Le caselle
     * tornano come all'apertura e le nuove versioni arrivano da una nuova verifica del link; i collegamenti aprono i
     * testi nuovi.
     */
    async function testiCambiati(causa) {
        accettaTermini.checked = false;
        consensoMisurazione.checked = true;
        scriviEsito(causa.messaggioServer || TESTI_CAMBIATI, true);
        try {
            const risposta = await verificaLink(tokenLink);
            if (risposta?.valido === true) versioni = versioniDa(risposta);
        } catch {
            // restano le versioni lette: un nuovo invio riceve di nuovo lo stesso avviso
        }
        accettaTermini.focus();
    }

    const verificaLink = token => api('/api/auth/attiva/verifica', { method: 'POST', body: { token } });

    await collegaVerificaDelLink({
        verifica: verificaLink,
        valido(token, risposta) {
            tokenLink = token;
            versioni = versioniDa(risposta);
            mostraSceltaPassword(risposta.email, risposta.consensiRichiesti);
        },
        avviso: mostraAvviso,
        esito: scriviEsito,
        descriviErrore
    });
}
