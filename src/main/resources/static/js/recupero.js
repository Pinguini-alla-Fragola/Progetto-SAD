import { api } from './area-client.js';
import { mostraAttesa } from './esiti-form.js';
import { collegaConferma, collegaOcchi, collegaRobustezza } from './campo-password.js';
import { collegaVerificaDelLink, messaggiDelLink, scriviEsito } from './link-monouso.js';

const { descriviErrore, descriviRichiestaNonInviata } =
    messaggiDelLink('hai fatto troppe richieste per questo indirizzo');
const LINK_NON_VALIDO = 410;

/** Richiesta del link e, con il link ricevuto, scelta della nuova password. */
export async function avviaRecupero() {
    const richiesta = document.getElementById('richiesta-recupero');
    collegaRichiesta(richiesta);
    const modulo = document.getElementById('cambio-password');
    if (!modulo) return;
    const cambio = new CambioPassword(modulo, richiesta);
    await collegaVerificaDelLink({
        verifica: token => api(modulo.dataset.endpointVerifica, { method: 'POST', body: { token } }),
        valido: token => cambio.apri(token),
        avviso: id => cambio.avviso(id),
        esito: (testo, errore) => scriviEsito(cambio.esito, testo, errore),
        descriviErrore
    });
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
            scriviEsito(esito, risultato.messaggio || 'Se l’email è registrata, ti arriva un link.');
            richiesta.reset();
        } catch (causa) {
            scriviEsito(esito, descriviRichiestaNonInviata(causa), true);
        } finally {
            button.disabled = false;
        }
    });
}

/**
 * Scelta della nuova password con il link verificato: occhio, robustezza e conferma come all'attivazione. Il token
 * del link resta in memoria: non passa dal server con la pagina e non viene scritto nel documento.
 */
class CambioPassword {
    constructor(modulo, richiesta) {
        this.modulo = modulo;
        this.richiesta = richiesta;
        this.campi = modulo.querySelector('fieldset');
        this.button = modulo.querySelector('button[type="submit"]');
        this.esito = document.getElementById('esito');
        this.errore = document.getElementById('errore-password');
        this.password = document.getElementById('password');
        this.conferma = document.getElementById('conferma-password');
        this.token = null;
        this.inCorso = false;
        this.aggiornaRobustezza = collegaRobustezza(this.password, document.getElementById('robustezza'));
        this.coincidono = collegaConferma(this.password, this.conferma, document.getElementById('verifica-password'));
        collegaOcchi(modulo);
        this.password.addEventListener('input', () => this.pulisciErrore());
        modulo.addEventListener('submit', event => this.invia(event));
    }

    /** Mostra la scelta della password al posto della richiesta del link. */
    apri(token) {
        this.token = token;
        const titolo = document.getElementById('titolo-recupero');
        titolo.textContent = titolo.dataset.titoloCambio;
        document.getElementById('descrizione-richiesta').hidden = true;
        if (this.richiesta) this.richiesta.hidden = true;
        this.modulo.hidden = false;
        this.campi.disabled = false;
        this.password.focus();
    }

    /** Link non utilizzabile o troppi tentativi: resta la richiesta di un nuovo link, con il motivo sopra il modulo. */
    avviso(id) {
        document.getElementById('descrizione-richiesta').hidden = true;
        document.getElementById(id).hidden = false;
    }

    async invia(event) {
        event.preventDefault();
        if (this.inCorso || this.campi.disabled || !this.token) return;
        // Il browser blocca già l'invio con le password diverse; il controllo resta per un invio fatto da script.
        if (!this.coincidono()) {
            this.conferma.focus();
            return;
        }
        this.inCorso = true;
        this.button.disabled = true;
        mostraAttesa(this.esito, 'Salvataggio');
        this.pulisciErrore();
        try {
            const risultato = await api(this.modulo.dataset.endpoint, {
                method: 'POST',
                body: { token: this.token, nuovaPassword: this.password.value }
            });
            if (typeof risultato?.messaggio !== 'string' || !risultato.messaggio.trim()) {
                scriviEsito(this.esito, 'Salvataggio non confermato. Riprova.', true);
                return;
            }
            this.chiudi();
            location.replace('/login');
        } catch (causa) {
            this.mostraErrore(causa);
        } finally {
            this.inCorso = false;
            if (!this.campi.disabled) this.button.disabled = false;
        }
    }

    /** Link non più valido: il modulo si chiude e resta l'invito a una nuova richiesta; password da correggere: errore sul campo. */
    mostraErrore(causa) {
        if (causa?.stato === LINK_NON_VALIDO) {
            this.chiudi();
            scriviEsito(this.esito, causa.message, true);
            document.getElementById('nuova-richiesta').hidden = false;
            this.esito.focus();
        } else if (causa?.campi?.nuovaPassword) {
            scriviEsito(this.esito, '');
            this.errore.textContent = causa.campi.nuovaPassword;
            this.errore.hidden = false;
            this.password.setAttribute('aria-invalid', 'true');
            this.password.focus();
        } else {
            scriviEsito(this.esito, descriviErrore(causa), true);
        }
    }

    /** Svuota il modulo e lo chiude: il link non serve più. */
    chiudi() {
        this.token = null;
        this.modulo.reset();
        this.aggiornaRobustezza();
        this.coincidono();
        this.campi.disabled = true;
        this.campi.hidden = true;
        this.button.disabled = true;
    }

    pulisciErrore() {
        this.errore.hidden = true;
        this.password.removeAttribute('aria-invalid');
    }
}
