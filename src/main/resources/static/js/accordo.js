import { api, conStatoVisto } from './area-client.js';
import { confermaOperazione } from './conferma.js';
import { istanteDaOraDiRoma } from './fuso-roma.js';

const QUANDO = new Intl.DateTimeFormat('it-IT', {
    weekday: 'long', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit', timeZone: 'Europe/Rome'
});

/** Istante con fuso, come lo restituisce il server per una proposta: per esempio `2027-10-31T01:30:45Z`. */
const ISO_CON_FUSO = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:Z|[+-]\d{2}:\d{2})$/;

function istanteConFuso(testo) {
    if (!ISO_CON_FUSO.test(testo ?? '')) return null;
    const istante = new Date(testo);
    return Number.isNaN(istante.getTime()) ? null : istante;
}

/**
 * Con una proposta accettata parte il suo istante, com'è: secondi e fuso compresi, così l'ora che si ripete quando
 * torna l'ora solare resta quella accettata. Altrimenti data e ora partono come il Banco le ha scritte, in ora di
 * Roma: le converte il server, qualunque sia il fuso del dispositivo. Il controllo evita di inviare date inesistenti,
 * come il 30 febbraio o l'ora saltata dall'ora legale.
 */
export function preparaAccordo(dati) {
    const dataOra = dati.istante || dati.dataOra;
    const campi = {};
    if (!(dati.istante ? istanteConFuso(dati.istante) : istanteDaOraDiRoma(dati.dataOra))) {
        campi.dataOra = 'Inserisci una data e un orario esistenti, in ora di Roma.';
    }
    const corpo = { modalita: dati.modalita, dataOra };
    // La revisione delle proposte letta: se intanto qualcuno ha proposto o accettato, il server risponde 409.
    if (dati.revisione != null && dati.revisione !== '') corpo.revisione = Number(dati.revisione);
    const remoto = dati.modalita === 'A_DISTANZA';
    for (const campo of remoto ? ['link'] : ['luogo', 'nomeReferente', 'cognomeReferente', 'telefonoReferente']) {
        corpo[campo] = (dati[campo] || '').trim();
    }
    // Il luogo compare nel dialog di conferma: senza, il riassunto resterebbe a metà.
    if (!remoto && !corpo.luogo) campi.luogo = 'Indica il luogo dell’incontro.';
    if (Object.keys(campi).length) {
        throw Object.assign(new Error('Controlla i dati dell’appuntamento.'), { campi });
    }
    return corpo;
}

/**
 * La voce «Rifiuta la richiesta» del menu resta visibile anche quando il rifiuto non è ancora possibile: è disattivata
 * e dice perché, così il Banco sa cosa manca. Il motivo è quello del server ({@code GET /api/richieste/{id}/azioni}),
 * calcolato con la stessa regola che controlla il comando.
 *
 * @param {string|null|undefined} motivo perché il rifiuto non è ancora possibile; vuoto se è possibile
 */
export function aggiornaRifiuto(motivo, documento = document) {
    const voce = documento.getElementById('menu-rifiuta');
    if (!voce) return;
    voce.querySelector('small')?.remove();
    if (!motivo) {
        voce.removeAttribute('aria-disabled');
        return;
    }
    voce.setAttribute('aria-disabled', 'true');
    const nota = documento.createElement('small');
    nota.textContent = motivo;
    voce.append(nota);
}

/** Motivo per cui il server non ammette ancora il rifiuto, dalla risposta di {@code /azioni}; vuoto se è ammesso. */
export const motivoBloccoRifiuto = comandi => comandi?.azioni?.find(c => c.azione === 'RIFIUTA')?.motivoBlocco ?? '';

/** «Giovedì 10 dic, 10:30 in via Toledo 112.» o «… a distanza.»: la riga del dialog che conferma l'accordo. */
export function riassuntoAccordo(corpo) {
    const istante = istanteDaOraDiRoma(corpo.dataOra) ?? istanteConFuso(corpo.dataOra);
    const quando = istante ? QUANDO.format(istante).replace(/^./, iniziale => iniziale.toUpperCase()) : corpo.dataOra;
    return quando + (corpo.modalita === 'A_DISTANZA' ? ' a distanza.' : ' in ' + corpo.luogo + '.');
}

