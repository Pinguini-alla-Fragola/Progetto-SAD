/**
 * Fasce dell'erogatore OPT in «Registra l'accordo» (#264): il Banco ne sceglie una e il modulo riceve modalità, data
 * e ora. Le fasce sono una scelta singola, quindi radio native: frecce, Tab e lettori di schermo funzionano come ovunque.
 * L'inserimento a mano resta sempre possibile e solo il Banco conferma.
 */
import { api } from './area-client.js';
import { el } from './dom.js';
import { MODALITA_FASCIA, disegnaOccorrenze, giornoAgenda, modalitaUnica, occorrenzeDi, testoOccorrenza } from './fasce.js';

/** Fasce mostrate subito: le successive si aprono con «Mostra tutte», per non spingere giù il modulo. */
const FASCE_VISIBILI = 6;

const MESSAGGI = {
    vuoto: 'Nessuna fascia nelle prossime settimane: inserisci data e ora a mano.',
    errore: 'Fasce non disponibili: inserisci data e ora a mano.',
    scegli: 'Sceglile qui o inserisci data e ora a mano.'
};

/** Valore del campo datetime-local corrispondente all'inizio della fascia, nell'ora di Roma dell'occorrenza. */
const valoreDataOra = occorrenza => `${occorrenza.data}T${occorrenza.oraInizio}`;

export async function collegaFasceAccordo(pannello, form, richiestaId) {
    if (!pannello || !form) return;
    const stato = pannello.querySelector('[data-fasce-accordo-stato]');
    const agenda = pannello.querySelector('[data-fasce-accordo-agenda]');
    const { modalita, dataOra, istanteFascia } = form.elements;
    let scelta = null;

    const deseleziona = () => {
        for (const radio of agenda.querySelectorAll('input[type="radio"]')) radio.checked = false;
    };

    const usa = occorrenza => {
        modalita.value = occorrenza.modalita;
        modalita.dispatchEvent(new Event('scelte:aggiorna'));
        modalita.dispatchEvent(new Event('change', { bubbles: true }));
        scelta = valoreDataOra(occorrenza);
        dataOra.value = scelta;
        // Il campo mostra l'ora di Roma; l'istante esatto parte da qui, così non conta il fuso del dispositivo.
        istanteFascia.value = new Date(occorrenza.inizio).toISOString();
        dataOra.dispatchEvent(new Event('input', { bubbles: true }));
        stato.textContent = `Impostato ${giornoAgenda(occorrenza.data)} alle ${occorrenza.oraInizio}. Completa i dettagli qui sotto.`;
    };

    // Una data scritta a mano diversa dalla fascia scelta ne annulla la selezione.
    dataOra.addEventListener('input', () => {
        if (scelta && dataOra.value !== scelta) {
            scelta = null;
            istanteFascia.value = '';
            deseleziona();
        }
    });

    let occorrenze;
    try {
        occorrenze = occorrenzeDi(await api(`/api/richieste/${encodeURIComponent(richiestaId)}/fasce-accordo`));
    } catch {
        stato.textContent = MESSAGGI.errore;
        return;
    }
    if (occorrenze.length === 0) {
        stato.textContent = MESSAGGI.vuoto;
        return;
    }
    const unica = modalitaUnica(occorrenze);
    stato.textContent = unica ? `${MODALITA_FASCIA[unica] ?? unica}. ${MESSAGGI.scegli}` : MESSAGGI.scegli;
    disegnaOccorrenze(agenda, occorrenze, occorrenza => {
        const voce = el('label', null, 'fascia-scelta');
        const radio = el('input');
        radio.type = 'radio';
        radio.name = 'fascia-accordo';
        radio.addEventListener('change', () => usa(occorrenza));
        voce.append(radio, testoOccorrenza(occorrenza, !unica));
        return voce;
    }, { limite: FASCE_VISIBILI, attributi: { role: 'radiogroup', 'aria-labelledby': 'fasce-accordo-titolo' } });
}
