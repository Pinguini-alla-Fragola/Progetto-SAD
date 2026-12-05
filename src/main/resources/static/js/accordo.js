import { api } from './area-client.js';
import { confermaOperazione } from './conferma.js';
import { descriviOraDiRoma, istanteDaOraDiRoma } from './fuso-roma.js';

/**
 * Data e ora partono come sono state scritte, in ora di Roma: le converte il server, qualunque sia il fuso del
 * dispositivo. Una fascia scelta e non modificata porta invece il proprio istante esatto, che resta giusto anche
 * nell'ora che si ripete al ritorno dell'ora solare. Il controllo evita di inviare date inesistenti, come il
 * 30 febbraio o l'ora saltata dall'ora legale.
 */
export function preparaAccordo(dati) {
    if (!istanteDaOraDiRoma(dati.dataOra)) {
        throw Object.assign(new Error('Controlla data e ora dell’appuntamento.'), {
            campi: { dataOra: 'Inserisci una data e un orario esistenti, in ora di Roma.' }
        });
    }
    const corpo = { modalita: dati.modalita, dataOra: dati.istanteFascia || dati.dataOra };
    const campi = dati.modalita === 'A_DISTANZA' ? ['link'] : ['luogo', 'nomeReferente', 'cognomeReferente', 'telefonoReferente'];
    for (const campo of campi) corpo[campo] = (dati[campo] || '').trim();
    return corpo;
}

export function motivoBloccoRifiuto(contatti, candidati) {
    if (contatti.some(c => c.esito === 'IN_ATTESA')) return 'Attendi la risposta al contatto ancora aperto.';
    const ultimi = new Map(contatti.map(c => [c.erogatoreId + '|' + c.ambito, c]));
    const daValutare = candidati.some(({ erogatore: e }) =>
        ultimi.get(e.accountId + '|' + e.ambito)?.esito !== 'NON_DISPONIBILE');
    return daValutare ? 'Valuta tutte le opzioni compatibili, comprese quelle a distanza, prima del rifiuto definitivo.' : '';
}

export function aggiornaRifiuto(contatti, candidati) {
    const button = document.getElementById('rifiuta-richiesta');
    if (!button) return;
    const motivo = motivoBloccoRifiuto(contatti, candidati);
    button.disabled = !!motivo;
    document.getElementById('rifiuto-motivo').textContent = motivo || 'Tutte le opzioni compatibili sono state valutate. Puoi chiudere la ricerca.';
}

export function avviaEsitoRichiesta(pagina) {
    if (pagina.dataset.banco !== 'true') return;
    const id = encodeURIComponent(pagina.dataset.richiestaId);
    const rifiuta = document.getElementById('rifiuta-richiesta');
    const form = document.getElementById('form-accordo');
    let occupato = false;
    const blocca = valore => {
        occupato = valore;
        if (form) form.querySelector('fieldset').disabled = valore;
        if (rifiuta) rifiuta.disabled = valore;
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
        if (occupato) return;
        blocca(true);
        const confermata = await confermaOperazione({
            titolo: 'Rifiutare definitivamente la richiesta?', richiesta: pagina.dataset.misura,
            testo: 'Conferma di aver esaurito le alternative e le trattative. La OPT richiedente vedrà «Nessun erogatore disponibile». La pratica verrà chiusa come Rifiutata.',
            azione: 'Rifiuta definitivamente', pericolo: true
        });
        if (!confermata) { blocca(false); rifiuta.focus(); return; }
        esito.textContent = 'Registrazione del rifiuto…';
        esito.classList.remove('picus-errore');
        try {
            await api('/api/richieste/' + id + '/rifiuta', { method: 'POST' });
            location.reload();
        } catch (causa) { mostraErrore(causa); }
    });
    if (!form) return;
    const modalita = form.elements.modalita;
    const aggiornaCampi = () => {
        const remoto = modalita.value === 'A_DISTANZA';
        for (const [nome, visibile] of [['campi-presenza', !remoto], ['campi-remoto', remoto]]) {
            const gruppo = document.getElementById(nome);
            gruppo.hidden = !visibile;
            for (const input of gruppo.querySelectorAll('input')) {
                input.disabled = !visibile;
                input.required = visibile;
            }
        }
    };
    modalita.addEventListener('change', aggiornaCampi);
    aggiornaCampi();
    form.addEventListener('submit', async event => {
        event.preventDefault();
        if (occupato) return;
        for (const campo of form.querySelectorAll('[aria-invalid]')) campo.removeAttribute('aria-invalid');
        for (const errore of form.querySelectorAll('.field-error')) errore.textContent = '';
        esito.textContent = '';
        esito.classList.remove('picus-errore');
        const dati = Object.fromEntries(new FormData(form));
        let corpo;
        try { corpo = preparaAccordo(dati); }
        catch (causa) { mostraErrore(causa); return; }
        blocca(true);
        // La conferma ripete l’ora di Roma scritta nel campo, anche quando parte l’istante esatto della fascia.
        const quando = descriviOraDiRoma(dati.dataOra);
        const confermata = await confermaOperazione({
            titolo: 'Confermare l’accordo?', richiesta: quando + ' · ' + (corpo.modalita === 'A_DISTANZA' ? 'A distanza' : 'In presenza'),
            testo: 'I dettagli saranno visibili alla OPT richiedente e all’erogatore assegnato. Dopo la conferma l’accordo non potrà essere modificato.',
            azione: 'Conferma accordo'
        });
        if (!confermata) { blocca(false); form.querySelector('[type="submit"]').focus(); return; }
        esito.textContent = 'Registrazione dell’accordo…';
        try {
            await api('/api/richieste/' + id + '/conferma', { method: 'POST', body: corpo });
            location.reload();
        } catch (causa) { mostraErrore(causa); }
    });
}