/**
 * Rifiuto dal menu «Altre azioni» e conferma dell'accordo dal tagliando della proposta, solo per il Banco. Il modulo
 * dell'accordo prende modalità, data e luogo dalla proposta accettata, se c'è, altrimenti dal Banco: il Banco aggiunge
 * il referente o il link.
 */
export function avviaEsitoRichiesta(pagina) {
    if (pagina.dataset.banco !== 'true') return;
    const id = encodeURIComponent(pagina.dataset.richiestaId);
    const rifiuta = document.getElementById('menu-rifiuta');
    const form = document.getElementById('form-accordo');
    let occupato = false;
    const blocca = valore => {
        occupato = valore;
        for (const gruppo of form?.querySelectorAll('fieldset') ?? []) gruppo.disabled = valore;
        const invia = form?.querySelector('[type="submit"]');
        if (invia) invia.disabled = valore;
    };
    const esito = document.getElementById('esito-accordo') || document.getElementById('coordinamento-esito');
    const recupero = document.getElementById('esito-recupero');
    function mostraErrore(causa) {
        esito.textContent = causa.stato || causa.campi ? causa.message
            : 'Connessione interrotta. Verifica l’esito prima di riprovare.';
        esito.classList.add('picus-errore');
        for (const [campo, testo] of Object.entries(causa.campi || {})) {
            const input = form?.elements.namedItem(campo);
            const messaggio = document.getElementById('errore-' + campo);
            if (messaggio) messaggio.textContent = testo;
            input?.setAttribute('aria-invalid', 'true');
        }
        // Dopo un esito incerto o uno stato cambiato, la lettura precede un nuovo comando.
        const verifica = !causa.campi && !causa.stato || [401, 403, 404, 409].includes(causa.stato) || causa.stato >= 500;
        if (verifica) {
            recupero.hidden = false;
            recupero.focus();
        } else {
            blocca(false);
            (form?.querySelector('[aria-invalid]') || esito).focus();
        }
    }
    rifiuta?.addEventListener('click', async () => {
        if (occupato || rifiuta.getAttribute('aria-disabled') === 'true') return;
        blocca(true);
        const confermata = await confermaOperazione({
            titolo: 'Rifiutare la richiesta?', azione: 'Rifiuta', pericolo: true,
            testo: 'L’OPT riceve un avviso. Non potrai più cercare erogatori per questa richiesta.'
        });
        if (!confermata) {
            blocca(false);
            document.getElementById('menu-altro-pulsante')?.focus();
            return;
        }
        esito.textContent = 'Registrazione del rifiuto…';
        esito.classList.remove('picus-errore');
        try {
            await api('/api/richieste/' + id + '/rifiuta', conStatoVisto(pagina.dataset.stato, { method: 'POST' }));
            location.reload();
        } catch (causa) { mostraErrore(causa); }
    });
    if (!form) return;
    const invia = form.querySelector('[type="submit"]');
    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (occupato || invia.getAttribute('aria-disabled') === 'true') return;
        for (const campo of form.querySelectorAll('[aria-invalid]')) campo.removeAttribute('aria-invalid');
        for (const errore of form.querySelectorAll('.field-error')) errore.textContent = '';
        esito.textContent = '';
        esito.classList.remove('picus-errore');
        let corpo;
        try { corpo = preparaAccordo(Object.fromEntries(new FormData(form))); }
        catch (causa) { mostraErrore(causa); return; }
        blocca(true);
        const confermata = await confermaOperazione({
            titolo: 'Confermare l’accordo?', azione: 'Conferma',
            testo: riassuntoAccordo(corpo) + ' OPT ed erogatore ricevono un avviso.'
        });
        if (!confermata) { blocca(false); invia.focus(); return; }
        esito.textContent = 'Registrazione dell’accordo…';
        try {
            await api('/api/richieste/' + id + '/conferma',
                conStatoVisto(pagina.dataset.stato, { method: 'POST', body: corpo }));
            location.reload();
        } catch (causa) { mostraErrore(causa); }
    });
}
