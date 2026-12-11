import { setupWorkspace } from './workspace.js';
import { renderList } from './list-view.js';
import { caricaAvvisiAnnullamento } from './avvisi-annullamento-area.js';
import { segnalaFunzioniInattive } from './funzioni-inattive.js';
import { collegaNavigazioneSezioni } from './navigazione.js';
import { avviaSezioni } from './pagina.js';
import { avviaComunicazioni } from './comunicazioni.js';
import { collegaTutteLeScelte } from './scelte.js';
import { collegaCampiTesto } from './campi-testo.js';
import { collegaPasskeyDellaPagina } from './passkey-account.js';

/**
 * Le sezioni proprie del ruolo, in un modulo separato: ogni dashboard scarica solo il suo. Le pagine lo precaricano
 * (fragments/precarica.html), quindi l'import dinamico non aggiunge un'attesa.
 */
const sezioniDelRuolo = area => (area === 'banco' ? import('./dashboard-banco.js') : import('./dashboard-persone.js'));

/** Avvia la dashboard del ruolo indicato da body[data-area]. Importare il modulo non ha effetti. */
export async function avviaDashboard() {
    const area = document.body.dataset.area;

    collegaNavigazioneSezioni();
    setupWorkspace();

    // Le sezioni future mantengono l'anteprima senza chiamare API non disponibili.
    for (const lista of document.querySelectorAll('.picus-list[data-funzione-inattiva]')) {
        renderList(lista, [], { empty: '' });
        for (const controllo of lista.querySelectorAll('input, select, button')) controllo.disabled = true;
    }
    for (const form of document.querySelectorAll('[data-form-anteprima]')) {
        form.addEventListener('submit', event => event.preventDefault());
    }
    segnalaFunzioniInattive();

    const { sezioniArea } = await sezioniDelRuolo(area);
    const { sezioni, rifiniture } = sezioniArea(area);
    const lavori = [['avvisi di annullamento', caricaAvvisiAnnullamento], ...sezioni,
        ['comunicazioni', avviaComunicazioni], ['passkey dell’account', () => collegaPasskeyDellaPagina()],
        // Scelte, comuni e campi di testo arricchiscono i controlli che le sezioni hanno appena preparato.
        ['scelte', collegaTutteLeScelte], ...rifiniture, ['campi di testo', collegaCampiTesto]];
    return avviaSezioni(lavori, document.getElementById('area-esito'));
}
