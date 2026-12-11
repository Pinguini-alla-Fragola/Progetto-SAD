import { setupWorkspace } from './workspace.js';
import { caricaAvvisiAnnullamento } from './avvisi-annullamento-area.js';
import { segnalaFunzioniInattive } from './funzioni-inattive.js';
import { collegaNavigazioneSezioni } from './navigazione.js';
import { collegaBarraSchede } from './barra-schede.js';
import { avviaSezioni } from './pagina.js';
import { avviaComunicazioni } from './comunicazioni.js';
import { collegaTutteLeScelte } from './scelte.js';
import { collegaCampiTesto } from './campi-testo.js';
import { collegaControlliScelta } from './controlli-scelta.js';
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
    collegaBarraSchede();
    setupWorkspace();

    // Le funzioni future (l'anteprima «Aperture email» del Banco) restano spente, con la loro nota.
    segnalaFunzioniInattive();

    const { sezioniArea } = await sezioniDelRuolo(area);
    const { sezioni, rifiniture } = sezioniArea(area);
    const lavori = [['avvisi di annullamento', caricaAvvisiAnnullamento], ...sezioni,
        ['comunicazioni', avviaComunicazioni], ['passkey dell’account', () => collegaPasskeyDellaPagina()],
        // Scelte, comuni, campi di testo, menu e calendari arricchiscono i controlli che le sezioni hanno appena preparato.
        ['scelte', collegaTutteLeScelte], ...rifiniture, ['campi di testo', collegaCampiTesto],
        ['menu e calendari', () => collegaControlliScelta()]];
    return avviaSezioni(lavori, document.getElementById('area-esito'));
}
