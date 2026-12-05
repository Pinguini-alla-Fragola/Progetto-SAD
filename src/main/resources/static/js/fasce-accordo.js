/**
 * Fasce dell'erogatore OPT in «Registra l'accordo» (#264): il Banco le consulta e, scegliendone una, imposta
 * modalità, data e ora del modulo. L'inserimento a mano resta sempre possibile e solo il Banco conferma.
 */
import { api } from './area-client.js';
import { el } from './dom.js';
import { MODALITA_FASCIA, disegnaAgenda, giornoAgenda, orario } from './fasce.js';

const MESSAGGI = {
    vuoto: 'Nessuna fascia nelle prossime settimane: inserisci data e ora a mano.',
    errore: 'Fasce non disponibili: inserisci data e ora a mano.',
    scegli: 'Scegli una fascia per impostare data e ora, oppure inseriscile a mano.'
};

/** Valore del campo datetime-local corrispondente all'inizio della fascia, nell'ora di Roma dell'occorrenza. */
const valoreDataOra = occorrenza => `${occorrenza.data}T${occorrenza.oraInizio}`;

export async function collegaFasceAccordo(pannello, form, richiestaId) {
    if (!pannello || !form) return;
    const stato = pannello.querySelector('[data-fasce-accordo-stato]');
    const agenda = pannello.querySelector('[data-fasce-accordo-agenda]');
    const { modalita, dataOra } = form.elements;
    let scelta = null;

    const deseleziona = () => {
        for (const pulsante of agenda.querySelectorAll('[aria-pressed="true"]')) pulsante.setAttribute('aria-pressed', 'false');
    };

    const usa = (occorrenza, pulsante) => {
        modalita.value = occorrenza.modalita;
        modalita.dispatchEvent(new Event('scelte:aggiorna'));
        modalita.dispatchEvent(new Event('change', { bubbles: true }));
        scelta = valoreDataOra(occorrenza);
        dataOra.value = scelta;
        dataOra.dispatchEvent(new Event('input', { bubbles: true }));
        deseleziona();
        pulsante.setAttribute('aria-pressed', 'true');
        stato.textContent = `Impostato ${giornoAgenda(occorrenza.data)} alle ${occorrenza.oraInizio}. Completa i dettagli qui sotto.`;
    };

    // Una data scritta a mano diversa dalla fascia scelta ne annulla la selezione.
    dataOra.addEventListener('input', () => {
        if (scelta && dataOra.value !== scelta) {
            scelta = null;
            deseleziona();
        }
    });

    let occorrenze;
    try {
        occorrenze = await api(`/api/richieste/${encodeURIComponent(richiestaId)}/fasce-accordo`);
    } catch {
        stato.textContent = MESSAGGI.errore;
        return;
    }
    if (!Array.isArray(occorrenze) || occorrenze.length === 0) {
        stato.textContent = MESSAGGI.vuoto;
        return;
    }
    stato.textContent = MESSAGGI.scegli;
    disegnaAgenda(agenda, occorrenze, occorrenza => {
        const pulsante = el('button', null, 'fascia-scelta');
        pulsante.type = 'button';
        pulsante.setAttribute('aria-pressed', 'false');
        const modo = MODALITA_FASCIA[occorrenza.modalita] ?? occorrenza.modalita;
        pulsante.setAttribute('aria-label', `Usa ${giornoAgenda(occorrenza.data)}, ${orario(occorrenza)}, ${modo.toLowerCase()}`);
        pulsante.append(el('strong', orario(occorrenza)), el('span', modo));
        pulsante.addEventListener('click', () => usa(occorrenza, pulsante));
        return pulsante;
    });
}
