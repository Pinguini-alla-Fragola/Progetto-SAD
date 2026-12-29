import { iscrivi } from './aggiornamenti.js';
import { collegaLevaImpostazione } from './apertura-impostazioni.js';
import { confermaOperazione } from './conferma.js';
import { dalGiorno, formattaDataOra } from './formato-data.js';

const byId = id => document.getElementById(id);

/**
 * L'impostazione dell'oscuramento come la mostra la scheda: da quando vale la scelta, se è stata cambiata (la levetta
 * dice già se è attivo), e lo stato del servizio che oscura i dati: un'etichetta accanto al titolo e, solo quando il
 * servizio non risponde, una riga con la conseguenza.
 */
export function descriviPrivacy({ oscuramentoAttivo, servizioDisponibile, aggiornataIl }) {
    const scelta = oscuramentoAttivo ? 'Attivo' : 'Disattivato';
    const stato = {
        testo: aggiornataIl ? `${scelta} ${dalGiorno(formattaDataOra(aggiornataIl))}` : '',
        tono: oscuramentoAttivo ? 'ok' : ''
    };
    if (servizioDisponibile) {
        return { stato, servizio: { testo: 'Servizio attivo', tono: 'ok', spiega: '' } };
    }
    const spiega = oscuramentoAttivo
        ? 'Finché il servizio non torna, le OPT inviano le richieste senza descrizione.'
        : 'Se attivi l’oscuramento, finché il servizio non torna le OPT inviano le richieste senza descrizione.';
    return { stato, servizio: { testo: 'Servizio non disponibile', tono: 'no', spiega } };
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
 * Collega la scheda «Privacy dei dati» delle impostazioni del Banco. Disattivare chiede conferma: le descrizioni
 * successive si salverebbero con i dati personali.
 *
 * @param {{segui?: typeof iscrivi}} [dipendenze] iscrizione agli aggiornamenti, sostituibile nei test
 */
export function initPrivacyBanco({ segui = iscrivi } = {}) {
    const pannello = byId('impostazioni-privacy');
    if (!pannello) return undefined;
    const stato = byId('stato-privacy');
    const rigaServizio = byId('riga-servizio-privacy');
    const spiegaServizio = byId('spiega-servizio-privacy');
    const statoServizio = byId('stato-servizio-privacy');
    return collegaLevaImpostazione({
        pannello,
        endpoint: '/api/richieste/privacy',
        nodi: { leva: byId('leva-privacy'), riprova: byId('riprova-privacy'), esito: byId('privacy-esito') },
        accesa: ({ oscuramentoAttivo }) => oscuramentoAttivo,
        corpo: (oscuramentoAttivo, versioneRecord) => ({ oscuramentoAttivo, versioneRecord }),
        mostra: letta => {
            const { stato: interruttore, servizio } = descriviPrivacy(letta);
            mostraStato(stato, interruttore);
            mostraStato(statoServizio, servizio);
            spiegaServizio.textContent = servizio.spiega;
            rigaServizio.hidden = false;
        },
        nascondi: () => {
            stato.textContent = '';
            rigaServizio.hidden = true;
        },
        confermaSpegnimento: confermaDisattivazione,
        segui
    });
}
