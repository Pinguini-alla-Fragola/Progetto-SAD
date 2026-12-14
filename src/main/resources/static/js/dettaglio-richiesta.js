import { api, conStatoVisto } from './area-client.js';
import { avviaCoordinamento } from './coordinamento-richiesta.js';
import { avviaEsitoRichiesta } from './accordo.js';
import { messaggioErrore } from './esiti-form.js';

const LIMITE_MOTIVO = 500;
/** Codice del 503 di un motivo che il server non ha potuto controllare: la richiesta non è stata annullata. */
const MOTIVO_NON_REGISTRABILE = 'MOTIVO_NON_REGISTRABILE';
const SENZA_MOTIVO = 'Puoi anche annullare senza motivo: svuota il campo e riprova.';
const SOLO_SPAZI = /^[\s\u00A0\u202F]*$/u;
const UN_GIORNO = 86400000;
const GIORNO_DI_ROMA = new Intl.DateTimeFormat('en-GB', { timeZone: 'Europe/Rome', year: 'numeric', month: 'numeric', day: 'numeric' });
const GIORNI_FA = new Intl.RelativeTimeFormat('it', { numeric: 'auto' });

/** Mezzanotte UTC del giorno che il calendario di Roma segna nell'istante dato: serve solo a contare i giorni. */
function giornoDiRoma(istante) {
    const parti = Object.fromEntries(GIORNO_DI_ROMA.formatToParts(istante).map(({ type, value }) => [type, Number(value)]));
    return Date.UTC(parti.year, parti.month - 1, parti.day);
}

/** «Inviata oggi», «Inviata ieri», «Inviata 7 giorni fa»: giorni del calendario di Roma, non blocchi di 24 ore. */
export function descriviInvio(iso, adesso = new Date()) {
    const inviata = new Date(iso ?? '');
    if (Number.isNaN(inviata.getTime())) return '';
    const giorni = Math.max(0, Math.round((giornoDiRoma(adesso) - giornoDiRoma(inviata)) / UN_GIORNO));
    return `Inviata ${GIORNI_FA.format(-giorni, 'day')}`;
}

function mostraGiorniDallInvio(contenuto) {
    for (const elemento of contenuto.querySelectorAll('[data-inviata-da]')) {
        elemento.textContent = descriviInvio(elemento.dataset.istante);
    }
}

/**
 * Dialog dell'annullamento: la voce «Annulla la richiesta» (#menu-annulla) lo apre, il motivo si scrive dentro
 * e «Annulla la richiesta» invia subito, senza una seconda conferma.
 */
export function avviaAnnullamentoRichiesta(pagina) {
    const dialogo = document.getElementById('dialogo-annullamento');
    const form = document.getElementById('form-annullamento');
    if (!pagina || !dialogo || !form) return;

    const id = pagina.dataset.richiestaId;
    const apri = document.getElementById('menu-annulla');
    const indietro = document.getElementById('annullamento-indietro');
    const campi = document.getElementById('campi-annullamento');
    const textarea = document.getElementById('annullamento-motivo');
    const erroreMotivo = document.getElementById('errore-annullamento-motivo');
    const submitBtn = document.getElementById('annulla-richiesta');
    const rileggiLink = document.getElementById('annullamento-rileggi');
    const esito = document.getElementById('esito-annullamento');
    if (!id || !textarea || !submitBtn || !esito) return;

    const motivoObbligatorio = form.dataset.motivoObbligatorio === 'true';
    let invioInCorso = false;

    const impostaControlliDisabilitati = disabilitati => {
        if (campi) campi.disabled = disabilitati;
        textarea.disabled = disabilitati;
        submitBtn.disabled = disabilitati;
        if (indietro) indietro.disabled = disabilitati;
    };

    const pulisciErrori = () => {
        textarea.removeAttribute('aria-invalid');
        if (erroreMotivo) erroreMotivo.textContent = '';
        esito.classList.remove('picus-errore');
        esito.replaceChildren();
    };

    const segnalaMotivo = messaggio => {
        if (erroreMotivo) erroreMotivo.textContent = messaggio;
        textarea.setAttribute('aria-invalid', 'true');
        textarea.focus();
    };

    apri?.addEventListener('click', () => {
        if (dialogo.open) return;
        pulisciErrori();
        if (rileggiLink) rileggiLink.hidden = true;
        dialogo.showModal();
        textarea.focus();
    });
    indietro?.addEventListener('click', () => {
        if (!invioInCorso) dialogo.close();
    });
    // Esc non chiude il dialog mentre la richiesta è in volo: l'esito deve restare leggibile.
    dialogo.addEventListener('cancel', event => {
        if (invioInCorso) event.preventDefault();
    });

    textarea.addEventListener('input', () => {
        if (textarea.hasAttribute('aria-invalid') || erroreMotivo?.textContent) {
            textarea.removeAttribute('aria-invalid');
            if (erroreMotivo) erroreMotivo.textContent = '';
        }
    });

    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (invioInCorso) return;

        pulisciErrori();
        const motivo = textarea.value;
        const vuoto = SOLO_SPAZI.test(motivo);

        if (motivoObbligatorio && vuoto) {
            segnalaMotivo('Motivo obbligatorio');
            return;
        }
        if (motivo.length > LIMITE_MOTIVO) {
            segnalaMotivo(`Il motivo può contenere al massimo ${LIMITE_MOTIVO} caratteri`);
            return;
        }

        invioInCorso = true;
        impostaControlliDisabilitati(true);
        esito.textContent = 'Annullamento in corso…';

        try {
            const opzioni = vuoto
                ? { method: 'POST' }
                : { method: 'POST', body: { motivo } };
            await api(`/api/richieste/${encodeURIComponent(id)}/annullamento`,
                conStatoVisto(pagina.dataset.stato, opzioni));
            location.reload();
        } catch (causa) {
            invioInCorso = false;
            impostaControlliDisabilitati(false);
            if (rileggiLink) rileggiLink.hidden = false;

            const testoErrore = messaggioErrore(causa,
                { rete: 'Verifica lo stato corrente della pratica prima di riprovare.' });
            esito.classList.add('picus-errore');
            esito.replaceChildren(document.createTextNode(testoErrore));

            if (causa?.stato === 401) {
                const loginLink = document.createElement('a');
                loginLink.className = 'btn btn-secondary btn-sm';
                loginLink.href = '/login';
                loginLink.textContent = 'Accedi di nuovo';
                esito.append(' ', loginLink);
            }

            const messaggioCampo = causa?.campi?.motivo || causa?.campi?.comando
                || (causa?.codice === MOTIVO_NON_REGISTRABILE && !motivoObbligatorio ? SENZA_MOTIVO : '');
            if (messaggioCampo && erroreMotivo) {
                segnalaMotivo(messaggioCampo);
            } else {
                esito.focus();
            }
        }
    });

    // I controlli partono disabilitati nel markup finché il gestore submit non è attivo (#250).
    impostaControlliDisabilitati(false);
}

/** Esito, coordinamento e annullamento della pagina di una richiesta. */
export function avviaDettaglioRichiesta(contenuto = document.getElementById('contenuto')) {
    if (!contenuto) return undefined;
    mostraGiorniDallInvio(contenuto);
    avviaEsitoRichiesta(contenuto);
    const coordinamento = avviaCoordinamento(contenuto);
    avviaAnnullamentoRichiesta(contenuto);
    return coordinamento;
}
