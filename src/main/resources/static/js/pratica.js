import { etichettaDiAttesa } from './attesa-contatto.js';
import { PannelloLaterale } from './pannello-laterale.js';
import { icona } from './pannello-contenuti.js';

/** Pagina della pratica: data dell'appuntamento confermato e storico dei contatti nel pannello laterale. */
export function avviaPratica(pagina = document.getElementById('contenuto')) {
    mostraDateConfermate();
    collegaStorico(pagina);
}

function parti(data, fuso) {
    const scrivi = opzioni => new Intl.DateTimeFormat('it-IT', { ...opzioni, timeZone: fuso }).format(data);
    return {
        mese: `${scrivi({ weekday: 'short' })}, ${scrivi({ month: 'short' })}`,
        giorno: scrivi({ day: 'numeric' }),
        ora: scrivi({ hour: '2-digit', minute: '2-digit' })
    };
}

/* Appuntamento già confermato: la data in evidenza usa l’ora di Roma, come il resto delle pagine. */
function mostraDateConfermate() {
    for (const blocco of document.querySelectorAll('.biglietto-data[data-istante]')) {
        const data = new Date(blocco.dataset.istante);
        if (Number.isNaN(data.getTime())) {
            blocco.hidden = true;
            continue;
        }
        for (const [nome, testo] of Object.entries(parti(data, 'Europe/Rome'))) {
            blocco.querySelector(`[data-parte="${nome}"]`).textContent = testo;
        }
    }
}

/**
 * Storico dei contatti nel pannello laterale, dal più recente: si apre dalla riga «N erogatori contattati» e dalla
 * voce del menu «Altre azioni». Le voci arrivano dalla pagina; il contatto in attesa dice da quanto aspetta.
 *
 * @param {HTMLElement} pagina main della pratica, con l'identificativo e la misura
 * @param {{documento?: Document, Pannello?: typeof PannelloLaterale}} [dipendenze] sostituibili nei test
 * @returns {{apri: (origine?: HTMLElement) => void} | null} null se la pagina non ha lo storico
 */
export function collegaStorico(pagina, { documento = document, Pannello = PannelloLaterale } = {}) {
    const modello = documento.getElementById('modello-storico-contatti');
    if (!pagina || !modello) return null;
    let pannello = null;
    function apri(origine) {
        pannello ??= new Pannello({ etichetta: pagina.dataset.misura, chiudi: 'Chiudi lo storico dei contatti' });
        const elenco = modello.content.firstElementChild.cloneNode(true);
        for (const voce of elenco.querySelectorAll('li[data-esito="IN_ATTESA"]')) {
            const attesa = etichettaDiAttesa({ esito: 'IN_ATTESA', inviatoIl: voce.dataset.inviato });
            const testo = voce.querySelector('[data-esito-testo]');
            if (attesa && testo) testo.textContent = attesa;
        }
        const completo = documento.createElement('a');
        completo.className = 'btn btn-secondary';
        completo.href = '/banco/richieste/' + encodeURIComponent(pagina.dataset.richiestaId) + '/contatti';
        completo.append(icona('history'), 'Apri lo storico completo');
        pannello.apri({ titolo: 'Storico dei contatti', corpo: [elenco], piede: [completo], origine });
    }
    const riga = documento.getElementById('apri-storico');
    riga?.addEventListener('click', () => apri(riga));
    const voce = documento.getElementById('menu-storico');
    // La voce sparisce con il menu: alla chiusura il fuoco torna al pulsante «Altre azioni».
    voce?.addEventListener('click', () => apri(documento.getElementById('menu-altro-pulsante') ?? riga));
    return { apri };
}
