import { iscrivi } from './aggiornamenti.js';
import { api } from './area-client.js';
import { leggiAOgniApertura, seguiImpostazioni } from './apertura-impostazioni.js';
import { confermaOperazione } from './conferma.js';
import { formattaDataOra } from './formato-data.js';

const ENDPOINT = '/api/richieste/privacy';
const byId = id => document.getElementById(id);

/**
 * L'impostazione dell'oscuramento come la mostra la scheda: da quando vale la scelta, se è stata cambiata (la levetta
 * dice già se è attivo), e lo stato del servizio che oscura i dati.
 */
export function descriviPrivacy({ oscuramentoAttivo, servizioDisponibile, aggiornataIl }) {
    const scelta = oscuramentoAttivo ? 'Attivo' : 'Disattivato';
    const stato = {
        testo: aggiornataIl ? `${scelta} dal ${formattaDataOra(aggiornataIl)}` : '',
        tono: oscuramentoAttivo ? 'ok' : ''
    };
    if (servizioDisponibile) {
        return { stato, servizio: { testo: 'Disponibile', tono: 'ok', spiega: 'Il servizio che oscura i dati risponde.' } };
    }
    const spiega = oscuramentoAttivo
        ? 'Il servizio che oscura i dati non risponde: finché non torna, le OPT inviano le richieste senza descrizione.'
        : 'Il servizio che oscura i dati non risponde: se attivi l’oscuramento, finché non torna le OPT inviano le '
            + 'richieste senza descrizione.';
    return { stato, servizio: { testo: 'Non disponibile', tono: 'no', spiega } };
}

const confermaDisattivazione = () => confermaOperazione({
    titolo: 'Disattivare l’oscuramento?',
    testo: 'Le nuove richieste verranno salvate con nomi e recapiti in chiaro. Quelle già salvate restano oscurate.',
    azione: 'Disattiva', pericolo: true
});

const mostraStato = (nodo, { testo, tono }) => {
    nodo.textContent = testo;
    if (tono) nodo.dataset.tono = tono;
    else delete nodo.dataset.tono;
};

/**
 * Collega la scheda «Privacy dei dati» delle impostazioni del Banco.
 *
 * @param {{segui?: typeof iscrivi}} [dipendenze] iscrizione agli aggiornamenti, sostituibile nei test
 */
export function initPrivacyBanco({ segui = iscrivi } = {}) {
    const pannello = byId('impostazioni-privacy');
    if (!pannello) return undefined;
    const leva = byId('leva-privacy');
    const stato = byId('stato-privacy');
    const rigaServizio = byId('riga-servizio-privacy');
    const spiegaServizio = byId('spiega-servizio-privacy');
    const statoServizio = byId('stato-servizio-privacy');
    const riprova = byId('riprova-privacy');
    const esito = byId('privacy-esito');
    // L'impostazione letta, con la revisione che il server confronta al salvataggio.
    let impostazione = null;
    let inCorso = false;
    // Ogni lettura apre un turno e valgono solo i risultati del turno in corso: una lettura o un salvataggio partiti in
    // un'apertura precedente non mostrano uno stato superato e non toccano l'interruttore di quella nuova.
    let turno = 0;
    const turnoAttuale = () => {
        const mio = turno;
        return () => mio === turno;
    };

    const mostra = letta => {
        impostazione = letta;
        const { stato: interruttore, servizio } = descriviPrivacy(letta);
        mostraStato(stato, interruttore);
        mostraStato(statoServizio, servizio);
        spiegaServizio.textContent = servizio.spiega;
        rigaServizio.hidden = false;
        leva.setAttribute('aria-checked', String(letta.oscuramentoAttivo));
        leva.hidden = false;
        riprova.hidden = true;
    };
    const nonLetta = messaggio => {
        impostazione = null;
        stato.textContent = '';
        esito.textContent = messaggio;
        leva.hidden = true;
        rigaServizio.hidden = true;
        riprova.hidden = false;
    };
    const occupa = attivo => {
        inCorso = attivo;
        leva.disabled = attivo || !impostazione;
        if (attivo) leva.setAttribute('aria-busy', 'true');
        else leva.removeAttribute('aria-busy');
    };

    /** Legge l'impostazione in vigore, anche con un'altra lettura in corso: quella vecchia non conta più. */
    const leggi = async () => {
        turno += 1;
        const attuale = turnoAttuale();
        occupa(true);
        esito.textContent = '';
        riprova.hidden = true;
        try {
            const letta = await api(ENDPOINT, { condividi: false, sblocco: true });
            if (attuale()) mostra(letta);
        } catch (errore) {
            if (attuale()) nonLetta(errore.message);
        } finally {
            if (attuale()) occupa(false);
        }
    };

    /** Dopo un 409 mostra l'impostazione in vigore e lo dice, se nel frattempo non è cominciata un'altra lettura. */
    const rileggiDopoConflitto = async attuale => {
        try {
            const letta = await api(ENDPOINT, { condividi: false, sblocco: true });
            if (!attuale()) return;
            mostra(letta);
            esito.textContent = 'Un altro account del Banco ha cambiato l’impostazione nel frattempo: ora vedi quella '
                + 'in vigore. Se serve, ripeti la scelta.';
        } catch (lettura) {
            if (attuale()) nonLetta('L’impostazione è cambiata nel frattempo e non si è potuta rileggere. ' + lettura.message);
        }
    };

    const salva = async (attivare, attuale) => {
        occupa(true);
        esito.textContent = '';
        try {
            const salvata = await api(ENDPOINT, {
                method: 'PUT',
                sblocco: true,
                // La revisione letta: se un altro account del Banco l'ha cambiata nel frattempo, il server risponde 409.
                body: { oscuramentoAttivo: attivare, versioneRecord: impostazione.versioneRecord }
            });
            if (attuale()) mostra(salvata);
        } catch (errore) {
            if (!attuale()) return;
            if (errore.stato === 409) await rileggiDopoConflitto(attuale);
            else esito.textContent = errore.message;
        } finally {
            if (attuale()) occupa(false);
        }
    };

    leva.addEventListener('click', async () => {
        if (inCorso || !impostazione) return;
        const attuale = turnoAttuale();
        const attivare = !impostazione.oscuramentoAttivo;
        // Disattivare chiede conferma: le descrizioni successive si salverebbero con i dati personali.
        if (!attivare && !await confermaDisattivazione()) return;
        // Mentre si confermava può essere cominciata un'altra apertura: la scelta valeva per quella di prima.
        if (attuale()) await salva(attivare, attuale);
    });
    riprova.addEventListener('click', () => void leggi());

    // Un altro account del Banco ha cambiato l'impostazione: si rilegge senza interrompere una scelta in corso.
    const rileggi = async ({ automatica } = {}) => {
        if (inCorso || !impostazione) return;
        const attuale = turnoAttuale();
        try {
            const letta = await api(ENDPOINT, { condividi: false, sblocco: true, automatica });
            if (attuale() && !inCorso) mostra(letta);
        } catch {
            // Resta lo stato di prima: la prossima apertura lo rilegge.
        }
    };
    seguiImpostazioni(pannello, rileggi, segui);
    return leggiAOgniApertura(pannello, leggi);
}
