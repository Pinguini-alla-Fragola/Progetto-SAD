import { api, CODICE_IMPOSTAZIONI_BLOCCATE } from './area-client.js';
import { confermaOperazione } from './conferma.js';
import { EVENTI, ascolta } from './eventi-area.js';
import { formattaDataOra } from './formato-data.js';

const ENDPOINT = '/api/richieste/privacy';
const byId = id => document.getElementById(id);

/** Impostazione dell'oscuramento come titolo, frase, tono del riquadro e azione che la cambia. */
export function descriviPrivacy({ oscuramentoAttivo, servizioDisponibile, aggiornataIl }) {
    const modifica = aggiornataIl ? ' Ultima modifica il ' + formattaDataOra(aggiornataIl) + ' (ora di Roma).' : '';
    if (!oscuramentoAttivo) {
        return { stato: 'disattivo', titolo: 'Oscuramento disattivato', azione: 'Attiva l’oscuramento',
            testo: 'Le descrizioni delle nuove richieste si salvano come le scrivono le OPT.' + modifica };
    }
    if (!servizioDisponibile) {
        return { stato: 'sospeso', titolo: 'Oscuramento attivo, servizio non disponibile', azione: 'Disattiva l’oscuramento',
            testo: 'Il servizio che oscura i dati non risponde: finché non torna, le OPT inviano le richieste senza descrizione.'
                + modifica };
    }
    return { stato: 'attivo', titolo: 'Oscuramento attivo', azione: 'Disattiva l’oscuramento',
        testo: 'Le descrizioni delle nuove richieste si salvano con i dati personali oscurati.' + modifica };
}

const confermaDisattivazione = () => confermaOperazione({
    titolo: 'Disattivare l’oscuramento dei dati personali?', richiesta: 'Privacy dei dati',
    testo: 'Le descrizioni delle nuove richieste si salveranno come le scrivono le OPT, con gli eventuali nomi, indirizzi '
        + 'e recapiti. Quelle già salvate restano oscurate.',
    azione: 'Disattiva l’oscuramento', pericolo: true
});

/** Collega la scheda «Privacy dei dati» delle Impostazioni Banco: si carica la prima volta che si vede. */
export function initPrivacyBanco() {
    const impostazioni = byId('impostazioni');
    const pannello = byId('impostazioni-privacy');
    if (!impostazioni || !pannello) return;
    const riquadro = byId('riquadro-privacy');
    const titolo = byId('titolo-privacy');
    const stato = byId('stato-privacy');
    const cambia = byId('cambia-privacy');
    const riprova = byId('riprova-privacy');
    const esito = byId('privacy-esito');
    // Con la protezione attiva l'impostazione si legge solo dopo lo sblocco delle impostazioni.
    const contenuto = pannello.closest?.('[data-impostazioni-contenuto]');
    // L'impostazione letta, con la versione che il server confronta al salvataggio.
    let impostazione = null;
    let inCorso = false;
    let caricamentoTentato = false;

    const mostra = letta => {
        impostazione = letta;
        const descrizione = descriviPrivacy(letta);
        titolo.textContent = descrizione.titolo;
        stato.textContent = descrizione.testo;
        riquadro.dataset.stato = descrizione.stato;
        cambia.textContent = descrizione.azione;
        // Attivare è l'azione consigliata; disattivare resta secondaria e chiede conferma.
        cambia.className = 'btn ' + (letta.oscuramentoAttivo ? 'btn-secondary' : 'btn-primary');
        cambia.hidden = false;
        riprova.hidden = true;
    };
    const nonLetta = messaggio => {
        impostazione = null;
        stato.textContent = '';
        esito.textContent = messaggio;
        cambia.hidden = true;
        riprova.hidden = false;
    };

    const carica = async () => {
        if (inCorso) return;
        inCorso = true;
        caricamentoTentato = true;
        stato.textContent = 'Caricamento dell’impostazione…';
        esito.textContent = '';
        riprova.hidden = true;
        try {
            mostra(await api(ENDPOINT));
        } catch (errore) {
            // Con le impostazioni richiuse la lettura si ripete da sola dopo lo sblocco.
            if (errore.codice === CODICE_IMPOSTAZIONI_BLOCCATE) caricamentoTentato = false;
            nonLetta(errore.message);
        } finally {
            inCorso = false;
        }
    };

    cambia.addEventListener('click', async () => {
        if (inCorso || !impostazione) return;
        inCorso = true;
        const attivare = !impostazione.oscuramentoAttivo;
        try {
            if (!attivare && !await confermaDisattivazione()) return;
            cambia.disabled = true;
            esito.textContent = '';
            mostra(await api(ENDPOINT, {
                method: 'PUT',
                // La versione letta: se un altro account del Banco l'ha cambiata nel frattempo, il server risponde 409.
                body: { oscuramentoAttivo: attivare, versioneRecord: impostazione.versioneRecord }
            }));
            esito.textContent = attivare ? 'Oscuramento attivato.' : 'Oscuramento disattivato.';
        } catch (errore) {
            if (errore.stato !== 409) {
                esito.textContent = errore.message;
                return;
            }
            try {
                mostra(await api(ENDPOINT));
                esito.textContent = 'Un altro account del Banco ha cambiato l’impostazione nel frattempo: ora vedi quella '
                    + 'in vigore. Se serve, ripeti la scelta.';
            } catch (lettura) {
                nonLetta('L’impostazione è cambiata nel frattempo e non si è potuta rileggere. ' + lettura.message);
            }
        } finally {
            cambia.disabled = false;
            inCorso = false;
        }
    });
    riprova.addEventListener('click', carica);

    const caricaSeVisibile = () => {
        if (caricamentoTentato || impostazioni.hidden || contenuto?.hidden || pannello.hidden) return;
        return carica();
    };
    for (const evento of [EVENTI.SEZIONE_MOSTRATA, EVENTI.SCHEDA_MOSTRATA, EVENTI.IMPOSTAZIONI_SBLOCCATE]) {
        ascolta(evento, caricaSeVisibile);
    }
    return caricaSeVisibile();
}
