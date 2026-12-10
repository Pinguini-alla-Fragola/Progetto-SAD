import { iscrivi } from './aggiornamenti.js';
import { aggiornaRichieste, caricaRichieste } from './richieste-area.js';
import { caricaAvvisi, avviaAggiornamentoDisponibilita } from './avvisi-disponibilita-area.js';
import { avviaCalendario } from './calendario-appuntamenti.js';
import { initOfferteLatoOpt } from './offerte-lato-opt.js';
import { collegaProfiloOpt } from './profilo-opt.js';
import { collegaProfiloOperatore } from './profilo-operatore.js';
import { avviaNotificheComunicazioni } from './notifiche-comunicazioni.js';

/**
 * Le sezioni delle dashboard delle OPT e degli operatori. Il Banco non scarica questo modulo né quelli che importa.
 *
 * @param {string} area «opt» o «operatore»
 * @returns {{sezioni: Array<[string, Function]>, rifiniture: Array<[string, Function]>}} le sezioni da avviare e,
 *     dopo le scelte, i controlli che le arricchiscono
 */
export function sezioniArea(area) {
    const sezioni = [['calendario', () => avviaCalendario()], ['avvisi', caricaAvvisi],
        ['notifiche delle comunicazioni', avviaNotificheComunicazioni]];
    avviaAggiornamentoDisponibilita();
    if (area === 'opt') {
        iscrivi('richieste', occasione => aggiornaRichieste(area, occasione));
        sezioni.push(['richieste', () => caricaRichieste(area)],
            ['offerte', () => initOfferteLatoOpt()], ['profilo', collegaProfiloOpt]);
    }
    sezioni.push(['scheda trimestrale', () => import('./scheda-trimestrale.js')
        .then(({ initSchedaTrimestrale }) => initSchedaTrimestrale())]);
    if (area === 'operatore') sezioni.push(['profilo', collegaProfiloOperatore]);
    return { sezioni, rifiniture: [] };
}
